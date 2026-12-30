# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""Optional, best-effort ERPNext v16 bridge (disabled by default).

When ``Farma Settings.erpnext_bridge_enabled`` is on **and** ERPNext v16 is
installed on the site, accepted sync records are mirrored after the sync
transaction has been committed:

* ``item``       -> ERPNext ``Item`` (deterministic item code ``FARMA-<code>-<record_id>``,
  ``is_stock_item = 1``, ``allow_negative_stock = 1``) and, when the Farma item has a
  ``batch_no``, an ERPNext ``Batch`` (``batch_id`` = ``<code>-<batch_no>``);
* ``stock_move`` -> a submitted ERPNext ``Stock Entry`` (Material Receipt for positive
  deltas, Material Issue for negative deltas) into/out of a per-farm ``Warehouse``
  (``Farma <code>``); batch-tracked items carry the batch on the Stock Entry row;
* the ``Farma Farm`` row stores the ensured warehouse name; items store the mirrored
  item code and stock moves store the Stock Entry name, so every action is
  idempotent and can be retried safely.

Design rules:

* The bridge never raises into ``sync_push``: sync records are committed first and
  returned regardless of ERPNext's state.
* Each mirror step runs inside a DB savepoint; failures roll back that step and are
  recorded on the Farma record (``erp_error``) and in a ``Farma Bridge Log`` row.
* Missing ERPNext, missing Company, missing stock settings, insufficient stock etc.
  are recorded as bridge errors, not sync errors.
* ``retry_bridge`` (api.py) re-runs items/stock moves that are not yet mirrored or
  previously failed.

