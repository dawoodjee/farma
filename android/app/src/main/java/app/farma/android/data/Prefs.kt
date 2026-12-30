package app.farma.android.data

import android.content.Context

/** Small app-wide preferences; farm data lives in SQLite, never here. */
object Prefs {
    private const val FILE = "farma_prefs"
    private const val KEY_ACTIVE_ACCOUNT = "active_account_id"
    private const val KEY_UPDATE_MANIFEST = "update_manifest_url"
    private const val KEY_LAST_UPDATE_CHECK = "last_update_check_ms"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun activeAccountId(context: Context): String? = prefs(context).getString(KEY_ACTIVE_ACCOUNT, null)

    fun setActiveAccountId(context: Context, id: String?) {
        prefs(context).edit().apply { if (id == null) remove(KEY_ACTIVE_ACCOUNT) else putString(KEY_ACTIVE_ACCOUNT, id) }.apply()
    }

    fun updateManifestUrl(context: Context): String = prefs(context).getString(KEY_UPDATE_MANIFEST, "") ?: ""

    fun setUpdateManifestUrl(context: Context, url: String) {
        prefs(context).edit().putString(KEY_UPDATE_MANIFEST, url.trim()).apply()
    }

    fun lastUpdateCheck(context: Context): Long = prefs(context).getLong(KEY_LAST_UPDATE_CHECK, 0L)

    fun setLastUpdateCheck(context: Context, ms: Long) {
        prefs(context).edit().putLong(KEY_LAST_UPDATE_CHECK, ms).apply()
    }
}
