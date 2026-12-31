package app.farma.android.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local store for the v0.2 app: one profile row (farm key + names + server) and one row per
 * report date with the whole report JSON plus sync bookkeeping.
 *
 * This is a fresh database (`farma_v2.db`, schema 1). v0.1 data in `farma.db` is deliberately
 * not migrated: v0.2 starts clean and joins an existing farm with its farm key.
 */
class FarmaDb(context: Context) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE profile (
                id INTEGER PRIMARY KEY CHECK (id = 1),
                farm_key TEXT NOT NULL,
                farm_name TEXT NOT NULL,
                reporter_name TEXT NOT NULL,
                server_url TEXT NOT NULL,
                joined_at INTEGER NOT NULL,
                last_sync_ms INTEGER,
                last_attempt_kind TEXT NOT NULL DEFAULT '',
                last_attempt_message TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE reports (
                report_date TEXT PRIMARY KEY,
                payload TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                server_updated_at INTEGER,
                dirty INTEGER NOT NULL DEFAULT 1,
                error TEXT NOT NULL DEFAULT '[]',
                synced_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_reports_dirty ON reports(dirty)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Schema 1 is the first v0.2 schema; there is nothing to migrate yet.
        // If a future version changes the schema, add a real migration here (never drop data).
    }

    companion object {
        const val DB_NAME = "farma_v2.db"
        const val DB_VERSION = 1
    }
}
