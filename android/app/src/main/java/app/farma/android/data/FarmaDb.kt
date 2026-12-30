package app.farma.android.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local source of truth. Every table except accounts/members carries `dirty` so the
 * sync engine can push exactly what changed on this phone and nothing else.
 */
class FarmaDb(context: Context) : SQLiteOpenHelper(context, "farma.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(false)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE accounts (
                id TEXT PRIMARY KEY, farm_id TEXT NOT NULL, display_name TEXT NOT NULL,
                role TEXT NOT NULL, server_url TEXT NOT NULL DEFAULT '',
                api_key TEXT NOT NULL DEFAULT '', api_secret TEXT NOT NULL DEFAULT '',
                last_sync_at INTEGER NOT NULL DEFAULT 0, last_sync_message TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL, farm_name TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE farms (
                id TEXT PRIMARY KEY, name TEXT NOT NULL, code TEXT NOT NULL,
                production_type TEXT NOT NULL DEFAULT 'Piggery', currency TEXT NOT NULL DEFAULT 'ZMW',
                weight_unit TEXT NOT NULL DEFAULT 'kg', feed_unit TEXT NOT NULL DEFAULT 'Bag',
                feed_bag_kg REAL NOT NULL DEFAULT 50, default_withdrawal_days INTEGER NOT NULL DEFAULT 0,
                owner_name TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE items (
                id TEXT PRIMARY KEY, farm_id TEXT NOT NULL, name TEXT NOT NULL, category TEXT NOT NULL,
                unit TEXT NOT NULL, reorder_level REAL NOT NULL DEFAULT 0, batch_no TEXT NOT NULL DEFAULT '',
                expiry_date TEXT NOT NULL DEFAULT '', withdrawal_days INTEGER NOT NULL DEFAULT 0,
                supplier TEXT NOT NULL DEFAULT '', notes TEXT NOT NULL DEFAULT '',
                photo_path TEXT NOT NULL DEFAULT '', archived INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE stock_moves (
                id TEXT PRIMARY KEY, farm_id TEXT NOT NULL, item_id TEXT NOT NULL, item_name TEXT NOT NULL,
                delta REAL NOT NULL, unit TEXT NOT NULL, date TEXT NOT NULL, reason TEXT NOT NULL,
                ref_type TEXT NOT NULL DEFAULT '', ref_id TEXT NOT NULL DEFAULT '', note TEXT NOT NULL DEFAULT '',
                created_by TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE livestock (
                id TEXT PRIMARY KEY, farm_id TEXT NOT NULL, species TEXT NOT NULL, name TEXT NOT NULL,
                category TEXT NOT NULL DEFAULT '', tag TEXT NOT NULL DEFAULT '',
                is_individual INTEGER NOT NULL DEFAULT 0, count INTEGER NOT NULL DEFAULT 0,
                photo_path TEXT NOT NULL DEFAULT '', notes TEXT NOT NULL DEFAULT '',
                archived INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE livestock_events (
                id TEXT PRIMARY KEY, farm_id TEXT NOT NULL, livestock_id TEXT NOT NULL,
                species TEXT NOT NULL, type TEXT NOT NULL, count INTEGER NOT NULL, date TEXT NOT NULL,
                note TEXT NOT NULL DEFAULT '', photo_path TEXT NOT NULL DEFAULT '',
                created_by TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE rations (
                id TEXT PRIMARY KEY, farm_id TEXT NOT NULL, name TEXT NOT NULL,
                output_item_id TEXT NOT NULL, output_item_name TEXT NOT NULL,
                components_json TEXT NOT NULL DEFAULT '[]', notes TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE mix_batches (
                id TEXT PRIMARY KEY, farm_id TEXT NOT NULL, ration_id TEXT NOT NULL, ration_name TEXT NOT NULL,
                output_item_id TEXT NOT NULL, output_item_name TEXT NOT NULL, output_qty REAL NOT NULL,
                output_unit TEXT NOT NULL, components_json TEXT NOT NULL DEFAULT '[]', date TEXT NOT NULL,
                note TEXT NOT NULL DEFAULT '', photo_path TEXT NOT NULL DEFAULT '', made_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE feedings (
                id TEXT PRIMARY KEY, farm_id TEXT NOT NULL, livestock_id TEXT NOT NULL,
                livestock_name TEXT NOT NULL, date TEXT NOT NULL, feed_item_id TEXT NOT NULL,
                feed_item_name TEXT NOT NULL, qty REAL NOT NULL, unit TEXT NOT NULL,
                meal TEXT NOT NULL DEFAULT 'Morning', note TEXT NOT NULL DEFAULT '',
                photo_path TEXT NOT NULL DEFAULT '', created_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE operations (
                id TEXT PRIMARY KEY, farm_id TEXT NOT NULL, template_key TEXT NOT NULL DEFAULT 'custom',
                activity TEXT NOT NULL, icon TEXT NOT NULL DEFAULT '📋', scope_type TEXT NOT NULL DEFAULT 'farm',
                scope_id TEXT NOT NULL DEFAULT '', scope_label TEXT NOT NULL DEFAULT 'Whole farm',
                date TEXT NOT NULL, next_date TEXT NOT NULL DEFAULT '', repeat_days INTEGER,
                status TEXT NOT NULL DEFAULT 'Pending', notes TEXT NOT NULL DEFAULT '',
                photo_path TEXT NOT NULL DEFAULT '', completed_at TEXT NOT NULL DEFAULT '',
                created_by TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE treatments (
                id TEXT PRIMARY KEY, farm_id TEXT NOT NULL, livestock_id TEXT NOT NULL DEFAULT '',
                scope_label TEXT NOT NULL DEFAULT 'Whole farm', diagnosis TEXT NOT NULL,
                medicine_item_id TEXT NOT NULL DEFAULT '', medicine_name TEXT NOT NULL DEFAULT '',
                qty_used REAL NOT NULL, unit TEXT NOT NULL DEFAULT '', dose_note TEXT NOT NULL DEFAULT '',
                date TEXT NOT NULL, follow_up_date TEXT NOT NULL DEFAULT '',
                follow_up_done INTEGER NOT NULL DEFAULT 0, follow_up_of TEXT NOT NULL DEFAULT '',
                withdrawal_days INTEGER NOT NULL DEFAULT 0, withdrawal_end_date TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT '', photo_path TEXT NOT NULL DEFAULT '',
                treated_by TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE samples (
                id TEXT PRIMARY KEY, farm_id TEXT NOT NULL, livestock_id TEXT NOT NULL DEFAULT '',
                scope_label TEXT NOT NULL DEFAULT 'Whole farm', type TEXT NOT NULL DEFAULT 'Weigh-in',
                avg_weight REAL, sample_count INTEGER NOT NULL DEFAULT 0,
                description TEXT NOT NULL DEFAULT '', date TEXT NOT NULL, note TEXT NOT NULL DEFAULT '',
                photo_path TEXT NOT NULL DEFAULT '', created_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE members (
                id TEXT PRIMARY KEY, farm_id TEXT NOT NULL, user TEXT NOT NULL,
                display_name TEXT NOT NULL DEFAULT '', role TEXT NOT NULL, active INTEGER NOT NULL DEFAULT 1,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        listOf(
            "accounts", "farms", "items", "stock_moves", "livestock", "livestock_events",
            "rations", "mix_batches", "feedings", "operations", "treatments", "samples", "members"
        ).forEach { table ->
            if (table != "accounts" && table != "farms") {
                db.execSQL("CREATE INDEX idx_${table}_farm ON $table(farm_id)")
            }
        }
        db.execSQL("CREATE INDEX idx_stock_moves_item ON stock_moves(farm_id, item_id, date)")
        db.execSQL("CREATE INDEX idx_feedings_date ON feedings(farm_id, date)")
        db.execSQL("CREATE UNIQUE INDEX idx_farms_code ON farms(code)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 is the first public schema. Future releases add explicit migrations here.
    }
}
