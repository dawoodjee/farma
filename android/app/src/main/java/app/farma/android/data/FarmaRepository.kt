package app.farma.android.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import app.farma.android.domain.Dates
import app.farma.android.domain.Numbers
import app.farma.android.domain.OperationTemplates
import app.farma.android.sync.SyncCodec
import app.farma.android.sync.SyncRecord
import org.json.JSONObject
import java.security.SecureRandom

/**
 * All local reads and writes. The app never needs a network for anything in this file.
 * Stock is an append-only ledger; livestock counts and stock balances are always derived.
 */
class FarmaRepository(context: Context) {
    private val helper = FarmaDb(context.applicationContext)
    private val w: SQLiteDatabase = helper.writableDatabase

    fun close() = helper.close()

    // ---------------------------------------------------------------- cursor helpers

    private fun Cursor.s(name: String): String = getString(getColumnIndexOrThrow(name)) ?: ""
    private fun Cursor.l(name: String): Long = getLong(getColumnIndexOrThrow(name))
    private fun Cursor.i(name: String): Int = getInt(getColumnIndexOrThrow(name))
    private fun Cursor.d(name: String): Double = getDouble(getColumnIndexOrThrow(name))
    private fun Cursor.b(name: String): Boolean = getInt(getColumnIndexOrThrow(name)) != 0
    private fun Cursor.nullableD(name: String): Double? {
        val idx = getColumnIndexOrThrow(name)
        return if (isNull(idx)) null else getDouble(idx)
    }

    private fun Cursor.toAccount() = Account(
        id = s("id"), farmId = s("farm_id"), displayName = s("display_name"), role = s("role"),
        serverUrl = s("server_url"), apiKey = s("api_key"), apiSecret = s("api_secret"),
        lastSyncAt = l("last_sync_at"), lastSyncMessage = s("last_sync_message"), createdAt = l("created_at"),
        farmName = s("farm_name")
    )

    private fun Cursor.toFarm() = Farm(
        id = s("id"), name = s("name"), code = s("code"), productionType = s("production_type"),
        currency = s("currency"), weightUnit = s("weight_unit"), feedUnit = s("feed_unit"),
        feedBagKg = d("feed_bag_kg"), defaultWithdrawalDays = i("default_withdrawal_days"),
        ownerName = s("owner_name"), createdAt = l("created_at"), updatedAt = l("updated_at"), dirty = b("dirty")
    )

    private fun Cursor.toItem() = Item(
        id = s("id"), farmId = s("farm_id"), name = s("name"), category = s("category"), unit = s("unit"),
        reorderLevel = d("reorder_level"), batchNo = s("batch_no"), expiryDate = s("expiry_date"),
        withdrawalDays = i("withdrawal_days"), supplier = s("supplier"), notes = s("notes"),
        photoPath = s("photo_path"), archived = b("archived"), createdAt = l("created_at"),
        updatedAt = l("updated_at"), dirty = b("dirty")
    )

    private fun Cursor.toMove() = StockMove(
        id = s("id"), farmId = s("farm_id"), itemId = s("item_id"), itemName = s("item_name"),
        delta = d("delta"), unit = s("unit"), date = s("date"), reason = s("reason"),
        refType = s("ref_type"), refId = s("ref_id"), note = s("note"), createdBy = s("created_by"),
        createdAt = l("created_at"), updatedAt = l("updated_at"), dirty = b("dirty")
    )

    private fun Cursor.toLivestock() = Livestock(
        id = s("id"), farmId = s("farm_id"), species = s("species"), name = s("name"),
        category = s("category"), tag = s("tag"), isIndividual = b("is_individual"), count = i("count"),
        photoPath = s("photo_path"), notes = s("notes"), archived = b("archived"),
        createdAt = l("created_at"), updatedAt = l("updated_at"), dirty = b("dirty")
    )

    private fun Cursor.toEvent() = LivestockEvent(
        id = s("id"), farmId = s("farm_id"), livestockId = s("livestock_id"), species = s("species"),
        type = s("type"), count = i("count"), date = s("date"), note = s("note"), photoPath = s("photo_path"),
        createdBy = s("created_by"), createdAt = l("created_at"), updatedAt = l("updated_at"), dirty = b("dirty")
    )

    private fun Cursor.toRation() = Ration(
        id = s("id"), farmId = s("farm_id"), name = s("name"), outputItemId = s("output_item_id"),
        outputItemName = s("output_item_name"), components = SyncCodec.parseRationParts(s("components_json")),
        notes = s("notes"), createdAt = l("created_at"), updatedAt = l("updated_at"), dirty = b("dirty")
    )

    private fun Cursor.toMixBatch() = MixBatch(
        id = s("id"), farmId = s("farm_id"), rationId = s("ration_id"), rationName = s("ration_name"),
        outputItemId = s("output_item_id"), outputItemName = s("output_item_name"),
        outputQty = d("output_qty"), outputUnit = s("output_unit"),
        components = SyncCodec.parseMixParts(s("components_json")), date = s("date"), note = s("note"),
        photoPath = s("photo_path"), madeBy = s("made_by"), createdAt = l("created_at"),
        updatedAt = l("updated_at"), dirty = b("dirty")
    )

    private fun Cursor.toFeeding() = Feeding(
        id = s("id"), farmId = s("farm_id"), livestockId = s("livestock_id"),
        livestockName = s("livestock_name"), date = s("date"), feedItemId = s("feed_item_id"),
        feedItemName = s("feed_item_name"), qty = d("qty"), unit = s("unit"), meal = s("meal"),
        note = s("note"), photoPath = s("photo_path"), createdBy = s("created_by"),
        createdAt = l("created_at"), updatedAt = l("updated_at"), dirty = b("dirty")
    )

    private fun Cursor.toOperation() = Operation(
        id = s("id"), farmId = s("farm_id"), templateKey = s("template_key"), activity = s("activity"),
        icon = s("icon"), scopeType = s("scope_type"), scopeId = s("scope_id"), scopeLabel = s("scope_label"),
        date = s("date"), nextDate = s("next_date"),
        repeatDays = if (isNull(getColumnIndexOrThrow("repeat_days"))) null else i("repeat_days"),
        status = s("status"), notes = s("notes"), photoPath = s("photo_path"), completedAt = s("completed_at"),
        createdBy = s("created_by"), createdAt = l("created_at"), updatedAt = l("updated_at"), dirty = b("dirty")
    )

    private fun Cursor.toTreatment() = Treatment(
        id = s("id"), farmId = s("farm_id"), livestockId = s("livestock_id"), scopeLabel = s("scope_label"),
        diagnosis = s("diagnosis"), medicineItemId = s("medicine_item_id"), medicineName = s("medicine_name"),
        qtyUsed = d("qty_used"), unit = s("unit"), doseNote = s("dose_note"), date = s("date"),
        followUpDate = s("follow_up_date"), followUpDone = b("follow_up_done"), followUpOf = s("follow_up_of"),
        withdrawalDays = i("withdrawal_days"), withdrawalEndDate = s("withdrawal_end_date"),
        notes = s("notes"), photoPath = s("photo_path"), treatedBy = s("treated_by"),
        createdAt = l("created_at"), updatedAt = l("updated_at"), dirty = b("dirty")
    )

