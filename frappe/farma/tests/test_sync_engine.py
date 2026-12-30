# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""Pure-Python tests for the Farma sync semantics (no Frappe site required).

Run from the app repo root::

    python3 -m unittest discover -s farma/tests -p 'test_sync_engine.py' -v

These tests exercise ``farma.sync_engine`` against an in-memory repository that
implements the same interface as the Frappe adapter.  They cover the whole
``docs/SYNC_CONTRACT.md`` surface: farm auto-creation, join, membership,
LWW conflicts, append-only stock moves, batch limits, robust JSON parsing,
per-record validation results, role management and failure isolation.
"""

from __future__ import annotations

import copy
import json
import unittest

from farma.sync_engine import (
	BadRequest,
	FarmNotFound,
	NotPermitted,
	join_farm,
	list_members,
	remove_member,
	set_member_role,
	sync_pull,
	sync_push,
)
from farma.sync_schema import (
	ENTITIES,
	ENTITY_ORDER,
	MAX_BATCH_SIZE,
	RecordInvalid,
	build_title,
	parse_json_text,
	parse_records_arg,
	payload_from_columns,
)
from farma.tests.fixtures import (
	BASE,
	FARM_CODE,
	FARM_ID,
	MANAGER,
	NOW,
	OUTSIDER,
	OWNER,
	RECORD_IDS,
	WORKER,
	all_records,
	entity_payloads,
	entity_record,
	farm_payload,
	farm_record,
	full_batch,
	record,
)
from farma.tests.in_memory_repository import InMemoryRepository

OTHER_FARM_ID = "12121212-1212-4212-8212-121212121212"
OTHER_FARM_CODE = "FARMB002"


class RacingRepository(InMemoryRepository):
	"""Hides the farm on the first lookup to simulate a concurrent first push."""

	hide_first_lookup = False

	def find_farm_by_code(self, code: str):
		if self.hide_first_lookup:
			self.hide_first_lookup = False
			return None
		return super().find_farm_by_code(code)


class FarmaTestCase(unittest.TestCase):
	def setUp(self):
		self.repo = RacingRepository(
			now_ms=NOW,
			display_names={
				OWNER: "Grace Banda",
				WORKER: "Peter Phiri",
				MANAGER: "Mary Mwale",
				OUTSIDER: "Oscar Outsider",
			},
		)
		self.repo.switch_user(OWNER)

	# -- helpers -----------------------------------------------------------

	def push(self, records, *, farm_code=FARM_CODE, as_user=None):
		if as_user is not None:
			self.repo.switch_user(as_user)
		return sync_push(self.repo, farm_code, records)

	def pull(self, *, farm_code=FARM_CODE, as_user=None):
		if as_user is not None:
			self.repo.switch_user(as_user)
		return sync_pull(self.repo, farm_code)

	def join(self, user, code=FARM_CODE):
		self.repo.switch_user(user)
		return join_farm(self.repo, code)

	def create_farm(self, *, farm_id=FARM_ID, farm_code=FARM_CODE, as_user=OWNER, updated_at=BASE, **overrides):
		self.repo.switch_user(as_user)
		outcome = sync_push(self.repo, farm_code, [farm_record(farm_id, farm_code, updated_at, **overrides)])
		self.assertTrue(outcome.response["results"][0]["accepted"], outcome.response)
		return outcome

	def assertAccepted(self, result, entity=None, record_id=None, reason=None):
		self.assertTrue(result.get("accepted"), result)
		if entity is not None:
			self.assertEqual(result["entity"], entity, result)
		if record_id is not None:
			self.assertEqual(result["record_id"], record_id, result)
		if reason is not None:
			self.assertEqual(result.get("reason"), reason, result)
		else:
			self.assertNotIn("reason", result, result)

	def assertRejected(self, result, reason, entity=None, detail_contains=None):
		self.assertFalse(result.get("accepted"), result)
		self.assertEqual(result.get("reason"), reason, result)
		if entity is not None:
			self.assertEqual(result["entity"], entity, result)
		if detail_contains is not None:
			self.assertIn(detail_contains, result.get("detail", ""), result)

	def record_in(self, snapshot, entity, record_id):
		for envelope in snapshot["records"]:
			if envelope["entity"] == entity and envelope["record_id"] == record_id:
				return envelope
		self.fail(f"{entity} {record_id} not found in pull")

	def assertPullShape(self, snapshot):
		self.assertEqual(set(snapshot.keys()), {"farm", "role", "members", "records"})
		for key in ENTITIES["farm"].keys:
			self.assertIn(key, snapshot["farm"])
		self.assertEqual(list(snapshot["farm"].keys()), list(ENTITIES["farm"].keys))
		for member in snapshot["members"]:
			self.assertEqual(list(member.keys()), list(ENTITIES["member"].keys))
		for envelope in snapshot["records"]:
			self.assertEqual(set(envelope.keys()), {"entity", "record_id", "payload", "updated_at"})
			entity = envelope["entity"]
			payload = envelope["payload"]
			self.assertEqual(list(payload.keys()), list(ENTITIES[entity].keys), entity)
			self.assertEqual(payload["id"], envelope["record_id"])
			self.assertEqual(payload["farm_id"], snapshot["farm"]["id"])
			self.assertEqual(payload["updated_at"], envelope["updated_at"])


# ===========================================================================
# First push, farm creation, join and pull
# ===========================================================================


class FirstPushAndPullTests(FarmaTestCase):
	def test_first_push_creates_farm_and_makes_caller_owner(self):
		outcome = self.push([farm_record()])
		result = outcome.response["results"][0]
		self.assertAccepted(result, "farm", FARM_ID)
		self.assertEqual(outcome.response["server_time_ms"], NOW)
		self.assertEqual(outcome.accepted, [("farm", FARM_ID)])

		farm = self.repo.find_farm_by_code(FARM_CODE)
		self.assertIsNotNone(farm)
		self.assertEqual(farm["record_id"], FARM_ID)

		snapshot = self.pull()
		self.assertEqual(snapshot["role"], "Owner")
		self.assertEqual(snapshot["farm"]["id"], FARM_ID)
		self.assertEqual(snapshot["farm"]["code"], FARM_CODE)
		self.assertEqual(snapshot["records"], [])
		self.assertEqual(len(snapshot["members"]), 1)
		member = snapshot["members"][0]
		self.assertEqual(member["user"], OWNER)
		self.assertEqual(member["role"], "Owner")
		self.assertEqual(member["active"], 1)
		self.assertEqual(member["farm_id"], FARM_ID)
		self.assertEqual(member["display_name"], "Grace Banda")
		self.assertEqual(member["updated_at"], NOW)
		self.assertTrue(member["id"].startswith(FARM_CODE + ":"), member["id"])
		self.assertPullShape(snapshot)
		self.assertGreaterEqual(self.repo.commits, 1)

	def test_first_push_creates_farm_and_all_entities_in_one_batch(self):
		records = full_batch()
		outcome = self.push(records)
		results = outcome.response["results"]
		self.assertEqual(len(results), len(records))
		for rec, result in zip(records, results):
			self.assertAccepted(result, rec["entity"], rec["record_id"])
		self.assertEqual(outcome.accepted, [(r["entity"], r["record_id"]) for r in records])

		snapshot = self.pull()
		self.assertEqual(snapshot["role"], "Owner")
		self.assertEqual(len(snapshot["records"]), len(all_records()))
		entities = [envelope["entity"] for envelope in snapshot["records"]]
		self.assertEqual(sorted(entities), sorted(RECORD_IDS.keys()))
		self.assertPullShape(snapshot)

		# components_json is returned as an array, never as text.
		ration = self.record_in(snapshot, "ration", RECORD_IDS["ration"])["payload"]
		self.assertIsInstance(ration["components_json"], list)
		self.assertEqual(ration["components_json"][0]["parts"], 60)
		mix = self.record_in(snapshot, "mix_batch", RECORD_IDS["mix_batch"])["payload"]
		self.assertIsInstance(mix["components_json"], list)
		self.assertEqual(mix["components_json"][1]["qty"], 1.6)

		# exact field values survive the round trip
		feeding = self.record_in(snapshot, "feeding", RECORD_IDS["feeding"])["payload"]
		self.assertEqual(feeding["qty"], 0.5)
		self.assertEqual(feeding["meal"], "Morning")
		operation = self.record_in(snapshot, "operation", RECORD_IDS["operation"])["payload"]
		self.assertEqual(operation["repeat_days"], 30)
		self.assertEqual(operation["scope_id"], RECORD_IDS["livestock"])
		sample = self.record_in(snapshot, "sample", RECORD_IDS["sample"])["payload"]
		self.assertEqual(sample["avg_weight"], 61.5)
		self.assertEqual(sample["sample_count"], 5)

	def test_payload_updated_at_comes_from_envelope_and_created_at_defaults_to_it(self):
		farm = farm_record(updated_at=BASE + 5000)
		item = entity_record("item", updated_at=BASE + 6000)
		item["payload"].pop("created_at")
		item["payload"]["updated_at"] = 1  # deliberately wrong; envelope is authoritative
		self.push([farm, item])

		snapshot = self.pull()
		self.assertEqual(snapshot["farm"]["updated_at"], BASE + 5000)
		self.assertEqual(snapshot["farm"]["created_at"], BASE)
		stored = self.record_in(snapshot, "item", RECORD_IDS["item"])
		self.assertEqual(stored["updated_at"], BASE + 6000)
		self.assertEqual(stored["payload"]["updated_at"], BASE + 6000)
		self.assertEqual(stored["payload"]["created_at"], BASE + 6000)

	def test_empty_push_on_existing_farm_is_a_noop(self):
		self.create_farm()
		outcome = self.push([])
		self.assertEqual(outcome.response["results"], [])
		self.assertEqual(outcome.response["server_time_ms"], NOW)
		self.assertEqual(outcome.accepted, [])

	def test_first_push_without_farm_record_is_rejected(self):
		item = entity_record("item")
		with self.assertRaises(BadRequest) as ctx:
			self.push([item])
		self.assertIn("Send the farm record first", str(ctx.exception))
		self.assertIsNone(self.repo.find_farm_by_code(FARM_CODE))
		self.assertEqual(self.repo.commits, 0)

	def test_empty_first_push_for_unknown_farm_is_rejected(self):
		with self.assertRaises(BadRequest):
			self.push([])
		self.assertIsNone(self.repo.find_farm_by_code(FARM_CODE))

	def test_first_push_with_invalid_farm_payload_is_rejected_clearly(self):
		rec = farm_record()
		rec["payload"].pop("name")
		with self.assertRaises(BadRequest) as ctx:
			self.push([rec])
		self.assertIn("Could not create farm", str(ctx.exception))
		self.assertIn("name", str(ctx.exception))
		self.assertIsNone(self.repo.find_farm_by_code(FARM_CODE))

	def test_farm_code_in_payload_must_match_request(self):
		rec = farm_record()
		rec["payload"]["code"] = "DIFFERENT"
		with self.assertRaises(BadRequest) as ctx:
			self.push([rec])
		self.assertIn("does not match farm_code", str(ctx.exception))

	def test_farm_payload_may_omit_id_code_and_owner_name(self):
		rec = farm_record()
		rec["payload"].pop("id")
		rec["payload"].pop("code")
		rec["payload"]["owner_name"] = ""
		outcome = self.push([rec])
		self.assertAccepted(outcome.response["results"][0], "farm", FARM_ID)
		farm = self.pull()["farm"]
		self.assertEqual(farm["id"], FARM_ID)
		self.assertEqual(farm["code"], FARM_CODE)
		self.assertEqual(farm["owner_name"], "Grace Banda")  # falls back to user display name

	def test_farm_code_lookup_is_case_insensitive_but_creation_preserves_code(self):
		rec = farm_record()
		rec["payload"]["code"] = "farma001"
		rec["payload"]["name"] = "Lower case farm"
		self.push([rec])
		farm = self.pull(farm_code="FARMA001")["farm"]
		self.assertEqual(farm["code"], "farma001")  # stored as the client generated it
		self.assertEqual(self.repo.find_farm_by_code("FARMA001")["record_id"], FARM_ID)

	def test_join_farm_adds_worker_and_is_idempotent(self):
		self.create_farm()
		joined = self.join(WORKER)
		self.assertEqual(joined["role"], "Worker")
		self.assertEqual(joined["farm"]["id"], FARM_ID)
		self.assertEqual(len(joined["members"]), 2)
		roles = sorted(m["role"] for m in joined["members"])
		self.assertEqual(roles, ["Owner", "Worker"])
		worker_member = [m for m in joined["members"] if m["user"] == WORKER][0]
		self.assertEqual(worker_member["active"], 1)
		self.assertEqual(worker_member["display_name"], "Peter Phiri")
		self.assertEqual(worker_member["updated_at"], NOW)

		again = self.join(WORKER)
		self.assertEqual(again["role"], "Worker")
		self.assertEqual(len(again["members"]), 2)

		snapshot = self.pull(as_user=WORKER)
		self.assertEqual(snapshot["role"], "Worker")
		self.assertEqual(len(snapshot["members"]), 2)

	def test_join_farm_keeps_existing_role(self):
		self.create_farm()
		joined = self.join(OWNER)
		self.assertEqual(joined["role"], "Owner")
		self.assertEqual(len(joined["members"]), 1)

	def test_join_farm_unknown_code_is_a_clear_error(self):
		with self.assertRaises(FarmNotFound) as ctx:
			self.join(WORKER, "NOPE0000")
		self.assertIn("NOPE0000", str(ctx.exception))

	def test_join_farm_accepts_lowercase_code(self):
		self.create_farm()
		joined = self.join(WORKER, "farma001")
		self.assertEqual(joined["role"], "Worker")

	def test_join_farm_requires_code(self):
		self.create_farm()
		with self.assertRaises(BadRequest):
			self.join(WORKER, "")

	def test_member_can_push_without_the_farm_record_in_the_batch(self):
		self.create_farm()
		self.join(WORKER)
		item = entity_record("item", updated_at=BASE + 100)
		outcome = self.push([item], as_user=WORKER)
		self.assertEqual(len(outcome.response["results"]), 1)
		self.assertAccepted(outcome.response["results"][0], "item", RECORD_IDS["item"])

	def test_same_user_can_own_multiple_farms(self):
		self.create_farm()
		self.create_farm(farm_id=OTHER_FARM_ID, farm_code=OTHER_FARM_CODE, updated_at=BASE + 10, name="Second Farm")
		item_a = entity_record("item", updated_at=BASE + 20)
		item_b = entity_record("item", farm_id=OTHER_FARM_ID, updated_at=BASE + 30)
		item_b["payload"]["id"] = "item-for-b"
		item_b["record_id"] = "item-for-b"
		self.push([item_a])
		self.push([item_b], farm_code=OTHER_FARM_CODE)
		snap_a = self.pull()
		snap_b = self.pull(farm_code=OTHER_FARM_CODE)
		self.assertEqual(snap_a["farm"]["id"], FARM_ID)
		self.assertEqual(snap_b["farm"]["id"], OTHER_FARM_ID)
		self.assertEqual([r["record_id"] for r in snap_a["records"]], [RECORD_IDS["item"]])
		self.assertEqual([r["record_id"] for r in snap_b["records"]], ["item-for-b"])
		self.assertEqual(snap_a["role"], "Owner")
		self.assertEqual(snap_b["role"], "Owner")


# ===========================================================================
# Membership enforcement and isolation
# ===========================================================================


class MembershipTests(FarmaTestCase):
	def setUp(self):
		super().setUp()
		self.create_farm()

	def test_non_member_cannot_pull_a_farm(self):
		with self.assertRaises(NotPermitted) as ctx:
			self.pull(as_user=OUTSIDER)
		self.assertIn(FARM_CODE, str(ctx.exception))

	def test_non_member_cannot_push_to_an_existing_farm(self):
		item = entity_record("item")
		with self.assertRaises(NotPermitted):
			self.push([item], as_user=OUTSIDER)
		self.assertEqual(self.pull(as_user=OWNER)["records"], [])

	def test_non_member_cannot_create_a_farm_with_an_existing_code(self):
		other = farm_record(farm_id=OTHER_FARM_ID, code=FARM_CODE)
		with self.assertRaises(NotPermitted):
			self.push([other, entity_record("item", farm_id=OTHER_FARM_ID)], as_user=OUTSIDER)
		# the existing farm and its ownership are untouched
		farm = self.repo.find_farm_by_code(FARM_CODE)
		self.assertEqual(farm["record_id"], FARM_ID)
		self.assertEqual(self.pull(as_user=OWNER)["farm"]["owner_name"], "Grace Banda")

	def test_two_farms_are_isolated(self):
		self.create_farm(farm_id=OTHER_FARM_ID, farm_code=OTHER_FARM_CODE, as_user=WORKER, name="Peter's Farm")
		self.repo.switch_user(OWNER)
		self.push([entity_record("item")])
		self.repo.switch_user(WORKER)
		item_b = entity_record("item", farm_id=OTHER_FARM_ID)
		item_b["record_id"] = item_b["payload"]["id"] = "item-for-b"
		self.push([item_b], farm_code=OTHER_FARM_CODE)

		snap_a = self.pull(as_user=OWNER)
		snap_b = self.pull(farm_code=OTHER_FARM_CODE, as_user=WORKER)
		self.assertEqual(snap_a["farm"]["id"], FARM_ID)
		self.assertEqual(snap_b["farm"]["id"], OTHER_FARM_ID)
		self.assertEqual({m["user"] for m in snap_a["members"]}, {OWNER})
		self.assertEqual({m["user"] for m in snap_b["members"]}, {WORKER})
		self.assertEqual(len(snap_a["records"]), 1)
		self.assertEqual(len(snap_b["records"]), 1)
		self.assertEqual(snap_b["records"][0]["payload"]["farm_id"], OTHER_FARM_ID)

		# owner of farm A cannot push into farm B, nor pull it
		with self.assertRaises(NotPermitted):
			self.push([entity_record("item", farm_id=OTHER_FARM_ID)], farm_code=OTHER_FARM_CODE, as_user=OWNER)
		with self.assertRaises(NotPermitted):
			self.pull(farm_code=OTHER_FARM_CODE, as_user=OWNER)

	def test_worker_of_one_farm_cannot_read_or_write_another(self):
		self.create_farm(farm_id=OTHER_FARM_ID, farm_code=OTHER_FARM_CODE, as_user=MANAGER)
		self.join(WORKER)
		with self.assertRaises(NotPermitted):
			self.pull(farm_code=OTHER_FARM_CODE, as_user=WORKER)
		with self.assertRaises(NotPermitted):
			self.push([entity_record("item", farm_id=OTHER_FARM_ID)], farm_code=OTHER_FARM_CODE, as_user=WORKER)

	def test_pull_unknown_farm_is_not_found(self):
		with self.assertRaises(FarmNotFound):
			self.pull(farm_code="UNKNOWN1")

	def test_push_to_unknown_farm_without_farm_record_is_bad_request(self):
		with self.assertRaises(BadRequest):
			self.push([entity_record("item")], farm_code="UNKNOWN1")

	def test_record_id_collision_across_farms_is_rejected(self):
		self.push([entity_record("item")])  # item RECORD_IDS["item"] lives in farm A
		self.create_farm(farm_id=OTHER_FARM_ID, farm_code=OTHER_FARM_CODE, as_user=OUTSIDER)
		other = entity_record("item", farm_id=OTHER_FARM_ID)
		other["payload"]["farm_id"] = OTHER_FARM_ID
		feeding = entity_record("feeding", farm_id=OTHER_FARM_ID)
		feeding["record_id"] = feeding["payload"]["id"] = "feeding-for-b"
		outcome = self.push([other, feeding], farm_code=OTHER_FARM_CODE, as_user=OUTSIDER)
		results = outcome.response["results"]
		self.assertRejected(results[0], "invalid", "item", detail_contains="another farm")
		self.assertAccepted(results[1], "feeding")
		# farm A's item is untouched
		self.assertEqual(self.pull(as_user=OWNER)["records"][0]["payload"]["farm_id"], FARM_ID)

	def test_payload_farm_id_of_another_farm_is_rejected(self):
		item = entity_record("item")
		item["payload"]["farm_id"] = OTHER_FARM_ID
		outcome = self.push([item])
		self.assertRejected(outcome.response["results"][0], "invalid", "item", detail_contains="farm_id")

	def test_member_can_list_members_but_outsider_cannot(self):
		self.join(WORKER)
		self.repo.switch_user(WORKER)
		listed = list_members(self.repo, FARM_CODE)
		self.assertEqual({m["user"] for m in listed["members"]}, {OWNER, WORKER})
		self.assertEqual(listed["role"], "Worker")
		self.repo.switch_user(OUTSIDER)
		with self.assertRaises(NotPermitted):
			list_members(self.repo, FARM_CODE)


# ===========================================================================
# Farm settings permissions and LWW
# ===========================================================================


class FarmSettingsTests(FarmaTestCase):
	def setUp(self):
		super().setUp()
		self.create_farm()
		self.join(WORKER)
		self.join(MANAGER)

	def test_owner_can_update_farm_settings(self):
		updated = farm_record(updated_at=BASE + 1000, name="Chongwe Farm", currency="USD", feed_bag_kg=25)
		outcome = self.push([updated], as_user=OWNER)
		self.assertAccepted(outcome.response["results"][0], "farm", FARM_ID)
		snapshot = self.pull(as_user=OWNER)
		self.assertEqual(snapshot["farm"]["name"], "Chongwe Farm")
		self.assertEqual(snapshot["farm"]["currency"], "USD")
		self.assertEqual(snapshot["farm"]["feed_bag_kg"], 25)
		self.assertEqual(snapshot["farm"]["updated_at"], BASE + 1000)
		self.assertEqual(snapshot["farm"]["created_at"], BASE)
		self.assertEqual(snapshot["farm"]["code"], FARM_CODE)

	def test_manager_can_update_farm_settings(self):
		self.repo.switch_user(OWNER)
		set_member_role(self.repo, FARM_CODE, WORKER, "Manager")
		updated = farm_record(updated_at=BASE + 1000, name="Managed Farm")
		outcome = self.push([updated], as_user=WORKER)
		self.assertAccepted(outcome.response["results"][0], "farm", FARM_ID)
		self.assertEqual(self.pull()["farm"]["name"], "Managed Farm")

	def test_worker_cannot_change_farm_settings(self):
		updated = farm_record(updated_at=BASE + 1000, name="Hijacked Farm", currency="USD")
		item = entity_record("item", updated_at=BASE + 1000)
		outcome = self.push([updated, item], as_user=WORKER)
		results = outcome.response["results"]
		self.assertRejected(results[0], "forbidden", "farm", detail_contains="Owner or Manager")
		self.assertAccepted(results[1], "item")
		snapshot = self.pull()
		self.assertEqual(snapshot["farm"]["name"], "Chongwe Piggery")
		self.assertEqual(snapshot["farm"]["updated_at"], BASE)
		self.assertEqual(snapshot["farm"]["currency"], "ZMW")

	def test_worker_pushing_unchanged_farm_record_is_accepted(self):
		outcome = self.push([farm_record()], as_user=WORKER)
		self.assertAccepted(outcome.response["results"][0], "farm", FARM_ID)
		self.assertEqual(self.pull()["farm"]["name"], "Chongwe Piggery")

	def test_worker_pushing_unchanged_farm_record_with_newer_timestamp_is_accepted(self):
		outcome = self.push([farm_record(updated_at=BASE + 50)], as_user=WORKER)
		self.assertAccepted(outcome.response["results"][0], "farm", FARM_ID)
		self.assertEqual(self.pull()["farm"]["updated_at"], BASE + 50)

	def test_stale_farm_record_is_rejected_as_newer_on_server(self):
		outcome = self.push([farm_record(updated_at=BASE - 1, name="Old Name")])
		self.assertRejected(outcome.response["results"][0], "newer_on_server", "farm")
		self.assertEqual(self.pull()["farm"]["name"], "Chongwe Piggery")

	def test_farm_code_cannot_be_changed(self):
		changed = farm_record(updated_at=BASE + 1000)
		changed["payload"]["code"] = "NEWCODE9"
		outcome = self.push([changed])
		self.assertRejected(outcome.response["results"][0], "invalid", "farm", detail_contains="code cannot be changed")

	def test_farm_record_id_must_match_existing_farm(self):
		changed = farm_record(updated_at=BASE + 1000)
		changed["record_id"] = "99999999-9999-4999-8999-999999999999"
		changed["payload"]["id"] = changed["record_id"]
		outcome = self.push([changed])
		self.assertRejected(outcome.response["results"][0], "invalid", "farm", detail_contains="does not match")

	def test_farm_record_must_be_the_first_record(self):
		item = entity_record("item", updated_at=BASE + 10)
		farm = farm_record(updated_at=BASE + 20, name="Late Farm")
		outcome = self.push([item, farm])
		results = outcome.response["results"]
		self.assertAccepted(results[0], "item")
		self.assertRejected(results[1], "invalid", "farm", detail_contains="first record")
		self.assertEqual(self.pull()["farm"]["name"], "Chongwe Piggery")


# ===========================================================================
# Last-write-wins on normal entities
# ===========================================================================


class LastWriteWinsTests(FarmaTestCase):
	def setUp(self):
		super().setUp()
		self.create_farm()
		self.push([entity_record("item", updated_at=BASE)])
		self.item_id = RECORD_IDS["item"]

	def test_newer_write_is_accepted_and_replaces_payload(self):
		item = entity_record("item", updated_at=BASE + 500, name="Maize Bran Premium", reorder_level=8)
		outcome = self.push([item])
		self.assertAccepted(outcome.response["results"][0], "item", self.item_id)
		stored = self.record_in(self.pull(), "item", self.item_id)
		self.assertEqual(stored["updated_at"], BASE + 500)
		self.assertEqual(stored["payload"]["name"], "Maize Bran Premium")
		self.assertEqual(stored["payload"]["reorder_level"], 8)

	def test_older_write_is_rejected_with_newer_on_server(self):
		item = entity_record("item", updated_at=BASE - 1, name="Stale Name", reorder_level=99)
		outcome = self.push([item])
		self.assertRejected(outcome.response["results"][0], "newer_on_server", "item")
		stored = self.record_in(self.pull(), "item", self.item_id)
		self.assertEqual(stored["updated_at"], BASE)
		self.assertEqual(stored["payload"]["name"], "Maize Bran")
		self.assertEqual(stored["payload"]["reorder_level"], 5)

	def test_equal_timestamp_is_accepted(self):
		item = entity_record("item", updated_at=BASE, name="Same Timestamp Rename")
		outcome = self.push([item])
		self.assertAccepted(outcome.response["results"][0], "item", self.item_id)
		stored = self.record_in(self.pull(), "item", self.item_id)
		self.assertEqual(stored["payload"]["name"], "Same Timestamp Rename")
		self.assertEqual(stored["updated_at"], BASE)

	def test_mixed_batch_continues_and_preserves_order(self):
		farm = farm_record(updated_at=BASE + 1000)  # unchanged settings, newer stamp -> accepted
		older_item = entity_record("item", updated_at=BASE - 50, name="Old")
		newer_livestock = entity_record("livestock", updated_at=BASE + 1000)
		newer_feeding = entity_record("feeding", updated_at=BASE + 1000)
		outcome = self.push([farm, older_item, newer_livestock, newer_feeding])
		results = outcome.response["results"]
		self.assertEqual([r["entity"] for r in results], ["farm", "item", "livestock", "feeding"])
		self.assertAccepted(results[0], "farm")
		self.assertRejected(results[1], "newer_on_server", "item")
		self.assertAccepted(results[2], "livestock")
		self.assertAccepted(results[3], "feeding")
		snapshot = self.pull()
		self.assertEqual(self.record_in(snapshot, "item", self.item_id)["payload"]["name"], "Maize Bran")
		self.assertIn(RECORD_IDS["livestock"], {r["record_id"] for r in snapshot["records"]})
		self.assertIn(RECORD_IDS["feeding"], {r["record_id"] for r in snapshot["records"]})

	def test_entities_have_independent_record_id_namespaces(self):
		# The same record id may be used by different entities without colliding.
		shared = "shared-record-id"
		item = entity_record("item", updated_at=BASE + 10)
		item["record_id"] = shared
		item["payload"]["id"] = shared
		living = entity_record("livestock", updated_at=BASE + 10)
		living["record_id"] = shared
		living["payload"]["id"] = shared
		outcome = self.push([item, living])
		self.assertAccepted(outcome.response["results"][0], "item", shared)
		self.assertAccepted(outcome.response["results"][1], "livestock", shared)
		ids = {(r["entity"], r["record_id"]) for r in self.pull()["records"]}
		self.assertIn(("item", shared), ids)
		self.assertIn(("livestock", shared), ids)

	def test_archived_and_negative_balances_are_not_blocked(self):
		# Contract: the server must not block offline recording decisions such as
		# feeding more than stock on hand; stock is derived from signed deltas.
		move = entity_record("stock_move", updated_at=BASE + 10, delta=-50, reason="Feed", ref_type="feeding")
		archived_item = entity_record("item", updated_at=BASE + 20, archived=1)
		outcome = self.push([move, archived_item])
		self.assertAccepted(outcome.response["results"][0], "stock_move")
		self.assertAccepted(outcome.response["results"][1], "item")
		snapshot = self.pull()
		stored_move = self.record_in(snapshot, "stock_move", RECORD_IDS["stock_move"])
		self.assertEqual(stored_move["payload"]["delta"], -50)
		stored_item = self.record_in(snapshot, "item", self.item_id)
		self.assertEqual(stored_item["payload"]["archived"], 1)


# ===========================================================================
# Append-only stock moves
# ===========================================================================


class StockMoveTests(FarmaTestCase):
	def setUp(self):
		super().setUp()
		self.create_farm()
		self.move_id = RECORD_IDS["stock_move"]

	def test_duplicate_stock_move_is_an_accepted_noop(self):
		first = entity_record("stock_move", updated_at=BASE)
		outcome = self.push([first])
		self.assertAccepted(outcome.response["results"][0], "stock_move", self.move_id)

		second = entity_record("stock_move", updated_at=BASE + 10_000, delta=999, note="tampered")
		outcome = self.push([second])
		result = outcome.response["results"][0]
		self.assertAccepted(result, "stock_move", self.move_id, reason="duplicate")
		self.assertEqual(outcome.accepted, [])

		stored = self.record_in(self.pull(), "stock_move", self.move_id)
		self.assertEqual(stored["updated_at"], BASE)
		self.assertEqual(stored["payload"]["delta"], 10)
		self.assertEqual(stored["payload"]["note"], "Opening stock purchase")

	def test_duplicate_stock_move_in_the_same_batch(self):
		first = entity_record("stock_move", updated_at=BASE, delta=10)
		second = entity_record("stock_move", updated_at=BASE + 1, delta=99)
		outcome = self.push([first, second])
		results = outcome.response["results"]
		self.assertAccepted(results[0], "stock_move", self.move_id)
		self.assertAccepted(results[1], "stock_move", self.move_id, reason="duplicate")
		moves = [r for r in self.pull()["records"] if r["entity"] == "stock_move"]
		self.assertEqual(len(moves), 1)
		self.assertEqual(moves[0]["payload"]["delta"], 10)

	def test_older_duplicate_stock_move_is_still_a_duplicate(self):
		self.push([entity_record("stock_move", updated_at=BASE)])
		older = entity_record("stock_move", updated_at=BASE - 100, delta=7)
		outcome = self.push([older])
		self.assertAccepted(outcome.response["results"][0], "stock_move", self.move_id, reason="duplicate")

	def test_stock_move_duplicate_does_not_require_newer_timestamp(self):
		self.push([entity_record("stock_move", updated_at=BASE)])
		newer = entity_record("stock_move", updated_at=BASE + 5, delta=11)
		newer["payload"]["reason"] = "Adjustment"
		outcome = self.push([newer])
		self.assertAccepted(outcome.response["results"][0], "stock_move", self.move_id, reason="duplicate")
		stored = self.record_in(self.pull(), "stock_move", self.move_id)
		self.assertEqual(stored["payload"]["reason"], "Purchase")

	def test_adjustment_moves_append_normally(self):
		move = entity_record("stock_move", updated_at=BASE + 1, delta=-3, reason="Adjustment", ref_type="adjustment")
		outcome = self.push([move, move])
		results = outcome.response["results"]
		self.assertAccepted(results[0], "stock_move", self.move_id)
		self.assertAccepted(results[1], "stock_move", self.move_id, reason="duplicate")


# ===========================================================================
# Validation: invalid records are reported per record and never stop the batch
# ===========================================================================


class ValidationTests(FarmaTestCase):
	def setUp(self):
		super().setUp()
		self.create_farm()

	def _invalid_item(self, **overrides):
		rec = entity_record("item", updated_at=BASE + 10)
		rec["payload"].update(overrides)
		return rec

	def test_invalid_enum_value_is_rejected_with_detail(self):
		bad = self._invalid_item(category="Bogus")
		good = entity_record("livestock", updated_at=BASE + 10)
		outcome = self.push([bad, good])
		results = outcome.response["results"]
		self.assertRejected(results[0], "invalid", "item", detail_contains="category")
		self.assertIn("Feed", results[0]["detail"])
		self.assertAccepted(results[1], "livestock", RECORD_IDS["livestock"])
		self.assertEqual(len(self.pull()["records"]), 1)

	def test_missing_required_fields_are_invalid(self):
		payloads = entity_payloads()
		required = {
			"item": ["name", "category"],
			"stock_move": ["item_id", "delta", "date", "reason"],
			"livestock": ["species"],
			"livestock_event": ["livestock_id", "type", "count", "date"],
			"ration": ["name", "output_item_id"],
			"mix_batch": ["output_item_id", "output_qty", "date"],
			"feeding": ["feed_item_id", "date", "qty", "meal"],
			"operation": ["activity", "scope_type", "date", "status"],
			"treatment": ["medicine_item_id", "date", "qty_used"],
			"sample": ["type", "date"],
		}
		for entity, fields in required.items():
			for field in fields:
				with self.subTest(entity=entity, field=field):
					rec = record(entity, payloads[entity]["id"], copy.deepcopy(payloads[entity]), BASE + 10)
					rec["payload"].pop(field)
					outcome = self.push([rec])
					result = outcome.response["results"][0]
					self.assertRejected(result, "invalid", entity, detail_contains=field)

	def test_unknown_entity_is_invalid_and_batch_continues(self):
		unknown = record("widget", "widget-1", {"id": "widget-1"}, BASE + 10)
		good = entity_record("item", updated_at=BASE + 10)
		outcome = self.push([unknown, good])
		results = outcome.response["results"]
		self.assertRejected(results[0], "invalid", "widget", detail_contains="Unknown entity")
		self.assertAccepted(results[1], "item")

	def test_member_entity_is_server_managed_and_cannot_be_pushed(self):
		member = record(
			"member",
			f"{FARM_CODE}:worker1",
			{
				"id": f"{FARM_CODE}:worker1",
				"farm_id": FARM_ID,
				"user": WORKER,
				"display_name": "Peter Phiri",
				"role": "Owner",
				"active": 1,
				"updated_at": BASE + 10,
			},
			BASE + 10,
		)
		outcome = self.push([member])
		self.assertRejected(outcome.response["results"][0], "invalid", "member", detail_contains="server-managed")
		self.assertEqual(len(self.pull()["members"]), 1)

	def test_malformed_envelopes_are_invalid_and_do_not_stop_the_batch(self):
		good = entity_record("item", updated_at=BASE + 10)
		bad_records = [
			("not-an-object", "record must be a JSON object"),
			({"record_id": "x", "payload": {}, "updated_at": BASE}, "entity is required"),
			({"entity": "item", "payload": {}, "updated_at": BASE}, "record_id is required"),
			({"entity": "item", "record_id": "x", "payload": {}, "updated_at": BASE}, None),
			({"entity": "item", "record_id": "x", "updated_at": BASE}, "payload must be a JSON object"),
			({"entity": "item", "record_id": "x", "payload": {}, "team": 1}, "updated_at is required"),
			({"entity": "item", "record_id": "x", "payload": {}, "updated_at": "not-a-time"}, "updated_at"),
			({"entity": "item", "record_id": "bad id", "payload": {}, "updated_at": BASE}, "record_id"),
			({"entity": "item", "record_id": "x", "payload": [], "updated_at": BASE}, "payload must be a JSON object"),
		]
		records = []
		for bad, _expected in bad_records:
			records.append(bad)
		records.append(good)
		outcome = self.push(records)
		results = outcome.response["results"]
		self.assertEqual(len(results), len(records))
		for index, (bad, expected) in enumerate(bad_records):
			with self.subTest(index=index, bad=bad):
				result = results[index]
				self.assertFalse(result["accepted"], result)
				self.assertEqual(result["reason"], "invalid", result)
				self.assertTrue(result.get("detail"), result)
				if expected:
					self.assertIn(expected, result["detail"])
		self.assertAccepted(results[-1], "item", RECORD_IDS["item"])

	def test_payload_id_and_farm_id_must_match_envelope(self):
		bad_item = entity_record("item", updated_at=BASE + 10)
		bad_item["payload"]["id"] = "some-other-id"
		bad_livestock = entity_record("livestock", updated_at=BASE + 10)
		bad_livestock["payload"]["id"] = "other-animal"
		outcome = self.push([bad_item, bad_livestock])
		results = outcome.response["results"]
		self.assertRejected(results[0], "invalid", "item", detail_contains="payload.id")
		self.assertRejected(results[1], "invalid", "livestock", detail_contains="payload.id")

	def test_missing_payload_id_and_farm_id_are_filled_from_envelope_and_farm(self):
		item = entity_record("item", updated_at=BASE + 10)
		item["payload"].pop("id")
		item["payload"].pop("farm_id")
		outcome = self.push([item])
		self.assertAccepted(outcome.response["results"][0], "item")
		stored = self.record_in(self.pull(), "item", RECORD_IDS["item"])["payload"]
		self.assertEqual(stored["id"], RECORD_IDS["item"])
		self.assertEqual(stored["farm_id"], FARM_ID)

	def test_bad_types_dates_and_enums_are_invalid(self):
		base_entity = "item"
		cases = [
			("item", {"reorder_level": "not-a-number"}, "reorder_level"),
			("item", {"withdrawal_days": 1.5}, "withdrawal_days must be an integer"),
			("item", {"expiry_date": "30/06/2026"}, "expiry_date"),
			("item", {"expiry_date": "2026-13-40"}, "expiry_date"),
			("item", {"archived": "maybe"}, "archived"),
			("item", {"name": ["not", "text"]}, "name"),
			("stock_move", {"delta": "abc"}, "delta"),
			("stock_move", {"date": ""}, "date"),
			("stock_move", {"reason": "Stolen"}, "reason"),
			("stock_move", {"item_id": ""}, "item_id"),
			("livestock", {"is_individual": 1, "count": 3}, "individual"),
			("livestock", {"is_individual": 0, "count": -1}, "negative"),
			("livestock_event", {"type": "Mortality", "count": 0}, "positive"),
			("livestock_event", {"type": "Sold", "count": -2}, "positive"),
			("livestock_event", {"type": "Adjustment", "count": 0}, "Adjustment"),
			("feeding", {"qty": 0}, "qty"),
			("feeding", {"qty": -0.5}, "qty"),
			("feeding", {"meal": "Brunch"}, "meal"),
			("operation", {"status": "Overdue"}, "status"),
			("operation", {"scope_type": "pen"}, "scope_type"),
			("operation", {"repeat_days": -1}, "repeat_days"),
			("operation", {"repeat_days": 2.5}, "repeat_days"),
			("operation", {"date": "2026-02-30"}, "date"),
			("treatment", {"qty_used": None}, "qty_used"),
			("treatment", {"follow_up_date": "tomorrow"}, "follow_up_date"),
			("sample", {"type": "Weigh-in", "avg_weight": None}, "avg_weight"),
			("sample", {"type": "Weigh-in", "avg_weight": 0}, "avg_weight"),
			("sample", {"type": "Weigh-in", "sample_count": 0}, "sample_count"),
			("sample", {"type": "Feed sample", "description": "", "avg_weight": None}, "description"),
			("sample", {"type": "Other", "description": "   ", "avg_weight": None}, "description"),
			("ration", {"components_json": {"item_id": "x"}}, "components_json"),
			("ration", {"components_json": "not json"}, "components_json"),
			("ration", {"components_json": ["maize", 60]}, "components_json"),
			("mix_batch", {"components_json": [["nested"]]}, "components_json"),
		]
		payloads = entity_payloads()
		for entity, overrides, expected in cases:
			with self.subTest(entity=entity, overrides=overrides):
				rec = record(entity, payloads[entity]["id"], copy.deepcopy(payloads[entity]), BASE + 10)
				rec["payload"].update(overrides)
				outcome = self.push([rec])
				result = outcome.response["results"][0]
				self.assertRejected(result, "invalid", entity, detail_contains=expected)
		self.assertEqual(self.pull()["records"], [])

	def test_valid_edge_values_are_accepted(self):
		payloads = entity_payloads()
		cases = [
			("livestock", {"is_individual": 1, "count": 1, "tag": "PIG-001", "name": "Sow 12"}),
			("livestock", {"is_individual": 1, "count": 0, "tag": "PIG-002", "name": "Sow 13"}),
			("livestock_event", {"type": "Adjustment", "count": -2}),
			("livestock_event", {"type": "Adjustment", "count": 4}),
			("feeding", {"qty": 0.25}),
			("sample", {"type": "Feed sample", "avg_weight": None, "sample_count": 0, "description": "Soybean quality check"}),
			("sample", {"type": "Other", "avg_weight": None, "description": "Dung consistency"}),
			("operation", {"repeat_days": None, "next_date": None, "scope_id": None, "scope_type": "farm", "status": "Done", "completed_at": "2026-12-06"}),
			("treatment", {"follow_up_of": RECORD_IDS["treatment"], "follow_up_done": 1, "withdrawal_days": 0, "withdrawal_end_date": ""}),
			("item", {"expiry_date": ""}),
		]
		for index, (entity, overrides) in enumerate(cases):
			with self.subTest(entity=entity, overrides=overrides):
				rid = f"edge-{index}"
				rec = record(entity, rid, copy.deepcopy(payloads[entity]), BASE + 10)
				rec["payload"]["id"] = rid
				rec["payload"].update(overrides)
				outcome = self.push([rec])
				self.assertAccepted(outcome.response["results"][0], entity, rid)

	def test_tolerant_coercions_numeric_strings_and_booleans(self):
		item = entity_record("item", updated_at=BASE + 10, archived="true", reorder_level="7.5", withdrawal_days="3")
		outcome = self.push([item])
		self.assertAccepted(outcome.response["results"][0], "item")
		stored = self.record_in(self.pull(), "item", RECORD_IDS["item"])["payload"]
		self.assertEqual(stored["archived"], 1)
		self.assertEqual(stored["reorder_level"], 7.5)
		self.assertEqual(stored["withdrawal_days"], 3)

		living = entity_record("livestock", updated_at=BASE + 10, is_individual="true", count="1", tag="PIG-009")
		outcome = self.push([living])
		self.assertAccepted(outcome.response["results"][0], "livestock")
		stored = self.record_in(self.pull(), "livestock", RECORD_IDS["livestock"])["payload"]
		self.assertEqual(stored["is_individual"], 1)
		self.assertEqual(stored["count"], 1)

		group = entity_record("livestock", updated_at=BASE + 20, is_individual="0", count="24")
		group["record_id"] = group["payload"]["id"] = "livestock-group-2"
		outcome = self.push([group])
		self.assertAccepted(outcome.response["results"][0], "livestock", "livestock-group-2")
		stored = self.record_in(self.pull(), "livestock", "livestock-group-2")["payload"]
		self.assertEqual(stored["is_individual"], 0)
		self.assertEqual(stored["count"], 24)

	def test_components_json_as_text_is_returned_as_array(self):
		components = [{"item_id": "i1", "item_name": "Maize", "parts": 60}]
		ration = entity_record("ration", updated_at=BASE + 10, components_json=json.dumps(components))
		outcome = self.push([ration])
		self.assertAccepted(outcome.response["results"][0], "ration")
		stored = self.record_in(self.pull(), "ration", RECORD_IDS["ration"])["payload"]
		self.assertEqual(stored["components_json"], components)

	def test_extra_payload_keys_are_dropped_and_missing_optional_fields_defaulted(self):
		item = entity_record("item", updated_at=BASE + 10)
		item["payload"]["unexpected_extra"] = {"nested": True}
		for optional in ("supplier", "notes", "photo_path", "batch_no", "unit"):
			item["payload"].pop(optional)
		outcome = self.push([item])
		self.assertAccepted(outcome.response["results"][0], "item")
		stored = self.record_in(self.pull(), "item", RECORD_IDS["item"])["payload"]
		self.assertNotIn("unexpected_extra", stored)
		self.assertEqual(list(stored.keys()), list(ENTITIES["item"].keys))
		self.assertEqual(stored["supplier"], "")
		self.assertEqual(stored["notes"], "")
		self.assertEqual(stored["archived"], 0)
		self.assertEqual(stored["reorder_level"], 5)
		self.assertEqual(stored["expiry_date"], "2026-06-30")

	def test_explicit_null_optional_values_are_preserved(self):
		operation = entity_record(
			"operation",
			updated_at=BASE + 10,
			repeat_days=None,
			next_date=None,
			scope_id=None,
			completed_at=None,
			scope_type="farm",
		)
		sample = entity_record("sample", updated_at=BASE + 10, type="Other", avg_weight=None, description="Dung check")
		blank = entity_record("treatment", updated_at=BASE + 10, follow_up_date="", withdrawal_end_date="", follow_up_of="")
		outcome = self.push([operation, sample, blank])
		for result in outcome.response["results"]:
			self.assertAccepted(result)
		snapshot = self.pull()
		op = self.record_in(snapshot, "operation", RECORD_IDS["operation"])["payload"]
		self.assertIsNone(op["repeat_days"])
		self.assertIsNone(op["next_date"])
		self.assertIsNone(op["scope_id"])
		self.assertIsNone(op["completed_at"])
		smp = self.record_in(snapshot, "sample", RECORD_IDS["sample"])["payload"]
		self.assertIsNone(smp["avg_weight"])
		trt = self.record_in(snapshot, "treatment", RECORD_IDS["treatment"])["payload"]
		self.assertEqual(trt["follow_up_date"], "")
		self.assertEqual(trt["withdrawal_end_date"], "")
		self.assertEqual(trt["follow_up_of"], "")

	def test_invalid_record_ids_are_rejected(self):
		item = entity_record("item", updated_at=BASE + 10)
		for bad_id in ("", " leading", "trailing ", "has space", "slash/inside", "x" * 141, "quote\"inside", "é-accent"):
			with self.subTest(record_id=bad_id):
				rec = copy.deepcopy(item)
				rec["record_id"] = bad_id
				rec["payload"]["id"] = bad_id
				outcome = self.push([rec])
				result = outcome.response["results"][0]
				self.assertFalse(result["accepted"], result)
				self.assertEqual(result["reason"], "invalid")
				self.assertIn("record_id", result["detail"])

	def test_valid_non_uuid_record_ids_are_accepted(self):
		item = entity_record("item", updated_at=BASE + 10)
		item["record_id"] = "item-1"
		item["payload"]["id"] = "item-1"
		outcome = self.push([item])
		self.assertAccepted(outcome.response["results"][0], "item", "item-1")

	def test_unexpected_repository_failure_is_isolated_to_that_record(self):
		bad = entity_record("item", updated_at=BASE + 10)
		bad["record_id"] = bad["payload"]["id"] = "item-fails"
		bad["payload"]["name"] = "Will fail"
		good = entity_record("livestock", updated_at=BASE + 10)
		self.repo.fail_writes[("item", "item-fails")] = RuntimeError("simulated DB glitch")
		outcome = self.push([bad, good])
		results = outcome.response["results"]
		self.assertRejected(results[0], "error", "item", detail_contains="Unexpected error")
		self.assertAccepted(results[1], "livestock", RECORD_IDS["livestock"])
		# rolled back only the failed record; good record committed
		snapshot = self.pull()
		self.assertEqual([r["record_id"] for r in snapshot["records"]], [RECORD_IDS["livestock"]])
		self.assertTrue(self.repo.errors)
		self.assertGreaterEqual(self.repo.commits, 1)

	def test_repository_validation_error_is_reported_as_invalid(self):
		bad = entity_record("item", updated_at=BASE + 10)
		bad["record_id"] = bad["payload"]["id"] = "item-db-invalid"
		self.repo.fail_writes[("item", "item-db-invalid")] = RecordInvalid("database rejected the row")
		outcome = self.push([bad])
		self.assertRejected(outcome.response["results"][0], "invalid", "item", detail_contains="database rejected the row")

	def test_oversized_payload_is_invalid(self):
		item = entity_record("item", updated_at=BASE + 10, notes="x" * 70_000)
		outcome = self.push([item])
		result = outcome.response["results"][0]
		self.assertRejected(result, "invalid", "item")
		self.assertTrue(result.get("detail"))


# ===========================================================================
# Batch limits and robust argument parsing
# ===========================================================================


class BatchAndParsingTests(FarmaTestCase):
	def test_batch_of_100_records_is_accepted(self):
		records = [farm_record()]
		for index in range(MAX_BATCH_SIZE - 1):
			item = entity_record("item", updated_at=BASE + 10)
			item["record_id"] = item["payload"]["id"] = f"bulk-item-{index:03d}"
			records.append(item)
		self.assertEqual(len(records), MAX_BATCH_SIZE)
		outcome = self.push(records)
		results = outcome.response["results"]
		self.assertEqual(len(results), MAX_BATCH_SIZE)
		self.assertTrue(all(r["accepted"] for r in results), [r for r in results if not r["accepted"]][:3])
		self.assertEqual(len(self.pull()["records"]), MAX_BATCH_SIZE - 1)

	def test_batch_over_100_records_is_rejected_before_anything_is_written(self):
		records = [farm_record()]
		for index in range(MAX_BATCH_SIZE):
			item = entity_record("item", updated_at=BASE + 10)
			item["record_id"] = item["payload"]["id"] = f"bulk-item-{index:03d}"
			records.append(item)
		with self.assertRaises(BadRequest) as ctx:
			self.push(records)
		self.assertIn(str(MAX_BATCH_SIZE), str(ctx.exception))
		self.assertIsNone(self.repo.find_farm_by_code(FARM_CODE))
		self.assertEqual(self.repo.commits, 0)

	def test_batch_cap_also_applies_to_existing_farm(self):
		self.create_farm()
		records = []
		for index in range(MAX_BATCH_SIZE + 1):
			item = entity_record("item", updated_at=BASE + 10)
			item["record_id"] = item["payload"]["id"] = f"bulk-item-{index:03d}"
			records.append(item)
		with self.assertRaises(BadRequest):
			self.push(records)
		self.assertEqual(self.pull()["records"], [])

	def test_records_argument_variants(self):
		records = [farm_record(), entity_record("item", updated_at=BASE + 10)]
		variants = {
			"list": records,
			"json string": json.dumps(records),
			"json string with BOM": "\ufeff" + json.dumps(records),
			"double-encoded json": json.dumps(json.dumps(records)),
			"bytes": json.dumps(records).encode("utf-8"),
		}
		for label, raw in variants.items():
			with self.subTest(variant=label):
				repo = InMemoryRepository(now_ms=NOW, display_names={OWNER: "Grace Banda"})
				repo.switch_user(OWNER)
				outcome = sync_push(repo, FARM_CODE, raw)
				self.assertEqual(len(outcome.response["results"]), 2)
				self.assertTrue(all(r["accepted"] for r in outcome.response["results"]))

	def test_invalid_records_argument_is_a_clear_bad_request(self):
		cases = {
			"None": None,
			"empty string": "",
			"broken JSON": "[{not json",
			"object instead of array": json.dumps({"entity": "farm"}),
			"number": "42",
			"plain text": "hello",
			"array of strings": json.dumps(["a", "b"]),
		}
		for label, raw in cases.items():
			with self.subTest(case=label):
				with self.assertRaises(BadRequest):
					sync_push(self.repo, FARM_CODE, raw)
		self.assertIsNone(self.repo.find_farm_by_code(FARM_CODE))
		# A JSON array of non-objects is parsed, then each entry is invalid.
		repo = InMemoryRepository(now_ms=NOW, display_names={OWNER: "Grace Banda"})
		repo.switch_user(OWNER)
		# ... unless the first record is not a farm and the farm doesn't exist.
		with self.assertRaises(BadRequest):
			sync_push(repo, FARM_CODE, json.dumps([1, "two", None]))
		sync_push(repo, FARM_CODE, [farm_record()])
		outcome = sync_push(repo, FARM_CODE, json.dumps([1, "two", None]))
		self.assertTrue(all(r["reason"] == "invalid" for r in outcome.response["results"]))

	def test_farm_code_argument_handling(self):
		repo = InMemoryRepository(now_ms=NOW, display_names={OWNER: "Grace Banda"})
		repo.switch_user(OWNER)
		# JSON-quoted and whitespace-padded codes are accepted, and creation preserves the code.
		outcome = sync_push(repo, '"  FARMA001  "', [farm_record()])
		self.assertTrue(outcome.response["results"][0]["accepted"])
		self.assertEqual(repo.find_farm_by_code("FARMA001")["code"], "FARMA001")
		for bad in (None, "", "   ", "HAS SPACE", "BAD/SLASH", "x" * 41):
			with self.subTest(bad=bad):
				with self.assertRaises(BadRequest):
					sync_pull(repo, bad)

	def test_parse_helpers(self):
		self.assertEqual(parse_json_text(json.dumps(json.dumps([1, 2]))), [1, 2])
		self.assertEqual(parse_records_arg(b'[{"a": 1}]'), [{"a": 1}])
		with self.assertRaises(BadRequest):
			parse_records_arg("{")
		with self.assertRaises(BadRequest):
			parse_records_arg("null")

	def test_updated_at_may_be_numeric_string_or_integral_float(self):
		self.create_farm()
		item = entity_record("item", updated_at=BASE + 10)
		item["updated_at"] = str(BASE + 10)
		outcome = self.push([item])
		self.assertAccepted(outcome.response["results"][0], "item")
		item2 = entity_record("item", updated_at=BASE + 20, name="Float Timestamp")
		item2["updated_at"] = float(BASE + 20)
		outcome = self.push([item2])
		self.assertAccepted(outcome.response["results"][0], "item")
		self.assertEqual(self.record_in(self.pull(), "item", RECORD_IDS["item"])["updated_at"], BASE + 20)

	def test_non_finite_numbers_in_direct_python_payloads_are_invalid(self):
		self.create_farm()
		item = entity_record("item", updated_at=BASE + 10, reorder_level=float("nan"))
		outcome = self.push([item])
		self.assertRejected(outcome.response["results"][0], "invalid", "item", detail_contains="reorder_level")


# ===========================================================================
# Failure isolation, rollback and creation races
# ===========================================================================


class FailureHandlingTests(FarmaTestCase):
	def test_farm_update_failure_is_an_error_result_and_batch_continues(self):
		self.create_farm()
		self.repo.fail_farm_update = RuntimeError("simulated failure")
		updated = farm_record(updated_at=BASE + 1000, name="New Name")
		item = entity_record("item", updated_at=BASE + 1000)
		outcome = self.push([updated, item])
		results = outcome.response["results"]
		self.assertRejected(results[0], "error", "farm", detail_contains="Unexpected error")
		self.assertAccepted(results[1], "item")
		self.repo.fail_farm_update = None
		self.assertEqual(self.pull()["farm"]["name"], "Chongwe Piggery")
		self.assertTrue(self.repo.errors)

	def test_farm_create_failure_rolls_back_and_propagates(self):
		self.repo.fail_farm_create = RuntimeError("simulated DB outage")
		with self.assertRaises(RuntimeError):
			self.push([farm_record()])
		self.assertEqual(self.repo.farms, {})
		self.assertEqual(self.repo.members, {})
		self.assertEqual(self.repo.commits, 0)

	def test_farm_id_conflict_is_a_clear_bad_request(self):
		self.create_farm()
		conflict = farm_record(farm_id=FARM_ID, code=OTHER_FARM_CODE)
		with self.assertRaises(BadRequest) as ctx:
			self.push([conflict], farm_code=OTHER_FARM_CODE, as_user=OUTSIDER)
		self.assertIn("already in use", str(ctx.exception))

	def test_concurrent_first_push_race_falls_back_to_existing_farm(self):
		self.create_farm()
		self.repo.hide_first_lookup = True
		item = entity_record("item", updated_at=BASE + 10)
		outcome = self.push([farm_record(), item])
		results = outcome.response["results"]
		self.assertAccepted(results[0], "farm", FARM_ID)
		self.assertAccepted(results[1], "item", RECORD_IDS["item"])
		self.assertEqual(len(self.pull()["records"]), 1)

	def test_commit_happens_once_per_push(self):
		self.create_farm()
		before = self.repo.commits
		self.push([entity_record("item", updated_at=BASE + 10)])
		self.assertEqual(self.repo.commits, before + 1)


# ===========================================================================
# Member management (Owner only)
# ===========================================================================


class MemberManagementTests(FarmaTestCase):
	def setUp(self):
		super().setUp()
		self.create_farm()
		self.join(WORKER)
		self.join(MANAGER)

	def test_owner_can_promote_and_demote_members(self):
		self.repo.switch_user(OWNER)
		updated = set_member_role(self.repo, FARM_CODE, WORKER, "Manager")
		self.assertEqual(updated["member"]["role"], "Manager")
		self.assertEqual(updated["member"]["user"], WORKER)
		self.assertEqual(updated["member"]["updated_at"], NOW)
		self.assertEqual(self.pull(as_user=WORKER)["role"], "Manager")

		self.repo.switch_user(OWNER)
		demoted = set_member_role(self.repo, FARM_CODE, WORKER, "Viewer")
		self.assertEqual(demoted["member"]["role"], "Viewer")
		self.assertEqual(self.pull(as_user=WORKER)["role"], "Viewer")
		# viewers can still pull and push (the app decides what to show; the API does not block writes)
		self.assertEqual(len(self.pull(as_user=WORKER)["members"]), 3)

	def test_promoted_manager_can_update_farm_settings(self):
		self.repo.switch_user(OWNER)
		set_member_role(self.repo, FARM_CODE, WORKER, "Manager")
		outcome = self.push([farm_record(updated_at=BASE + 1000, feed_bag_kg=60)], as_user=WORKER)
		self.assertAccepted(outcome.response["results"][0], "farm")
		self.assertEqual(self.pull()["farm"]["feed_bag_kg"], 60)

	def test_manager_and_worker_cannot_manage_members(self):
		for user, role in ((WORKER, "Worker"), (MANAGER, "Manager")):
			with self.subTest(user=user, role=role):
				self.repo.switch_user(user)
				with self.assertRaises(NotPermitted):
					set_member_role(self.repo, FARM_CODE, WORKER, "Owner")
				with self.assertRaises(NotPermitted):
					remove_member(self.repo, FARM_CODE, WORKER)
		self.assertEqual(self.pull(as_user=WORKER)["role"], "Worker")

	def test_outsider_cannot_manage_members(self):
		self.repo.switch_user(OUTSIDER)
		with self.assertRaises(NotPermitted):
			set_member_role(self.repo, FARM_CODE, WORKER, "Manager")
		with self.assertRaises(NotPermitted):
			remove_member(self.repo, FARM_CODE, WORKER)

	def test_invalid_role_and_unknown_target_are_bad_requests(self):
		self.repo.switch_user(OWNER)
		with self.assertRaises(BadRequest):
			set_member_role(self.repo, FARM_CODE, WORKER, "Supervisor")
		with self.assertRaises(BadRequest):
			set_member_role(self.repo, FARM_CODE, OUTSIDER, "Worker")
		with self.assertRaises(BadRequest):
			remove_member(self.repo, FARM_CODE, OUTSIDER)

	def test_last_owner_cannot_be_demoted_or_removed(self):
		self.repo.switch_user(OWNER)
		with self.assertRaises(BadRequest) as ctx:
			set_member_role(self.repo, FARM_CODE, OWNER, "Manager")
		self.assertIn("last active Owner", str(ctx.exception))
		with self.assertRaises(BadRequest) as ctx:
			remove_member(self.repo, FARM_CODE, OWNER)
		self.assertIn("last active Owner", str(ctx.exception))
		self.assertEqual(self.pull()["role"], "Owner")

	def test_owner_can_promote_co_owner_and_step_down(self):
		self.repo.switch_user(OWNER)
		set_member_role(self.repo, FARM_CODE, WORKER, "Owner")
		self.assertEqual(self.pull(as_user=WORKER)["role"], "Owner")
		# Now there are two active Owners, so the original Owner may step down.
		stepped = set_member_role(self.repo, FARM_CODE, OWNER, "Manager")
		self.assertEqual(stepped["member"]["role"], "Manager")
		self.assertEqual(self.pull(as_user=OWNER)["role"], "Manager")
		# The remaining Owner is protected.
		self.repo.switch_user(WORKER)
		with self.assertRaises(BadRequest):
			remove_member(self.repo, FARM_CODE, WORKER)

	def test_remove_member_deactivates_and_blocks_access_until_rejoin(self):
		self.repo.switch_user(OWNER)
		removed = remove_member(self.repo, FARM_CODE, WORKER)
		self.assertEqual(removed["member"]["active"], 0)
		self.assertEqual(removed["member"]["role"], "Worker")
		self.assertEqual(len(removed["members"]), 3)
		inactive = [m for m in removed["members"] if m["user"] == WORKER][0]
		self.assertEqual(inactive["active"], 0)

		with self.assertRaises(NotPermitted):
			self.pull(as_user=WORKER)
		with self.assertRaises(NotPermitted):
			self.push([entity_record("item", updated_at=BASE + 10)], as_user=WORKER)
		# inactive members are still listed for the Owner
		self.assertEqual(len(self.pull(as_user=OWNER)["members"]), 3)

		# joining again reactivates the same row as a Worker
		rejoined = self.join(WORKER)
		self.assertEqual(rejoined["role"], "Worker")
		self.assertEqual(len(rejoined["members"]), 3)
		active = [m for m in rejoined["members"] if m["user"] == WORKER][0]
		self.assertEqual(active["active"], 1)
		self.assertEqual(len(self.pull(as_user=WORKER)["members"]), 3)

	def test_removed_owner_rejoins_as_worker(self):
		self.repo.switch_user(OWNER)
		set_member_role(self.repo, FARM_CODE, WORKER, "Owner")
		self.repo.switch_user(WORKER)
		removed = remove_member(self.repo, FARM_CODE, OWNER)
		self.assertEqual(removed["member"]["active"], 0)
		with self.assertRaises(NotPermitted):
			self.pull(as_user=OWNER)
		rejoined = self.join(OWNER)
		self.assertEqual(rejoined["role"], "Worker")

	def test_member_role_changes_bump_updated_at(self):
		self.repo.switch_user(OWNER)
		self.repo.advance(5000)
		updated = set_member_role(self.repo, FARM_CODE, WORKER, "Manager")
		self.assertEqual(updated["member"]["updated_at"], NOW + 5000)
		removed = remove_member(self.repo, FARM_CODE, WORKER)
		self.assertEqual(removed["member"]["updated_at"], NOW + 5000)


# ===========================================================================
# Schema helpers (titles, column mapping)
# ===========================================================================


class SchemaHelperTests(unittest.TestCase):
	def test_titles_are_short_human_strings(self):
		payloads = entity_payloads()
		titles = {entity: build_title(entity, payload) for entity, payload in payloads.items()}
		self.assertEqual(titles["item"], "Maize Bran · Bag")
		self.assertIn("+10", titles["stock_move"])
		self.assertIn("Purchase", titles["stock_move"])
		self.assertIn("Growers Pen A", titles["livestock"])
		self.assertIn("Birth 3", titles["livestock_event"])
		self.assertEqual(titles["ration"], "Grower Mash → Grower Mash")
		self.assertIn("Grower Mash 4 Bag", titles["mix_batch"])
		self.assertIn("Grower Mash 0.5 Bag", titles["feeding"])
		self.assertIn("Deworm growers", titles["operation"])
		self.assertIn("Oxytetracycline", titles["treatment"])
		self.assertIn("Weigh-in", titles["sample"])
		self.assertEqual(build_title("farm", farm_payload()), "Chongwe Piggery (FARMA001)")
		self.assertEqual(build_title("member", {"display_name": "Peter Phiri", "role": "Worker", "active": 1}), "Peter Phiri · Worker")
		self.assertEqual(build_title("member", {"display_name": "Peter Phiri", "role": "Worker", "active": 0}), "Peter Phiri · Worker (inactive)")
		for title in titles.values():
			self.assertLessEqual(len(title), 140)

	def test_payload_from_columns_round_trips_all_entity_payloads(self):
		for entity, payload in entity_payloads().items():
			with self.subTest(entity=entity):
				columns = {}
				for field in ENTITIES[entity].fields:
					value = payload.get(field.key)
					if field.kind == "json_array":
						value = json.dumps(value)
					columns[field.column] = value
				rebuilt = payload_from_columns(entity, columns)
				self.assertEqual(list(rebuilt.keys()), list(ENTITIES[entity].keys))
				for key in ENTITIES[entity].keys:
					if key in ("created_at", "updated_at"):
						continue
					self.assertEqual(rebuilt[key], payload[key], key)

	def test_entity_order_matches_contract_listing(self):
		self.assertEqual(
			ENTITY_ORDER,
			("farm", "member", "item", "stock_move", "livestock", "livestock_event", "ration", "mix_batch", "feeding", "operation", "treatment", "sample"),
		)


if __name__ == "__main__":
	unittest.main(verbosity=2)