See README.md ("Optional ERPNext v16 bridge") for prerequisites and the exact
verification status of this module.
"""

from __future__ import annotations

import hashlib
import re

import frappe

_HTML_TAG_RE = re.compile(r"<[^>]+>")
_MAX_ITEM_CODE_LEN = 140
_MAX_BATCH_ID_LEN = 140
_SAVEPOINT = "farma_bridge_step"


class BridgeError(Exception):
	"""A bridge step failed for a reason worth recording (not a sync failure)."""


class BridgeUnavailable(BridgeError):
	"""The bridge is disabled or ERPNext is not installed on this site."""


def _short_error(exc: BaseException | str, limit: int = 400) -> str:
	text = str(exc or "")
	text = _HTML_TAG_RE.sub(" ", text)
	text = " ".join(text.split())
	if not text:
		text = exc.__class__.__name__ if isinstance(exc, BaseException) else "Unknown error"
	return text[:limit]


def _setting(fieldname: str, default=None):
	"""Read a Farma Settings field without requiring permissions on the Single."""
	try:
		value = frappe.db.get_single_value("Farma Settings", fieldname, cache=False)
	except Exception:
		return default
	return default if value is None else value


def bridge_enabled() -> bool:
	"""True only when the optional bridge is switched on in Farma Settings."""
	try:
		return bool(_setting("erpnext_bridge_enabled", 0))
	except Exception:
		return False


def erpnext_installed() -> bool:
	try:
		return "erpnext" in frappe.get_installed_apps()
	except Exception:
		return False


def bridge_for_push(farm_id: str, farm_code: str = ""):
	"""Return a bridge for a sync_push hook, or None when the bridge is off."""
	if not bridge_enabled():
		return None
	return ErpnextBridge(farm_id, farm_code)


def bridge_for_retry(farm_id: str, farm_code: str = ""):
	"""Return a bridge for ``retry_bridge``; None when disabled or ERPNext is absent."""
	if not bridge_enabled() or not erpnext_installed():
		return None
	return ErpnextBridge(farm_id, farm_code)


def item_code_for(farm_code: str, record_id: str) -> str:
	"""Deterministic, length-safe ERPNext item code for a Farma item."""
	farm_code = (farm_code or "").strip() or "FARM"
	raw = f"FARMA-{farm_code}-{record_id}"
	if len(raw) <= _MAX_ITEM_CODE_LEN:
		return raw
	digest = hashlib.sha1(record_id.encode("utf-8")).hexdigest()[:12]
	return f"FARMA-{farm_code}-{digest}"[:_MAX_ITEM_CODE_LEN]


def batch_id_for(farm_code: str, batch_no: str) -> str:
	"""Deterministic, length-safe ERPNext Batch id for a Farma item batch."""
	farm_code = (farm_code or "").strip() or "FARM"
	raw = f"{farm_code}-{batch_no}"
	if len(raw) <= _MAX_BATCH_ID_LEN:
		return raw
	digest = hashlib.sha1(batch_no.encode("utf-8")).hexdigest()[:12]
	return f"{farm_code}-{digest}"[:_MAX_BATCH_ID_LEN]


class ErpnextBridge:
	"""Mirrors Farma items and stock moves into ERPNext v16 (best effort)."""

	def __init__(self, farm_id: str, farm_code: str = ""):
		self.farm_id = farm_id
		self.farm_code = (farm_code or "").strip()
		self._company: str | None = None
		self._warehouse: str | None = None
		self._item_group: str | None = None

	# -- readiness / configuration ----------------------------------------

	def _ready(self) -> tuple[bool, str]:
		try:
			apps = frappe.get_installed_apps()
		except Exception as exc:
			return False, f"Could not read installed apps: {_short_error(exc)}"
		if "erpnext" not in apps:
			return False, "ERPNext is not installed on this site; the Farma ERPNext bridge is disabled."
		for doctype in ("Item", "Warehouse", "Stock Entry", "Stock Settings", "Company"):
			if not frappe.db.exists("DocType", doctype):
				return False, f"ERPNext DocType '{doctype}' is missing on this site."
		return True, ""

	def _company_name(self) -> str:
		if self._company:
			return self._company
		configured = str(_setting("erpnext_company", "") or "").strip()
		if configured:
			if not frappe.db.exists("Company", configured):
				raise BridgeError(
					f"ERPNext Company '{configured}' configured in Farma Settings does not exist."
				)
			self._company = configured
			return configured
		companies = [row.get("name") for row in frappe.get_all("Company", fields=["name"], limit=3)]
		if not companies:
			raise BridgeError(
				"No ERPNext Company exists on this site. Complete ERPNext setup or set 'ERPNext Company' in Farma Settings."
			)
		if len(companies) > 1:
			raise BridgeError(
				"Multiple ERPNext Companies exist; set 'ERPNext Company' in Farma Settings to choose one."
			)
		self._company = companies[0]
		return self._company

	# -- logging / bookkeeping --------------------------------------------

	def _log(
		self,
		*,
		entity: str,
		record_id: str,
		action: str,
		status: str,
		erp_doctype: str = "",
		erp_name: str = "",
		error: str = "",
	) -> None:
		try:
			doc = frappe.get_doc(
				{
					"doctype": "Farma Bridge Log",
					"farm_code": self.farm_code,
					"entity": entity,
					"record_id": record_id or "",
					"action": action,
					"status": status,
					"erp_doctype": erp_doctype,
					"erp_name": (erp_name or "")[:140],
					"error": (error or "")[:4000],
				}
			)
			doc.flags.ignore_permissions = True
			doc.insert(ignore_permissions=True)
		except Exception:
			# Logging must never break sync; fall back to the Error Log.
			try:
				frappe.log_error(
					title="Farma bridge: could not write Farma Bridge Log",
					message=frappe.get_traceback(),
				)
			except Exception:
				pass

	def _mark_error(self, doctype: str, record_id: str, message: str) -> None:
		try:
			frappe.db.set_value(doctype, record_id, "erp_error", _short_error(message, 500), update_modified=False)
		except Exception:
			pass

	def _clear_error_and_map(self, doctype: str, record_id: str, fieldname: str, value: str) -> None:
		try:
			frappe.db.set_value(
				doctype,
				record_id,
				{fieldname: value, "erp_error": ""},
				update_modified=False,
			)
		except Exception:
			pass

	@staticmethod
	def _step(fn, *args, **kwargs):
		"""Run one bridge step inside a savepoint; roll back the step on any error."""
		frappe.db.savepoint(_SAVEPOINT)
		try:
			return fn(*args, **kwargs)
		except Exception:
			try:
				frappe.db.rollback(save_point=_SAVEPOINT)
			except Exception:
				pass
			raise

	# -- reference data ----------------------------------------------------

	def _ensure_item_group(self) -> str:
		if self._item_group:
			return self._item_group
		configured = str(_setting("erpnext_item_group", "Farma") or "Farma").strip() or "Farma"
		rows = frappe.db.sql(
			"select name from `tabItem Group` where lower(name) = lower(%s) limit 1", (configured,)
		)
		if rows:
			self._item_group = rows[0][0]
			return self._item_group
		frappe.db.savepoint("farma_bridge_group")
		try:
			parent = "All Item Groups" if frappe.db.exists("Item Group", "All Item Groups") else None
			doc = frappe.get_doc(
				{
					"doctype": "Item Group",
					"item_group_name": configured[:140],
					"is_group": 0,
					"parent_item_group": parent,
				}
			)
			doc.flags.ignore_permissions = True
			doc.insert(ignore_permissions=True)
			self._item_group = doc.name
			return self._item_group
		except Exception:
			try:
				frappe.db.rollback(save_point="farma_bridge_group")
			except Exception:
				pass
		# Fall back to a standard leaf group shipped by ERPNext.
		for fallback in ("Products", "Raw Material", "Services", "All Item Groups"):
			if frappe.db.exists("Item Group", fallback):
				self._item_group = fallback
				return fallback
		raise BridgeError("Could not find or create an ERPNext Item Group for Farma items.")

	def _ensure_uom(self, unit: str | None) -> str:
		raw = (unit or "").strip()
		if not raw:
			raw = "Nos"
		rows = frappe.db.sql("select name from `tabUOM` where lower(name) = lower(%s) limit 1", (raw,))
		if rows:
			return rows[0][0]
		frappe.db.savepoint("farma_bridge_uom")
		try:
			doc = frappe.get_doc(
				{"doctype": "UOM", "uom_name": raw[:140], "must_be_whole_number": 0, "enabled": 1}
			)
			doc.flags.ignore_permissions = True
			doc.insert(ignore_permissions=True)
			return doc.name
		except Exception:
			try:
				frappe.db.rollback(save_point="farma_bridge_uom")
			except Exception:
				pass
		for fallback in ("Nos", "Unit", "Kg"):
			if frappe.db.exists("UOM", fallback):
				return fallback
		raise BridgeError(f"Could not find or create an ERPNext UOM for '{raw}'.")

	def _ensure_company_warehouse(self) -> str:
		"""Ensure a per-farm Warehouse exists and return its name."""
		if self._warehouse:
			return self._warehouse
		company = self._company_name()
		farm = frappe.get_doc("Farma Farm", self.farm_id)
		existing = (farm.get("erpnext_warehouse") or "").strip()
		if existing and frappe.db.exists("Warehouse", existing):
			self._warehouse = existing
			return existing
		farm_code = (farm.get("code") or self.farm_code or self.farm_id or "FARM").strip()
		warehouse_name = f"Farma {farm_code}"[:100]
		found = frappe.get_all(
			"Warehouse",
			filters={"warehouse_name": warehouse_name, "company": company},
			fields=["name"],
			limit=1,
		)
		if found:
			name = found[0]["name"]
		else:
			doc = frappe.get_doc(
				{
					"doctype": "Warehouse",
					"warehouse_name": warehouse_name,
					"company": company,
					"is_group": 0,
				}
			)
			doc.flags.ignore_permissions = True
			doc.insert(ignore_permissions=True)
			name = doc.name
		frappe.db.set_value(
			"Farma Farm",
			self.farm_id,
			{"erpnext_warehouse": name, "erp_error": ""},
			update_modified=False,
		)
		self._warehouse = name
		return name

	def _ensure_batch(self, item_doc, item_code: str) -> str:
		batch_no = (item_doc.get("batch_no") or "").strip()
		if not batch_no:
			return ""
		batch_id = batch_id_for(self.farm_code, batch_no)
		if frappe.db.exists("Batch", batch_id):
			return batch_id
		doc = frappe.get_doc({"doctype": "Batch", "batch_id": batch_id, "item": item_code})
		expiry = item_doc.get("expiry_date")
		if expiry:
			doc.expiry_date = expiry
		doc.flags.ignore_permissions = True
		doc.insert(ignore_permissions=True)
		return batch_id

	# -- items -------------------------------------------------------------

	def _sync_item(self, record_id: str) -> dict:
		"""Create/update the ERPNext Item (+ Batch when the Farma item has batch_no)."""
		item = frappe.get_doc("Farma Item", record_id)
		farm = frappe.get_doc("Farma Farm", self.farm_id)
		farm_code = (farm.get("code") or self.farm_code or "FARM").strip()
		item_code = (item.get("erpnext_item") or "").strip() or item_code_for(farm_code, record_id)
		item_name = (item.get("item_name") or item_code)[:140]
		description = item.get("notes") or ""
		archived = 1 if item.get("archived") else 0
		batch_no = (item.get("batch_no") or "").strip()
		expiry = item.get("expiry_date")
		action = "item"
		created = not frappe.db.exists("Item", item_code)
		if created:
			group = self._ensure_item_group()
			uom = self._ensure_uom(item.get("unit"))
			doc = frappe.get_doc(
				{
					"doctype": "Item",
					"item_code": item_code,
					"item_name": item_name,
					"item_group": group,
					"stock_uom": uom,
					"is_stock_item": 1,
					"disabled": archived,
					"description": description,
					# Farma is offline-first and allows negative stock on the phone
					# (e.g. feeding more than stock on hand); mirror that behaviour.
					"allow_negative_stock": 1,
				}
			)
			if batch_no:
				doc.has_batch_no = 1
				doc.create_new_batch = 0
			if batch_no or expiry:
				doc.has_expiry_date = 1
			doc.flags.ignore_permissions = True
			doc.insert(ignore_permissions=True)
		else:
			doc = frappe.get_doc("Item", item_code)
			changed = False
			if doc.item_name != item_name:
				doc.item_name = item_name
				changed = True
			if (doc.description or "") != description:
				doc.description = description
				changed = True
			if bool(doc.disabled) != bool(archived):
				doc.disabled = archived
				changed = True
			if not doc.is_stock_item:
				doc.is_stock_item = 1
				changed = True
			if not doc.allow_negative_stock:
				doc.allow_negative_stock = 1
				changed = True
			if batch_no and not doc.has_batch_no:
				doc.has_batch_no = 1
				changed = True
			if (batch_no or expiry) and not doc.has_expiry_date:
				doc.has_expiry_date = 1
				changed = True
			if changed:
				doc.flags.ignore_permissions = True
				doc.save(ignore_permissions=True)
				action = "item_update"
			else:
				action = "item_unchanged"

		batch_name = self._ensure_batch(item, item_code) if batch_no else ""
		self._clear_error_and_map("Farma Item", record_id, "erpnext_item", item_code)
		return {"item": item_code, "batch": batch_name, "action": action, "created": created}

	def _sync_item_safe(self, record_id: str) -> bool:
		try:
			result = self._step(self._sync_item, record_id)
		except Exception as exc:
			message = _short_error(exc)
			self._mark_error("Farma Item", record_id, message)
			self._log(entity="item", record_id=record_id, action="item", status="Error", erp_doctype="Item", error=message)
			return False
		farm_code = self.farm_code
		item_code = item_code_for(farm_code, record_id)
		try:
			item_code = frappe.db.get_value("Farma Item", record_id, "erpnext_item") or item_code
		except Exception:
			pass
		self._log(
			entity="item",
			record_id=record_id,
			action=result.get("action") or "item",
			status="Success",
			erp_doctype="Item",
			erp_name=result.get("item") or item_code,
		)
		if result.get("batch"):
			self._log(
				entity="item",
				record_id=record_id,
				action="batch",
				status="Success",
				erp_doctype="Batch",
				erp_name=result["batch"],
			)
		return True

	# -- stock moves -------------------------------------------------------

	def _marker(self, record_id: str) -> str:
		return f"Farma stock move {record_id}"

	def _sync_stock_move(self, record_id: str) -> dict:
		"""Post one Farma stock move as a submitted ERPNext Stock Entry (idempotent)."""
		move = frappe.get_doc("Farma Stock Move", record_id)
		mapped = (move.get("erpnext_stock_entry") or "").strip()
		if mapped and frappe.db.exists("Stock Entry", mapped):
			return {"stock_entry": mapped, "action": "stock_entry_exists", "skipped": True}

		marker = self._marker(record_id)
		existing = frappe.db.exists("Stock Entry", {"remarks": marker, "docstatus": 1})
		if existing:
			self._clear_error_and_map("Farma Stock Move", record_id, "erpnext_stock_entry", existing)
			return {"stock_entry": existing, "action": "stock_entry_found", "skipped": True}

		delta = float(move.get("delta") or 0)
		if delta == 0:
			return {"stock_entry": "", "action": "stock_entry_skipped_zero", "skipped": True}

		item_record_id = move.get("item_id") or ""
		if not item_record_id or not frappe.db.exists("Farma Item", item_record_id):
			raise BridgeError(
				f"Farma Item '{item_record_id}' referenced by stock move is not on the server; push the item before the stock move."
			)
		item = frappe.get_doc("Farma Item", item_record_id)
		if not (item.get("erpnext_item") or "").strip():
			# Item was accepted while the bridge was off or its mirror failed earlier.
			self._sync_item(item_record_id)
			item = frappe.get_doc("Farma Item", item_record_id)
		item_code = item.get("erpnext_item")
		warehouse = self._ensure_company_warehouse()
		company = self._company_name()
		batch_name = ""
		if (item.get("batch_no") or "").strip():
			batch_name = self._ensure_batch(item, item_code)

		entry = frappe.new_doc("Stock Entry")
		entry.stock_entry_type = "Material Receipt" if delta > 0 else "Material Issue"
		entry.company = company
		entry.set_posting_time = 1
		entry.posting_date = move.get("date") or frappe.utils.today()
		entry.remarks = marker
		row = {"item_code": item_code, "qty": abs(delta)}
		if delta > 0:
			row["t_warehouse"] = warehouse
		else:
			row["s_warehouse"] = warehouse
		if batch_name:
			row["batch_no"] = batch_name
			row["use_serial_batch_fields"] = 1
		entry.append("items", row)
		entry.flags.ignore_permissions = True
		entry.insert(ignore_permissions=True)
		entry.submit()
		self._clear_error_and_map("Farma Stock Move", record_id, "erpnext_stock_entry", entry.name)
		return {"stock_entry": entry.name, "action": "stock_entry", "skipped": False}

	def _sync_stock_move_safe(self, record_id: str) -> bool:
		try:
			result = self._step(self._sync_stock_move, record_id)
		except Exception as exc:
			message = _short_error(exc)
			self._mark_error("Farma Stock Move", record_id, message)
			self._log(
				entity="stock_move",
				record_id=record_id,
				action="stock_entry",
				status="Error",
				erp_doctype="Stock Entry",
				error=message,
			)
			return False
		self._log(
			entity="stock_move",
			record_id=record_id,
			action=result.get("action") or "stock_entry",
			status="Success",
			erp_doctype="Stock Entry",
			erp_name=result.get("stock_entry") or "",
		)
		return True

	# -- entry points ------------------------------------------------------

	def process_accepted(self, accepted: list[tuple[str, str]]) -> None:
		"""Mirror the accepted items/stock moves of one push. Never raises."""
		dirty = False
		try:
			ok, reason = self._ready()
			if not ok:
				self._log(entity="bridge", record_id="", action="check", status="Error", error=reason)
				dirty = True
				return
			for entity, record_id in accepted:
				if entity == "item":
					dirty = True
					self._sync_item_safe(record_id)
				elif entity == "stock_move":
					dirty = True
					self._sync_stock_move_safe(record_id)
		except Exception:
			try:
				frappe.log_error(title="Farma ERPNext bridge failed", message=frappe.get_traceback())
			except Exception:
				pass
		finally:
			if dirty:
				try:
					frappe.db.commit()
				except Exception:
					pass

	def retry_farm(self) -> dict:
		"""Owner/Manager-triggered retry for items + stock moves of this farm."""
		ok, reason = self._ready()
		if not ok:
			raise BridgeUnavailable(reason)
		summary: dict = {
			"farm_code": self.farm_code,
			"items": {"processed": 0, "errors": 0, "skipped": 0},
			"stock_moves": {"processed": 0, "errors": 0, "skipped": 0},
		}
		items = frappe.get_all(
			"Farma Item",
			filters={"farm_id": self.farm_id},
			fields=["name", "erpnext_item"],
			order_by="creation asc",
		)
		for row in items:
			mapped = (row.get("erpnext_item") or "").strip()
			if mapped and frappe.db.exists("Item", mapped):
				summary["items"]["skipped"] += 1
				continue
			if self._sync_item_safe(row["name"]):
				summary["items"]["processed"] += 1
			else:
				summary["items"]["errors"] += 1
		moves = frappe.get_all(
			"Farma Stock Move",
			filters={"farm_id": self.farm_id},
			fields=["name", "erpnext_stock_entry"],
			order_by="creation asc",
		)
		for row in moves:
			mapped = (row.get("erpnext_stock_entry") or "").strip()
			if mapped and frappe.db.exists("Stock Entry", mapped):
				summary["stock_moves"]["skipped"] += 1
				continue
			if self._sync_stock_move_safe(row["name"]):
				summary["stock_moves"]["processed"] += 1
			else:
				summary["stock_moves"]["errors"] += 1
		try:
			frappe.db.commit()
		except Exception:
			pass
		return summary