    private fun Cursor.toSample() = Sample(
        id = s("id"), farmId = s("farm_id"), livestockId = s("livestock_id"), scopeLabel = s("scope_label"),
        type = s("type"), avgWeight = nullableD("avg_weight"), sampleCount = i("sample_count"),
        description = s("description"), date = s("date"), note = s("note"), photoPath = s("photo_path"),
        createdBy = s("created_by"), createdAt = l("created_at"), updatedAt = l("updated_at"), dirty = b("dirty")
    )

    private fun Cursor.toMember() = Member(
        id = s("id"), farmId = s("farm_id"), user = s("user"), displayName = s("display_name"),
        role = s("role"), active = b("active"), updatedAt = l("updated_at")
    )

    // ---------------------------------------------------------------- content values

    private fun accountValues(a: Account) = ContentValues().apply {
        put("id", a.id); put("farm_id", a.farmId); put("display_name", a.displayName); put("role", a.role)
        put("server_url", a.serverUrl); put("api_key", a.apiKey); put("api_secret", a.apiSecret)
        put("last_sync_at", a.lastSyncAt); put("last_sync_message", a.lastSyncMessage); put("created_at", a.createdAt)
        put("farm_name", a.farmName)
    }

    private fun farmValues(f: Farm, dirty: Boolean) = ContentValues().apply {
        put("id", f.id); put("name", f.name); put("code", f.code); put("production_type", f.productionType)
        put("currency", f.currency); put("weight_unit", f.weightUnit); put("feed_unit", f.feedUnit)
        put("feed_bag_kg", f.feedBagKg); put("default_withdrawal_days", f.defaultWithdrawalDays)
        put("owner_name", f.ownerName); put("created_at", f.createdAt); put("updated_at", f.updatedAt)
        put("dirty", if (dirty) 1 else 0)
    }

    private fun itemValues(i: Item, dirty: Boolean) = ContentValues().apply {
        put("id", i.id); put("farm_id", i.farmId); put("name", i.name); put("category", i.category)
        put("unit", i.unit); put("reorder_level", i.reorderLevel); put("batch_no", i.batchNo)
        put("expiry_date", i.expiryDate); put("withdrawal_days", i.withdrawalDays); put("supplier", i.supplier)
        put("notes", i.notes); put("photo_path", i.photoPath); put("archived", if (i.archived) 1 else 0)
        put("created_at", i.createdAt); put("updated_at", i.updatedAt); put("dirty", if (dirty) 1 else 0)
    }

    private fun moveValues(m: StockMove, dirty: Boolean) = ContentValues().apply {
        put("id", m.id); put("farm_id", m.farmId); put("item_id", m.itemId); put("item_name", m.itemName)
        put("delta", m.delta); put("unit", m.unit); put("date", m.date); put("reason", m.reason)
        put("ref_type", m.refType); put("ref_id", m.refId); put("note", m.note); put("created_by", m.createdBy)
        put("created_at", m.createdAt); put("updated_at", m.updatedAt); put("dirty", if (dirty) 1 else 0)
    }

    private fun livestockValues(l: Livestock, dirty: Boolean) = ContentValues().apply {
        put("id", l.id); put("farm_id", l.farmId); put("species", l.species); put("name", l.name)
        put("category", l.category); put("tag", l.tag); put("is_individual", if (l.isIndividual) 1 else 0)
        put("count", l.count); put("photo_path", l.photoPath); put("notes", l.notes)
        put("archived", if (l.archived) 1 else 0); put("created_at", l.createdAt)
        put("updated_at", l.updatedAt); put("dirty", if (dirty) 1 else 0)
    }

    private fun eventValues(e: LivestockEvent, dirty: Boolean) = ContentValues().apply {
        put("id", e.id); put("farm_id", e.farmId); put("livestock_id", e.livestockId); put("species", e.species)
        put("type", e.type); put("count", e.count); put("date", e.date); put("note", e.note)
        put("photo_path", e.photoPath); put("created_by", e.createdBy); put("created_at", e.createdAt)
        put("updated_at", e.updatedAt); put("dirty", if (dirty) 1 else 0)
    }

    private fun rationValues(r: Ration, dirty: Boolean) = ContentValues().apply {
        put("id", r.id); put("farm_id", r.farmId); put("name", r.name); put("output_item_id", r.outputItemId)
        put("output_item_name", r.outputItemName); put("components_json", SyncCodec.encodeRationParts(r.components))
        put("notes", r.notes); put("created_at", r.createdAt); put("updated_at", r.updatedAt)
        put("dirty", if (dirty) 1 else 0)
    }

    private fun mixValues(m: MixBatch, dirty: Boolean) = ContentValues().apply {
        put("id", m.id); put("farm_id", m.farmId); put("ration_id", m.rationId); put("ration_name", m.rationName)
        put("output_item_id", m.outputItemId); put("output_item_name", m.outputItemName)
        put("output_qty", m.outputQty); put("output_unit", m.outputUnit)
        put("components_json", SyncCodec.encodeMixParts(m.components)); put("date", m.date); put("note", m.note)
        put("photo_path", m.photoPath); put("made_by", m.madeBy); put("created_at", m.createdAt)
        put("updated_at", m.updatedAt); put("dirty", if (dirty) 1 else 0)
    }

    private fun feedingValues(f: Feeding, dirty: Boolean) = ContentValues().apply {
        put("id", f.id); put("farm_id", f.farmId); put("livestock_id", f.livestockId)
        put("livestock_name", f.livestockName); put("date", f.date); put("feed_item_id", f.feedItemId)
        put("feed_item_name", f.feedItemName); put("qty", f.qty); put("unit", f.unit); put("meal", f.meal)
        put("note", f.note); put("photo_path", f.photoPath); put("created_by", f.createdBy)
        put("created_at", f.createdAt); put("updated_at", f.updatedAt); put("dirty", if (dirty) 1 else 0)
    }

    private fun operationValues(o: Operation, dirty: Boolean) = ContentValues().apply {
        put("id", o.id); put("farm_id", o.farmId); put("template_key", o.templateKey); put("activity", o.activity)
        put("icon", o.icon); put("scope_type", o.scopeType); put("scope_id", o.scopeId)
        put("scope_label", o.scopeLabel); put("date", o.date); put("next_date", o.nextDate)
        if (o.repeatDays == null) putNull("repeat_days") else put("repeat_days", o.repeatDays)
        put("status", o.status); put("notes", o.notes); put("photo_path", o.photoPath)
        put("completed_at", o.completedAt); put("created_by", o.createdBy); put("created_at", o.createdAt)
        put("updated_at", o.updatedAt); put("dirty", if (dirty) 1 else 0)
    }

