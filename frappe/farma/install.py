# Copyright (c) 2026, Farma and contributors
# For license information, please see license.txt
# SPDX-License-Identifier: GPL-3.0-only
"""Install / migrate hooks for the Farma app.

The four farm roles (Owner, Manager, Worker, Viewer) are created as Frappe Role
records.  They are deliberately **Desk-less** (``desk_access = 0``): farm data
is scoped per farm by the API membership checks, which Desk's global roles
cannot express.  System Manager / Administrator keep Desk access for back-office
administration; app users authenticate against the API with API key + secret.
"""

from __future__ import annotations

import frappe

#: role name -> description
FARMA_ROLES = {
	"Owner": "Farma farm owner: full control including member management and farm settings.",
	"Manager": "Farma farm manager: can change farm settings and manage day-to-day records.",
	"Worker": "Farma farm worker: can sync records but cannot change farm settings.",
	"Viewer": "Farma farm viewer: read-only access to the farm snapshot.",
}


def ensure_roles() -> list[str]:
	"""Create the Farma roles if they do not exist yet (idempotent)."""
	created: list[str] = []
	for role in FARMA_ROLES:
		if frappe.db.exists("Role", role):
			continue
		try:
			doc = frappe.get_doc(
				{
					"doctype": "Role",
					"role_name": role,
					"desk_access": 0,
					"is_custom": 0,
					"disabled": 0,
				}
			)
			doc.flags.ignore_permissions = True
			doc.insert(ignore_permissions=True)
			created.append(role)
		except Exception:
			# A concurrent migrate or an existing role with an unexpected state must not
			# break app installation; report it in the Error Log instead.
			frappe.log_error(
				title=f"Farma: could not create role {role}",
				message=frappe.get_traceback(),
			)
	if created:
		frappe.db.commit()
	return created


def after_install() -> None:
	"""Called by ``bench install-app farma``."""
	ensure_roles()


def after_migrate() -> None:
	"""Called after every ``bench migrate``; keeps roles present on existing sites."""
	ensure_roles()
