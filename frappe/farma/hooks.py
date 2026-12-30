app_name = "farma"
app_title = "Farma"
app_publisher = "Farma"
app_description = "Offline-first piggery and farm management: sync backend for the Farma Android app"
app_email = "maintainers@farma.example"
app_license = "GNU General Public License (v3)"

# Apps
# ------------------
# Farma works standalone. ERPNext v16 is an optional integration enabled in
# Farma Settings; it is never a hard dependency.
required_apps = []

# Each item in the list will be shown as an app in the apps page
# add_to_apps_screen = [
# 	{
# 		"name": "farma",
# 		"logo": "/assets/farma/logo.svg",
# 		"title": "Farma",
# 		"route": "/app/farma",
# 	}
# ]

# Includes in <head>
# ------------------
# app_include_css = "/assets/farma/css/farma.css"
# app_include_js = "/assets/farma/js/farma.js"

# Installation
# ------------
after_install = "farma.install.after_install"
after_migrate = "farma.install.after_migrate"

# Uninstallation
# --------------
# before_uninstall = "farma.install.before_uninstall"

# Scheduled Tasks
# ---------------
# The ERPNext bridge runs synchronously (best effort) at the end of sync_push
# and can be retried per farm with farma.api.retry_bridge; no scheduler job is
# required for the MVP.
# scheduler_events = {}

# Testing
# -------
# Tests are split into pure-Python unit tests (no site required) and Frappe
# integration tests. See README.md "Testing".
# before_tests = "farma.install.before_tests"

# DocType JS / controllers
# ------------------------
# Controllers live in each doctype folder; shared base in farma/farma/controllers.py.
# No client-side JS is required.