    private fun treatmentValues(t: Treatment, dirty: Boolean) = ContentValues().apply {
        put("id", t.id); put("farm_id", t.farmId); put("livestock_id", t.livestockId)
        put("scope_label", t.scopeLabel); put("diagnosis", t.diagnosis); put("medicine_item_id", t.medicineItemId)
        put("medicine_name", t.medicineName); put("qty_used", t.qtyUsed); put("unit", t.unit)
        put("dose_note", t.doseNote); put("date", t.date); put("follow_up_date", t.followUpDate)
        put("follow_up_done", if (t.followUpDone) 1 else 0); put("follow_up_of", t.followUpOf)
        put("withdrawal_days", t.withdrawalDays); put("withdrawal_end_date", t.withdrawalEndDate)
        put("notes", t.notes); put("photo_path", t.photoPath); put("treated_by", t.treatedBy)
        put("created_at", t.createdAt); put("updated_at", t.updatedAt); put("dirty", if (dirty) 1 else 0)
    }

    private fun sampleValues(s: Sample, dirty: Boolean) = ContentValues().apply {
        put("id", s.id); put("farm_id", s.farmId); put("livestock_id", s.livestockId)
        put("scope_label", s.scopeLabel); put("type", s.type)
        if (s.avgWeight == null) putNull("avg_weight") else put("avg_weight", s.avgWeight)
        put("sample_count", s.sampleCount); put("description", s.description); put("date", s.date)
        put("note", s.note); put("photo_path", s.photoPath); put("created_by", s.createdBy)
        put("created_at", s.createdAt); put("updated_at", s.updatedAt); put("dirty", if (dirty) 1 else 0)
    }

    private fun memberValues(m: Member) = ContentValues().apply {
        put("id", m.id); put("farm_id", m.farmId); put("user", m.user); put("display_name", m.displayName)
        put("role", m.role); put("active", if (m.active) 1 else 0); put("updated_at", m.updatedAt)
    }

    // ---------------------------------------------------------------- accounts & farms

    fun listAccounts(): List<Account> =
        w.rawQuery("SELECT * FROM accounts ORDER BY created_at ASC", null).use { c ->
            val out = ArrayList<Account>()
            while (c.moveToNext()) out += c.toAccount()
            out
        }

    fun getAccount(id: String): Account? =
        w.rawQuery("SELECT * FROM accounts WHERE id=? LIMIT 1", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.toAccount() else null
        }

    fun getAccountByFarm(farmId: String): Account? =
        w.rawQuery("SELECT * FROM accounts WHERE farm_id=? ORDER BY created_at ASC LIMIT 1", arrayOf(farmId)).use { c ->
            if (c.moveToFirst()) c.toAccount() else null
        }

    fun insertAccount(account: Account) {
        w.insertOrThrow("accounts", null, accountValues(account))
    }

    fun updateAccountSync(id: String, serverUrl: String, apiKey: String, apiSecret: String) {
        w.update(
            "accounts",
            ContentValues().apply {
                put("server_url", serverUrl); put("api_key", apiKey); put("api_secret", apiSecret)
            },
            "id=?", arrayOf(id)
        )
    }

    fun updateAccountAfterSync(id: String, role: String, lastSyncAt: Long, message: String, farmName: String = "") {
        w.update(
            "accounts",
            ContentValues().apply {
                put("role", role); put("last_sync_at", lastSyncAt); put("last_sync_message", message.take(500))
                if (farmName.isNotBlank()) put("farm_name", farmName)
            },
            "id=?", arrayOf(id)
        )
    }

    fun getFarm(farmId: String): Farm? =
        w.rawQuery("SELECT * FROM farms WHERE id=? LIMIT 1", arrayOf(farmId)).use { c ->
            if (c.moveToFirst()) c.toFarm() else null
        }

    fun updateFarm(farm: Farm): Farm {
        val stamp = maxOf(System.currentTimeMillis(), farm.updatedAt + 1)
        val updated = farm.copy(updatedAt = stamp, dirty = true)
        w.update("farms", farmValues(updated, true), "id=?", arrayOf(farm.id))
        return updated
    }

    fun setFarmDirty(farmId: String, dirty: Boolean) {
        w.update("farms", ContentValues().apply { put("dirty", if (dirty) 1 else 0) }, "id=?", arrayOf(farmId))
    }

    private fun newFarmCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val rnd = SecureRandom()
        repeat(20) {
            val code = (1..8).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
            val exists = w.rawQuery("SELECT 1 FROM farms WHERE code=? LIMIT 1", arrayOf(code)).use { it.moveToFirst() }
            if (!exists) return code
        }
        return "F" + System.currentTimeMillis().toString().takeLast(7)
    }

    /** Start without an account: creates a local owner profile and farm, usable fully offline. */
    fun createFarmAccount(displayName: String, farmName: String, ownerName: String, currency: String = "ZMW"): Account {
        val now = System.currentTimeMillis()
        val farmId = Ids.newId()
        val farm = Farm(
            id = farmId, name = farmName.trim().ifBlank { "My farm" }, code = newFarmCode(),
            currency = currency.trim().ifBlank { "ZMW" }, ownerName = ownerName.trim(), createdAt = now,
            updatedAt = now, dirty = true
        )
        val account = Account(
            id = Ids.newId(), farmId = farmId, displayName = displayName.trim().ifBlank { ownerName.trim().ifBlank { "Farm lead" } },
            role = Roles.OWNER, createdAt = now, farmName = farm.name
        )
        w.beginTransaction()
        try {
            w.insertOrThrow("farms", null, farmValues(farm, true))
            w.insertOrThrow("accounts", null, accountValues(account))
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        return account
    }

    fun listMembers(farmId: String): List<Member> =
        w.rawQuery("SELECT * FROM members WHERE farm_id=? ORDER BY CASE role WHEN 'Owner' THEN 0 WHEN 'Manager' THEN 1 WHEN 'Worker' THEN 2 ELSE 3 END, display_name", arrayOf(farmId)).use { c ->
            val out = ArrayList<Member>()
            while (c.moveToNext()) out += c.toMember()
            out
        }

    fun replaceMembers(farmId: String, members: List<Member>) {
        w.beginTransaction()
        try {
            w.delete("members", "farm_id=?", arrayOf(farmId))
            members.forEach { m -> w.insertWithOnConflict("members", null, memberValues(m), SQLiteDatabase.CONFLICT_REPLACE) }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
    }

    // ---------------------------------------------------------------- items & stock ledger

    fun listItems(farmId: String, includeArchived: Boolean = true): List<Item> {
        val sql = "SELECT * FROM items WHERE farm_id=?" + (if (includeArchived) "" else " AND archived=0") +
            " ORDER BY created_at ASC, name COLLATE NOCASE ASC"
        return w.rawQuery(sql, arrayOf(farmId)).use { c ->
            val out = ArrayList<Item>()
            while (c.moveToNext()) out += c.toItem()
            out
        }
    }

    fun getItem(id: String): Item? =
        w.rawQuery("SELECT * FROM items WHERE id=? LIMIT 1", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.toItem() else null
        }

    /** Creates an item and, if supplied, its opening stock move in one transaction. */
    fun createItem(item: Item, openingQty: Double = 0.0, openingNote: String = "Opening stock", createdBy: String = ""): Item {
        val now = System.currentTimeMillis()
        val created = item.copy(
            createdAt = if (item.createdAt > 0) item.createdAt else now,
            updatedAt = if (item.updatedAt > 0) item.updatedAt else now,
            dirty = true
        )
        w.beginTransaction()
        try {
            w.insertOrThrow("items", null, itemValues(created, true))
            if (openingQty != 0.0) {
                insertMove(
                    StockMove(
                        id = Ids.newId(), farmId = created.farmId, itemId = created.id, itemName = created.name,
                        delta = openingQty, unit = created.unit, date = Dates.today(), reason = StockReasons.OPENING,
                        refType = "item", refId = created.id, note = openingNote, createdBy = createdBy,
                        createdAt = created.createdAt, updatedAt = created.createdAt
                    )
                )
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        return created
    }

    fun updateItem(item: Item): Item {
        val stamp = maxOf(System.currentTimeMillis(), item.updatedAt + 1)
        val updated = item.copy(updatedAt = stamp, dirty = true)
        w.update("items", itemValues(updated, true), "id=?", arrayOf(item.id))
        return updated
    }

    fun setItemArchived(itemId: String, archived: Boolean): Item? {
        val current = getItem(itemId) ?: return null
        return updateItem(current.copy(archived = archived))
    }

    private fun insertMove(move: StockMove, dirty: Boolean = true) {
        w.insertOrThrow("stock_moves", null, moveValues(move, dirty))
    }

    /** Public stock movement entry point used for receiving, adjustments and seeding. */
    fun addStockMove(
        itemId: String, delta: Double, reason: String, note: String = "", date: String = Dates.today(),
        refType: String = "", refId: String = "", createdBy: String = ""
    ): StockMove? {
        if (delta == 0.0) return null
        val item = getItem(itemId) ?: return null
        val now = System.currentTimeMillis()
        val move = StockMove(
            id = Ids.newId(), farmId = item.farmId, itemId = item.id, itemName = item.name, delta = delta,
            unit = item.unit, date = date.ifBlank { Dates.today() }, reason = reason, refType = refType,
            refId = refId, note = note, createdBy = createdBy, createdAt = now, updatedAt = now, dirty = true
        )
        insertMove(move)
        return move
    }

    fun stockMoves(farmId: String, itemId: String? = null, limit: Int? = null): List<StockMove> {
        val where = if (itemId != null) "farm_id=? AND item_id=?" else "farm_id=?"
        val args = if (itemId != null) arrayOf(farmId, itemId) else arrayOf(farmId)
        val limitSql = if (limit != null) " LIMIT $limit" else ""
        return w.rawQuery("SELECT * FROM stock_moves WHERE $where ORDER BY date DESC, created_at DESC$limitSql", args).use { c ->
            val out = ArrayList<StockMove>()
            while (c.moveToNext()) out += c.toMove()
            out
        }
    }

    fun stockBalances(farmId: String, asOf: String? = null): Map<String, Double> {
        val sql = if (asOf == null) {
            "SELECT item_id, SUM(delta) AS total FROM stock_moves WHERE farm_id=? GROUP BY item_id"
        } else {
            "SELECT item_id, SUM(delta) AS total FROM stock_moves WHERE farm_id=? AND date<=? GROUP BY item_id"
        }
        val args = if (asOf == null) arrayOf(farmId) else arrayOf(farmId, asOf)
        return w.rawQuery(sql, args).use { c ->
            val out = HashMap<String, Double>()
            while (c.moveToNext()) out[c.getString(0)] = c.getDouble(1)
            out
        }
    }

    // ---------------------------------------------------------------- livestock

    fun listLivestock(farmId: String, includeArchived: Boolean = true): List<Livestock> {
        val sql = "SELECT * FROM livestock WHERE farm_id=?" + (if (includeArchived) "" else " AND archived=0") + " ORDER BY created_at ASC"
        return w.rawQuery(sql, arrayOf(farmId)).use { c ->
            val out = ArrayList<Livestock>()
            while (c.moveToNext()) out += c.toLivestock()
            out
        }
    }

    fun getLivestock(id: String): Livestock? =
        w.rawQuery("SELECT * FROM livestock WHERE id=? LIMIT 1", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.toLivestock() else null
        }

    fun createLivestock(livestock: Livestock): Livestock {
        val now = System.currentTimeMillis()
        val created = livestock.copy(
            id = if (livestock.id.isBlank()) Ids.newId() else livestock.id,
            createdAt = if (livestock.createdAt > 0) livestock.createdAt else now,
            updatedAt = if (livestock.updatedAt > 0) livestock.updatedAt else now,
            count = if (livestock.isIndividual) 1 else livestock.count.coerceAtLeast(0), dirty = true
        )
        w.insertOrThrow("livestock", null, livestockValues(created, true))
        return created
    }

    fun updateLivestock(livestock: Livestock): Livestock {
        val stamp = maxOf(System.currentTimeMillis(), livestock.updatedAt + 1)
        val updated = livestock.copy(updatedAt = stamp, dirty = true)
        w.update("livestock", livestockValues(updated, true), "id=?", arrayOf(livestock.id))
        return updated
    }

    fun setLivestockArchived(id: String, archived: Boolean): Livestock? {
        val current = getLivestock(id) ?: return null
        return updateLivestock(current.copy(archived = archived))
    }

    fun listEvents(farmId: String): List<LivestockEvent> =
        w.rawQuery("SELECT * FROM livestock_events WHERE farm_id=? ORDER BY date DESC, created_at DESC", arrayOf(farmId)).use { c ->
            val out = ArrayList<LivestockEvent>()
            while (c.moveToNext()) out += c.toEvent()
            out
        }

    fun recordLivestockEvent(
        farmId: String, livestockId: String, type: String, count: Int, date: String,
        note: String = "", photoPath: String = "", createdBy: String = ""
    ): LivestockEvent {
        require(count > 0) { "Count must be more than zero" }
        val animal = getLivestock(livestockId) ?: throw IllegalArgumentException("That group no longer exists")
        val now = System.currentTimeMillis()
        val delta = when (type) {
            EventTypes.BIRTH, EventTypes.PURCHASE -> count
            EventTypes.MORTALITY, EventTypes.SOLD, EventTypes.CULLED -> -count
            EventTypes.ADJUSTMENT -> count
            else -> throw IllegalArgumentException("Unknown event type")
        }
        val newCount = if (animal.isIndividual) 0 else (animal.count + delta).coerceAtLeast(0)
        val event = LivestockEvent(
            id = Ids.newId(), farmId = farmId, livestockId = animal.id, species = animal.species, type = type,
            count = count, date = date, note = note.trim(), photoPath = photoPath, createdBy = createdBy,
            createdAt = now, updatedAt = now, dirty = true
        )
        w.beginTransaction()
        try {
            w.insertOrThrow("livestock_events", null, eventValues(event, true))
            w.update(
                "livestock",
                ContentValues().apply {
                    put("count", newCount); put("updated_at", maxOf(now, animal.updatedAt + 1)); put("dirty", 1)
                },
                "id=?", arrayOf(animal.id)
            )
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        return event
    }

    // ---------------------------------------------------------------- feed: rations, mixes, daily logs

    fun listRations(farmId: String): List<Ration> =
        w.rawQuery("SELECT * FROM rations WHERE farm_id=? ORDER BY created_at ASC", arrayOf(farmId)).use { c ->
            val out = ArrayList<Ration>()
            while (c.moveToNext()) out += c.toRation()
            out
        }

    fun getRation(id: String): Ration? =
        w.rawQuery("SELECT * FROM rations WHERE id=? LIMIT 1", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.toRation() else null
        }

    fun saveRation(ration: Ration): Ration {
        val now = System.currentTimeMillis()
        val existing = if (ration.id.isBlank()) null else getRation(ration.id)
        val stamp = if (existing != null) maxOf(now, existing.updatedAt + 1) else maxOf(now, ration.createdAt)
        val saved = ration.copy(
            id = ration.id.ifBlank { Ids.newId() },
            createdAt = existing?.createdAt ?: if (ration.createdAt > 0) ration.createdAt else now,
            updatedAt = stamp, dirty = true
        )
        if (existing == null) w.insertOrThrow("rations", null, rationValues(saved, true))
        else w.update("rations", rationValues(saved, true), "id=?", arrayOf(saved.id))
        return saved
    }

    fun listMixBatches(farmId: String): List<MixBatch> =
        w.rawQuery("SELECT * FROM mix_batches WHERE farm_id=? ORDER BY date DESC, created_at DESC", arrayOf(farmId)).use { c ->
            val out = ArrayList<MixBatch>()
            while (c.moveToNext()) out += c.toMixBatch()
            out
        }

    /**
     * Records a feed mix: each ingredient is reduced by outputQty * parts / totalParts and
     * the output feed is increased by outputQty, all as append-only stock moves.
     */
    fun recordMix(
        farmId: String, ration: Ration, outputQty: Double, date: String, note: String = "",
        photoPath: String = "", madeBy: String = ""
    ): MixBatch {
        require(outputQty > 0.0) { "Enter how many bags you mixed" }
        require(ration.components.isNotEmpty()) { "Add at least one ingredient to this ration" }
        val totalParts = ration.components.sumOf { it.parts }
        require(totalParts > 0.0) { "Ingredient parts must add up to more than zero" }
        val output = getItem(ration.outputItemId) ?: throw IllegalArgumentException("Choose the feed this ration makes")
        val now = System.currentTimeMillis()
        val batchId = Ids.newId()
        val mixParts = ration.components.map { part ->
            val item = getItem(part.itemId) ?: throw IllegalArgumentException("${part.itemName} is no longer in stock")
            MixPart(item.id, item.name, part.parts, Numbers.round2(outputQty * part.parts / totalParts))
        }
        val batch = MixBatch(
            id = batchId, farmId = farmId, rationId = ration.id, rationName = ration.name,
            outputItemId = output.id, outputItemName = output.name, outputQty = Numbers.round2(outputQty),
            outputUnit = output.unit, components = mixParts, date = date, note = note.trim(),
            photoPath = photoPath, madeBy = madeBy, createdAt = now, updatedAt = now, dirty = true
        )
        w.beginTransaction()
        try {
            w.insertOrThrow("mix_batches", null, mixValues(batch, true))
            mixParts.forEach { part ->
                val item = getItem(part.itemId) ?: error("Missing ingredient")
                insertMove(
                    StockMove(
                        id = Ids.newId(), farmId = farmId, itemId = part.itemId, itemName = part.itemName,
                        delta = -part.qty, unit = item.unit, date = date, reason = StockReasons.MIX, refType = "mix_batch",
                        refId = batchId, note = note.ifBlank { "Mixed ${ration.name}" }, createdBy = madeBy,
                        createdAt = now + 1, updatedAt = now + 1
                    )
                )
            }
            insertMove(
                StockMove(
                    id = Ids.newId(), farmId = farmId, itemId = output.id, itemName = output.name,
                    delta = Numbers.round2(outputQty), unit = output.unit, date = date, reason = StockReasons.MIX,
                    refType = "mix_batch", refId = batchId, note = "Made ${Numbers.qty(outputQty)} ${output.unit} of ${ration.name}",
                    createdBy = madeBy, createdAt = now + 2, updatedAt = now + 2
                )
            )
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        return batch
    }

    fun listFeedings(farmId: String): List<Feeding> =
        w.rawQuery("SELECT * FROM feedings WHERE farm_id=? ORDER BY date DESC, created_at DESC", arrayOf(farmId)).use { c ->
            val out = ArrayList<Feeding>()
            while (c.moveToNext()) out += c.toFeeding()
            out
        }

    fun recordFeeding(
        farmId: String, livestock: Livestock, feedItem: Item, qty: Double, date: String, meal: String,
        note: String = "", photoPath: String = "", createdBy: String = ""
    ): Feeding {
        require(qty > 0.0) { "Enter how much feed was used" }
        val now = System.currentTimeMillis()
        val id = Ids.newId()
        val feeding = Feeding(
            id = id, farmId = farmId, livestockId = livestock.id, livestockName = livestock.displayName,
            date = date, feedItemId = feedItem.id, feedItemName = feedItem.name, qty = Numbers.round2(qty),
            unit = feedItem.unit, meal = meal, note = note.trim(), photoPath = photoPath, createdBy = createdBy,
            createdAt = now, updatedAt = now, dirty = true
        )
        w.beginTransaction()
        try {
            w.insertOrThrow("feedings", null, feedingValues(feeding, true))
            insertMove(
                StockMove(
                    id = Ids.newId(), farmId = farmId, itemId = feedItem.id, itemName = feedItem.name,
                    delta = -Numbers.round2(qty), unit = feedItem.unit, date = date, reason = StockReasons.FEED,
                    refType = "feeding", refId = id, note = "Fed ${livestock.displayName}", createdBy = createdBy,
                    createdAt = now, updatedAt = now
                )
            )
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        return feeding
    }

    // ---------------------------------------------------------------- operations / calendar

    fun listOperations(farmId: String): List<Operation> =
        w.rawQuery("SELECT * FROM operations WHERE farm_id=? ORDER BY date ASC, created_at ASC", arrayOf(farmId)).use { c ->
            val out = ArrayList<Operation>()
            while (c.moveToNext()) out += c.toOperation()
            out
        }

    fun getOperation(id: String): Operation? =
        w.rawQuery("SELECT * FROM operations WHERE id=? LIMIT 1", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.toOperation() else null
        }

    fun createOperation(operation: Operation): Operation {
        val now = System.currentTimeMillis()
        val created = operation.copy(
            id = if (operation.id.isBlank()) Ids.newId() else operation.id,
            createdAt = if (operation.createdAt > 0) operation.createdAt else now,
            updatedAt = if (operation.updatedAt > 0) operation.updatedAt else now, dirty = true
        )
        w.insertOrThrow("operations", null, operationValues(created, true))
        return created
    }

    fun updateOperation(operation: Operation): Operation {
        val stamp = maxOf(System.currentTimeMillis(), operation.updatedAt + 1)
        val updated = operation.copy(updatedAt = stamp, dirty = true)
        w.update("operations", operationValues(updated, true), "id=?", arrayOf(operation.id))
        return updated
    }

    /**
     * Marks the current occurrence done and, when a next date is supplied, creates the next
     * pending occurrence so recurring routines keep showing up on the calendar.
     */
    fun completeOperation(id: String, note: String = "", photoPath: String = "", nextDate: String = ""): Operation? {
        val op = getOperation(id) ?: return null
        if (op.status != OperationStatus.PENDING) return op
        val now = System.currentTimeMillis()
        val today = Dates.today()
        val combinedNotes = listOf(op.notes.trim(), note.trim()).filter { it.isNotEmpty() }.joinToString("\n")
        val updated = op.copy(
            status = OperationStatus.DONE, completedAt = today, notes = combinedNotes,
            photoPath = photoPath.ifBlank { op.photoPath }, updatedAt = maxOf(now, op.updatedAt + 1), dirty = true
        )
        w.beginTransaction()
        try {
            w.update("operations", operationValues(updated, true), "id=?", arrayOf(updated.id))
            if (nextDate.isNotBlank()) {
                val nextNext = op.repeatDays?.let { Dates.addDays(nextDate, it.toLong()) } ?: ""
                val next = op.copy(
                    id = Ids.newId(), date = nextDate, nextDate = nextNext, status = OperationStatus.PENDING,
                    notes = "", photoPath = "", completedAt = "", createdAt = now + 1, updatedAt = now + 1, dirty = true
                )
                w.insertOrThrow("operations", null, operationValues(next, true))
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        return updated
    }

    fun rescheduleOperation(id: String, newDate: String): Operation? {
        val op = getOperation(id) ?: return null
        if (op.status != OperationStatus.PENDING) return op
        val stamp = maxOf(System.currentTimeMillis(), op.updatedAt + 1)
        val updated = op.copy(date = newDate, updatedAt = stamp, dirty = true)
        w.update("operations", operationValues(updated, true), "id=?", arrayOf(op.id))
        return updated
    }

    fun skipOperation(id: String): Operation? {
        val op = getOperation(id) ?: return null
        if (op.status != OperationStatus.PENDING) return op
        val stamp = maxOf(System.currentTimeMillis(), op.updatedAt + 1)
        val updated = op.copy(status = OperationStatus.SKIPPED, completedAt = Dates.today(), updatedAt = stamp, dirty = true)
        w.update("operations", operationValues(updated, true), "id=?", arrayOf(op.id))
        return updated
    }

    // ---------------------------------------------------------------- health treatments & follow-ups

    fun listTreatments(farmId: String): List<Treatment> =
        w.rawQuery("SELECT * FROM treatments WHERE farm_id=? ORDER BY date DESC, created_at DESC", arrayOf(farmId)).use { c ->
            val out = ArrayList<Treatment>()
            while (c.moveToNext()) out += c.toTreatment()
            out
        }

    fun getTreatment(id: String): Treatment? =
        w.rawQuery("SELECT * FROM treatments WHERE id=? LIMIT 1", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.toTreatment() else null
        }

    /**
     * Saves a treatment, deducts the medicine from stock as an append-only move, and marks
     * the parent follow-up as done when this record is a follow-up.
     */
    fun saveTreatment(tx: Treatment): Treatment {
        val medicine = getItem(tx.medicineItemId) ?: throw IllegalArgumentException("Choose a medicine from stock")
        require(tx.qtyUsed > 0.0) { "Enter how much medicine was used" }
        val now = System.currentTimeMillis()
        val id = tx.id.ifBlank { Ids.newId() }
        val withdrawalEnd = if (tx.withdrawalDays > 0) Dates.addDays(tx.date, tx.withdrawalDays.toLong()) else ""
        val saved = tx.copy(
            id = id, medicineName = medicine.name, unit = medicine.unit, withdrawalEndDate = withdrawalEnd,
            followUpDone = false, createdAt = if (tx.createdAt > 0) tx.createdAt else now, updatedAt = now, dirty = true
        )
        val parent = tx.followUpOf.takeIf { it.isNotBlank() }?.let { getTreatment(it) }
        w.beginTransaction()
        try {
            w.insertOrThrow("treatments", null, treatmentValues(saved, true))
            insertMove(
                StockMove(
                    id = Ids.newId(), farmId = saved.farmId, itemId = medicine.id, itemName = medicine.name,
                    delta = -saved.qtyUsed, unit = medicine.unit, date = saved.date, reason = StockReasons.TREATMENT,
                    refType = "treatment", refId = id, note = saved.diagnosis, createdBy = saved.treatedBy,
                    createdAt = now, updatedAt = now
                )
            )
            if (parent != null) {
                w.update(
                    "treatments",
                    ContentValues().apply {
                        put("follow_up_done", 1); put("updated_at", maxOf(now, parent.updatedAt + 1)); put("dirty", 1)
                    },
                    "id=?", arrayOf(parent.id)
                )
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        return saved
    }

    fun markFollowUpDone(treatmentId: String): Treatment? {
        val tx = getTreatment(treatmentId) ?: return null
        val stamp = maxOf(System.currentTimeMillis(), tx.updatedAt + 1)
        val updated = tx.copy(followUpDone = true, updatedAt = stamp, dirty = true)
        w.update("treatments", treatmentValues(updated, true), "id=?", arrayOf(tx.id))
        return updated
    }

    // ---------------------------------------------------------------- weigh-ins & samples

    fun listSamples(farmId: String): List<Sample> =
        w.rawQuery("SELECT * FROM samples WHERE farm_id=? ORDER BY date DESC, created_at DESC", arrayOf(farmId)).use { c ->
            val out = ArrayList<Sample>()
            while (c.moveToNext()) out += c.toSample()
            out
        }

    fun saveSample(sample: Sample): Sample {
        val now = System.currentTimeMillis()
        val existing = sample.id.takeIf { it.isNotBlank() }?.let { id ->
            w.rawQuery("SELECT * FROM samples WHERE id=? LIMIT 1", arrayOf(id)).use { c -> if (c.moveToFirst()) c.toSample() else null }
        }
        val stamp = if (existing != null) maxOf(now, existing.updatedAt + 1) else maxOf(now, sample.createdAt)
        val saved = sample.copy(
            id = sample.id.ifBlank { Ids.newId() },
            createdAt = existing?.createdAt ?: if (sample.createdAt > 0) sample.createdAt else now,
            updatedAt = stamp, dirty = true
        )
        if (existing == null) w.insertOrThrow("samples", null, sampleValues(saved, true))
        else w.update("samples", sampleValues(saved, true), "id=?", arrayOf(saved.id))
        return saved
    }

    // ---------------------------------------------------------------- sync support

    fun dirtyRecords(farmId: String): List<SyncRecord> {
        val out = ArrayList<SyncRecord>()
        listItems(farmId).filter { it.dirty }.forEach { out += SyncRecord("item", it.id, it.updatedAt, SyncCodec.encodeItem(it)) }
        stockMoves(farmId).filter { it.dirty }.forEach { out += SyncRecord("stock_move", it.id, it.updatedAt, SyncCodec.encodeMove(it)) }
        listLivestock(farmId).filter { it.dirty }.forEach { out += SyncRecord("livestock", it.id, it.updatedAt, SyncCodec.encodeLivestock(it)) }
        listEvents(farmId).filter { it.dirty }.forEach { out += SyncRecord("livestock_event", it.id, it.updatedAt, SyncCodec.encodeEvent(it)) }
        listRations(farmId).filter { it.dirty }.forEach { out += SyncRecord("ration", it.id, it.updatedAt, SyncCodec.encodeRation(it)) }
        listMixBatches(farmId).filter { it.dirty }.forEach { out += SyncRecord("mix_batch", it.id, it.updatedAt, SyncCodec.encodeMixBatch(it)) }
        listFeedings(farmId).filter { it.dirty }.forEach { out += SyncRecord("feeding", it.id, it.updatedAt, SyncCodec.encodeFeeding(it)) }
        listOperations(farmId).filter { it.dirty }.forEach { out += SyncRecord("operation", it.id, it.updatedAt, SyncCodec.encodeOperation(it)) }
        listTreatments(farmId).filter { it.dirty }.forEach { out += SyncRecord("treatment", it.id, it.updatedAt, SyncCodec.encodeTreatment(it)) }
        listSamples(farmId).filter { it.dirty }.forEach { out += SyncRecord("sample", it.id, it.updatedAt, SyncCodec.encodeSample(it)) }
        return out
    }

    fun markSynced(entity: String, id: String, pushedUpdatedAt: Long) {
        val table = tableFor(entity) ?: return
        w.update(table, ContentValues().apply { put("dirty", 0) }, "id=? AND updated_at=?", arrayOf(id, pushedUpdatedAt.toString()))
    }

    private fun tableFor(entity: String): String? = when (entity) {
        "farm" -> "farms"; "item" -> "items"; "stock_move" -> "stock_moves"; "livestock" -> "livestock"
        "livestock_event" -> "livestock_events"; "ration" -> "rations"; "mix_batch" -> "mix_batches"
        "feeding" -> "feedings"; "operation" -> "operations"; "treatment" -> "treatments"; "sample" -> "samples"
        else -> null
    }

    private fun remoteUpsert(entity: String, values: ContentValues, id: String) {
        val table = tableFor(entity) ?: return
        val updated = w.update(table, values, "id=?", arrayOf(id))
        if (updated == 0) w.insertOrThrow(table, null, values)
    }

    /** Applies a remote snapshot with last-write-wins, except stock moves which are insert-only. */
    fun applyRemote(entity: String, payload: JSONObject, updatedAt: Long, farmId: String): Boolean {
        if (entity == "stock_move") {
            val exists = w.rawQuery("SELECT 1 FROM stock_moves WHERE id=? LIMIT 1", arrayOf(SyncCodec.readString(payload, "id"))).use { it.moveToFirst() }
            if (exists) return false
            val move = SyncCodec.decodeMove(payload, farmId).copy(updatedAt = updatedAt, dirty = false)
            w.insertOrThrow("stock_moves", null, moveValues(move, false))
            return true
        }
        val id = SyncCodec.readString(payload, "id")
        if (id.isBlank()) return false
        val table = tableFor(entity) ?: return false
        val localUpdated = w.rawQuery("SELECT updated_at FROM $table WHERE id=? LIMIT 1", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.getLong(0) else null
        }
        if (localUpdated != null && updatedAt < localUpdated) return false

        val values: ContentValues = when (entity) {
            "item" -> itemValues(SyncCodec.decodeItem(payload, farmId).copy(updatedAt = updatedAt, dirty = false), false)
            "livestock" -> livestockValues(SyncCodec.decodeLivestock(payload, farmId).copy(updatedAt = updatedAt, dirty = false), false)
            "livestock_event" -> eventValues(SyncCodec.decodeEvent(payload, farmId).copy(updatedAt = updatedAt, dirty = false), false)
            "ration" -> rationValues(SyncCodec.decodeRation(payload, farmId).copy(updatedAt = updatedAt, dirty = false), false)
            "mix_batch" -> mixValues(SyncCodec.decodeMixBatch(payload, farmId).copy(updatedAt = updatedAt, dirty = false), false)
            "feeding" -> feedingValues(SyncCodec.decodeFeeding(payload, farmId).copy(updatedAt = updatedAt, dirty = false), false)
            "operation" -> operationValues(SyncCodec.decodeOperation(payload, farmId).copy(updatedAt = updatedAt, dirty = false), false)
            "treatment" -> treatmentValues(SyncCodec.decodeTreatment(payload, farmId).copy(updatedAt = updatedAt, dirty = false), false)
            "sample" -> sampleValues(SyncCodec.decodeSample(payload, farmId).copy(updatedAt = updatedAt, dirty = false), false)
            else -> return false
        }
        remoteUpsert(entity, values, id)
        return true
    }

    fun applyRemoteFarm(payload: JSONObject, updatedAt: Long): Boolean {
        val id = SyncCodec.readString(payload, "id")
        if (id.isBlank()) return false
        val local = getFarm(id)
        if (local != null && updatedAt < local.updatedAt) return false
        val farm = SyncCodec.decodeFarm(payload).copy(updatedAt = updatedAt, dirty = false)
        val values = farmValues(farm, false)
        val updated = w.update("farms", values, "id=?", arrayOf(id))
        if (updated == 0) w.insertOrThrow("farms", null, values)
        return true
    }

    // ---------------------------------------------------------------- demo / sample farm

    /**
     * Creates a clearly-labelled sample piggery whose numbers recreate the user's example
     * daily report (649 pigs, culled 02, all five feed balances 0, used today 4/30/1/1/0.5).
     * It is real local data and every record can be edited or explored like any other farm.
     */
    fun createDemoAccount(): Account {
        val account = createFarmAccount("Farm lead", "Sample Farm", "Farm lead", "ZMW")
        val farmId = account.farmId
        val today = Dates.today()
        val now = System.currentTimeMillis()
        val creator = "Farm lead"

        // The five standard feeds, in the order used by the daily report.
        val feedNames = listOf("Maize", "No. 3", "Weaner", "Grower", "W. Pellet")
        val feedReorder = listOf(5.0, 5.0, 2.0, 2.0, 1.0)
        val feedUsed = listOf(4.0, 30.0, 1.0, 1.0, 0.5)
        val feeds = feedNames.mapIndexed { idx, name ->
            val base = now + idx * 10L
            createItem(
                Item(
                    id = Ids.newId(), farmId = farmId, name = name, category = Categories.FEED, unit = "Bag",
                    reorderLevel = feedReorder[idx], createdAt = base, updatedAt = base
                ),
                0.0, "", creator
            )
        }
        feeds.forEachIndexed { idx, item ->
            addStockMove(item.id, feedUsed[idx], StockReasons.OPENING, "Opening stock (sample)", today, createdBy = creator)
        }
        val maize = feeds[0]; val no3 = feeds[1]; val weanerFeed = feeds[2]; val growerFeed = feeds[3]; val pellet = feeds[4]

        // Pigs start at 651 and two are culled today, leaving 649. Other species match the example.
        var base = now + 200
        fun group(species: String, name: String, category: String, count: Int): Livestock {
            base += 5
            return createLivestock(
                Livestock(
                    id = Ids.newId(), farmId = farmId, species = species, name = name, category = category,
                    count = count, createdAt = base, updatedAt = base
                )
            )
        }
        val sows = group("Pig", "Sows", "Sows", 60)
        val boars = group("Pig", "Boars", "Boars", 4)
        val weaners = group("Pig", "Weaners", "Weaners", 150)
        val growers = group("Pig", "Growers", "Growers", 235)
        val finishers = group("Pig", "Finishers", "Finishers", 202)
        val goats = group("Goat", "Goats", "Mixed herd", 9)
        val sheep = group("Sheep", "Sheep", "Mixed herd", 35)
        val chickens = group("V.chicken", "V.chicken", "Mixed herd", 4)
        val ducks = group("Ducks", "Ducks", "Mixed herd", 36)
        val geese = group("Geese", "Geese", "Mixed herd", 9)
        val guinea = group("Guineafowl", "Guineafowl", "Mixed herd", 4)
        @Suppress("UNUSED_VARIABLE") val unusedSpeciesNames = listOf(boars, goats, sheep, chickens, ducks, geese, guinea)

        recordLivestockEvent(farmId, finishers.id, EventTypes.CULLED, 2, today, "Sample cull record", createdBy = creator)

        // Today's feed logs use exactly the example's five quantities; opening stock was set
        // to the same quantities so every feed balance lands on 0.
        recordFeeding(farmId, sows, maize, 4.0, today, "Morning", createdBy = creator)
        recordFeeding(farmId, growers, no3, 30.0, today, "Morning", createdBy = creator)
        recordFeeding(farmId, weaners, weanerFeed, 1.0, today, "Morning", createdBy = creator)
        recordFeeding(farmId, growers, growerFeed, 1.0, today, "Morning", createdBy = creator)
        recordFeeding(farmId, weaners, pellet, 0.5, today, "Morning", createdBy = creator)

        // A medicine stock, one open treatment and follow-up due today, with an active withdrawal.
        val amox = createItem(
            Item(
                id = Ids.newId(), farmId = farmId, name = "Amoxicillin 20% LA", category = Categories.MEDICINE,
                unit = "ml", reorderLevel = 20.0, withdrawalDays = 14, supplier = "Sample supplier",
                notes = "Sample medicine — not veterinary advice", createdAt = now + 500, updatedAt = now + 500
            ),
            80.0, "Opening stock (sample)", creator
        )
        createItem(
            Item(
                id = Ids.newId(), farmId = farmId, name = "Iron injection", category = Categories.MEDICINE,
                unit = "ml", reorderLevel = 10.0, withdrawalDays = 0, supplier = "Sample supplier",
                notes = "Sample medicine — not veterinary advice", createdAt = now + 510, updatedAt = now + 510
            ),
            40.0, "Opening stock (sample)", creator
        )
        saveTreatment(
            Treatment(
                id = Ids.newId(), farmId = farmId, livestockId = sows.id, scopeLabel = "Sows", diagnosis = "Cough",
                medicineItemId = amox.id, medicineName = amox.name, qtyUsed = 10.0, unit = "ml",
                doseNote = "2 ml per sow", date = Dates.addDays(today, -1), followUpDate = today,
                withdrawalDays = 14, notes = "Sample treatment — not veterinary advice", treatedBy = creator,
                createdAt = now + 600, updatedAt = now + 600
            )
        )

        // One sample ration, editable like any other.
        saveRation(
            Ration(
                id = Ids.newId(), farmId = farmId, name = "Grower mix (sample)", outputItemId = growerFeed.id,
                outputItemName = growerFeed.name,
                components = listOf(
                    RationPart(maize.id, maize.name, 60.0), RationPart(no3.id, no3.name, 30.0),
                    RationPart(pellet.id, pellet.name, 10.0)
                ),
                notes = "Sample only — adjust the parts before you use it.", createdAt = now + 700, updatedAt = now + 700
            )
        )

        fun templateOp(key: String, scopeType: String, scope: Livestock?, date: String, next: String, status: String = OperationStatus.PENDING): Operation {
            val t = OperationTemplates.find(key)!!
            return createOperation(
                Operation(
                    id = Ids.newId(), farmId = farmId, templateKey = t.key, activity = t.name, icon = t.icon,
                    scopeType = scopeType, scopeId = scope?.id ?: "", scopeLabel = scope?.displayName ?: "Whole farm",
                    date = date, nextDate = next, repeatDays = t.repeatDays, status = status,
                    completedAt = if (status == OperationStatus.DONE) date else "", createdBy = creator,
                    createdAt = now + 800, updatedAt = now + 800
                )
            )
        }
        templateOp("deworming", "livestock", sows, Dates.addDays(today, -2), Dates.addDays(today, 88))
        templateOp("biosecurity", "farm", null, today, Dates.addDays(today, 7))
        templateOp("biosecurity", "farm", null, Dates.addDays(today, -7), "", OperationStatus.DONE)
        templateOp("sampling", "livestock", growers, Dates.addDays(today, 3), Dates.addDays(today, 33))
        templateOp("farrowing", "livestock", sows, today, "")
        templateOp("weaning", "livestock", weaners, Dates.addDays(today, 5), "")

        saveSample(
            Sample(
                id = Ids.newId(), farmId = farmId, livestockId = growers.id, scopeLabel = "Growers", type = "Weigh-in",
                avgWeight = 42.5, sampleCount = 20, date = Dates.addDays(today, -7), note = "Sample weigh-in",
                createdBy = creator, createdAt = now + 900, updatedAt = now + 900
            )
        )
        saveSample(
            Sample(
                id = Ids.newId(), farmId = farmId, livestockId = weaners.id, scopeLabel = "Weaners", type = "Weigh-in",
                avgWeight = 18.2, sampleCount = 15, date = Dates.addDays(today, -6), note = "Sample weigh-in",
                createdBy = creator, createdAt = now + 910, updatedAt = now + 910
            )
        )
        return account
    }
}
