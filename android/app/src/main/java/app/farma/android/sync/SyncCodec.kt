package app.farma.android.sync

import app.farma.android.data.Farm
import app.farma.android.data.Feeding
import app.farma.android.data.Item
import app.farma.android.data.Livestock
import app.farma.android.data.LivestockEvent
import app.farma.android.data.MixBatch
import app.farma.android.data.MixPart
import app.farma.android.data.Operation
import app.farma.android.data.OperationStatus
import app.farma.android.data.Ration
import app.farma.android.data.RationPart
import app.farma.android.data.Sample
import app.farma.android.data.StockMove
import app.farma.android.data.Treatment
import org.json.JSONArray
import org.json.JSONObject

data class SyncRecord(
    val entity: String,
    val recordId: String,
    val updatedAt: Long,
    val payload: JSONObject
)

/** JSON field names follow docs/SYNC_CONTRACT.md in snake_case. */
object SyncCodec {
    fun readString(o: JSONObject, key: String, default: String = ""): String {
        if (!o.has(key) || o.isNull(key)) return default
        return when (val v = o.opt(key)) {
            null -> default
            is String -> if (v == "None" || v == "null") default else v
            is Number -> v.toString()
            is Boolean -> v.toString()
            else -> v.toString()
        }
    }

    fun readLong(o: JSONObject, key: String, default: Long = 0L): Long =
        readString(o, key).trim().toLongOrNull() ?: readString(o, key).trim().toDoubleOrNull()?.toLong() ?: default

    fun readInt(o: JSONObject, key: String, default: Int = 0): Int =
        readString(o, key).trim().toIntOrNull() ?: readString(o, key).trim().toDoubleOrNull()?.toInt() ?: default

    fun readDouble(o: JSONObject, key: String, default: Double = 0.0): Double =
        readString(o, key).trim().toDoubleOrNull() ?: default

    fun readNullableDouble(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        val s = readString(o, key, "")
        if (s.isBlank()) return null
        return s.toDoubleOrNull()
    }

    fun readBool(o: JSONObject, key: String, default: Boolean = false): Boolean {
        if (!o.has(key) || o.isNull(key)) return default
        return when (val v = o.opt(key)) {
            is Boolean -> v
            is Number -> v.toInt() != 0
            else -> {
                val s = v.toString().trim().lowercase()
                if (s == "1" || s == "true" || s == "yes") true else if (s == "0" || s == "false" || s == "no" || s.isEmpty()) false else default
            }
        }
    }

    fun readNullableInt(o: JSONObject, key: String): Int? {
        if (!o.has(key) || o.isNull(key)) return null
        val s = readString(o, key, "")
        if (s.isBlank() || s == "None") return null
        return s.toIntOrNull() ?: s.toDoubleOrNull()?.toInt()
    }

    private fun JSONObject.putIntBool(key: String, value: Boolean): JSONObject = put(key, if (value) 1 else 0)

    // ---- components

    fun encodeRationParts(parts: List<RationPart>): String = JSONArray().apply {
        parts.forEach { p ->
            put(JSONObject().apply { put("item_id", p.itemId); put("item_name", p.itemName); put("parts", p.parts) })
        }
    }.toString()

    fun encodeMixParts(parts: List<MixPart>): String = JSONArray().apply {
        parts.forEach { p ->
            put(
                JSONObject().apply {
                    put("item_id", p.itemId); put("item_name", p.itemName); put("parts", p.parts); put("qty", p.qty)
                }
            )
        }
    }.toString()

    private fun readArray(o: JSONObject, key: String): JSONArray {
        if (!o.has(key) || o.isNull(key)) return JSONArray()
        return when (val v = o.opt(key)) {
            is JSONArray -> v
            is String -> try { JSONArray(v) } catch (_: Exception) { JSONArray() }
            else -> JSONArray()
        }
    }

    fun parseRationParts(raw: String): List<RationPart> {
        val out = ArrayList<RationPart>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out += RationPart(readString(o, "item_id"), readString(o, "item_name"), readDouble(o, "parts"))
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun parseMixParts(raw: String): List<MixPart> {
        val out = ArrayList<MixPart>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out += MixPart(
                    readString(o, "item_id"), readString(o, "item_name"), readDouble(o, "parts"), readDouble(o, "qty")
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    // ---- farm

    fun encodeFarm(f: Farm): JSONObject = JSONObject().apply {
        put("id", f.id); put("name", f.name); put("code", f.code); put("production_type", f.productionType)
        put("currency", f.currency); put("weight_unit", f.weightUnit); put("feed_unit", f.feedUnit)
        put("feed_bag_kg", f.feedBagKg); put("default_withdrawal_days", f.defaultWithdrawalDays)
        put("owner_name", f.ownerName); put("created_at", f.createdAt); put("updated_at", f.updatedAt)
    }

    fun decodeFarm(o: JSONObject): Farm = Farm(
        id = readString(o, "id"), name = readString(o, "name", "Farm"), code = readString(o, "code"),
        productionType = readString(o, "production_type", "Piggery"),
        currency = readString(o, "currency", "ZMW"), weightUnit = readString(o, "weight_unit", "kg"),
        feedUnit = readString(o, "feed_unit", "Bag"), feedBagKg = readDouble(o, "feed_bag_kg", 50.0),
        defaultWithdrawalDays = readInt(o, "default_withdrawal_days", 0), ownerName = readString(o, "owner_name"),
        createdAt = readLong(o, "created_at"), updatedAt = readLong(o, "updated_at")
    )

    // ---- item

    fun encodeItem(i: Item): JSONObject = JSONObject().apply {
        put("id", i.id); put("farm_id", i.farmId); put("name", i.name); put("category", i.category)
        put("unit", i.unit); put("reorder_level", i.reorderLevel); put("batch_no", i.batchNo)
        put("expiry_date", i.expiryDate); put("withdrawal_days", i.withdrawalDays); put("supplier", i.supplier)
        put("notes", i.notes); put("photo_path", i.photoPath); putIntBool("archived", i.archived)
        put("created_at", i.createdAt); put("updated_at", i.updatedAt)
    }

    fun decodeItem(o: JSONObject, farmId: String): Item = Item(
        id = readString(o, "id"), farmId = readString(o, "farm_id", farmId), name = readString(o, "name"),
        category = readString(o, "category", "Other"), unit = readString(o, "unit", "Piece"),
        reorderLevel = readDouble(o, "reorder_level"), batchNo = readString(o, "batch_no"),
        expiryDate = readString(o, "expiry_date"), withdrawalDays = readInt(o, "withdrawal_days"),
        supplier = readString(o, "supplier"), notes = readString(o, "notes"), photoPath = readString(o, "photo_path"),
        archived = readBool(o, "archived"), createdAt = readLong(o, "created_at"), updatedAt = readLong(o, "updated_at")
    )

    // ---- stock move

    fun encodeMove(m: StockMove): JSONObject = JSONObject().apply {
        put("id", m.id); put("farm_id", m.farmId); put("item_id", m.itemId); put("item_name", m.itemName)
        put("delta", m.delta); put("unit", m.unit); put("date", m.date); put("reason", m.reason)
        put("ref_type", m.refType); put("ref_id", m.refId); put("note", m.note); put("created_by", m.createdBy)
        put("created_at", m.createdAt); put("updated_at", m.updatedAt)
    }

    fun decodeMove(o: JSONObject, farmId: String): StockMove = StockMove(
        id = readString(o, "id"), farmId = readString(o, "farm_id", farmId), itemId = readString(o, "item_id"),
        itemName = readString(o, "item_name"), delta = readDouble(o, "delta"), unit = readString(o, "unit"),
        date = readString(o, "date"), reason = readString(o, "reason", "Other"), refType = readString(o, "ref_type"),
        refId = readString(o, "ref_id"), note = readString(o, "note"), createdBy = readString(o, "created_by"),
        createdAt = readLong(o, "created_at"), updatedAt = readLong(o, "updated_at")
    )

    // ---- livestock

    fun encodeLivestock(l: Livestock): JSONObject = JSONObject().apply {
        put("id", l.id); put("farm_id", l.farmId); put("species", l.species); put("name", l.name)
        put("category", l.category); put("tag", l.tag); putIntBool("is_individual", l.isIndividual)
        put("count", l.count); put("photo_path", l.photoPath); put("notes", l.notes)
        putIntBool("archived", l.archived); put("created_at", l.createdAt); put("updated_at", l.updatedAt)
    }

    fun decodeLivestock(o: JSONObject, farmId: String): Livestock = Livestock(
        id = readString(o, "id"), farmId = readString(o, "farm_id", farmId), species = readString(o, "species", "Pig"),
        name = readString(o, "name"), category = readString(o, "category"), tag = readString(o, "tag"),
        isIndividual = readBool(o, "is_individual"), count = readInt(o, "count"),
        photoPath = readString(o, "photo_path"), notes = readString(o, "notes"), archived = readBool(o, "archived"),
        createdAt = readLong(o, "created_at"), updatedAt = readLong(o, "updated_at")
    )

    fun encodeEvent(e: LivestockEvent): JSONObject = JSONObject().apply {
        put("id", e.id); put("farm_id", e.farmId); put("livestock_id", e.livestockId); put("species", e.species)
        put("type", e.type); put("count", e.count); put("date", e.date); put("note", e.note)
        put("photo_path", e.photoPath); put("created_by", e.createdBy); put("created_at", e.createdAt)
        put("updated_at", e.updatedAt)
    }

    fun decodeEvent(o: JSONObject, farmId: String): LivestockEvent = LivestockEvent(
        id = readString(o, "id"), farmId = readString(o, "farm_id", farmId), livestockId = readString(o, "livestock_id"),
        species = readString(o, "species"), type = readString(o, "type"), count = readInt(o, "count"),
        date = readString(o, "date"), note = readString(o, "note"), photoPath = readString(o, "photo_path"),
        createdBy = readString(o, "created_by"), createdAt = readLong(o, "created_at"), updatedAt = readLong(o, "updated_at")
    )

    // ---- ration

    fun encodeRation(r: Ration): JSONObject = JSONObject().apply {
        put("id", r.id); put("farm_id", r.farmId); put("name", r.name); put("output_item_id", r.outputItemId)
        put("output_item_name", r.outputItemName)
        put("components_json", JSONArray(encodeRationParts(r.components)))
        put("notes", r.notes); put("created_at", r.createdAt); put("updated_at", r.updatedAt)
    }

    private fun partsFromArray(arr: JSONArray, withQty: Boolean): JSONArray {
        // Input is validated JSON; return as-is so round-trips preserve numbers.
        return arr
    }

    private fun rationPartsFrom(o: JSONObject): List<RationPart> {
        val out = ArrayList<RationPart>()
        val arr = readArray(o, "components_json")
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            out += RationPart(readString(p, "item_id"), readString(p, "item_name"), readDouble(p, "parts"))
        }
        return out
    }

    private fun mixPartsFrom(o: JSONObject): List<MixPart> {
        val out = ArrayList<MixPart>()
        val arr = readArray(o, "components_json")
        for (i in 0 until arr.length()) {
            val p = arr.optJSONObject(i) ?: continue
            out += MixPart(
                readString(p, "item_id"), readString(p, "item_name"), readDouble(p, "parts"), readDouble(p, "qty")
            )
        }
        return out
    }

    fun decodeRation(o: JSONObject, farmId: String): Ration = Ration(
        id = readString(o, "id"), farmId = readString(o, "farm_id", farmId), name = readString(o, "name"),
        outputItemId = readString(o, "output_item_id"), outputItemName = readString(o, "output_item_name"),
        components = rationPartsFrom(o), notes = readString(o, "notes"), createdAt = readLong(o, "created_at"),
        updatedAt = readLong(o, "updated_at")
    )

    // ---- mix batch

    fun encodeMixBatch(m: MixBatch): JSONObject = JSONObject().apply {
        put("id", m.id); put("farm_id", m.farmId); put("ration_id", m.rationId); put("ration_name", m.rationName)
        put("output_item_id", m.outputItemId); put("output_item_name", m.outputItemName)
        put("output_qty", m.outputQty); put("output_unit", m.outputUnit)
        put("components_json", JSONArray(encodeMixParts(m.components))); put("date", m.date); put("note", m.note)
        put("photo_path", m.photoPath); put("made_by", m.madeBy); put("created_at", m.createdAt)
        put("updated_at", m.updatedAt)
    }

    fun decodeMixBatch(o: JSONObject, farmId: String): MixBatch = MixBatch(
        id = readString(o, "id"), farmId = readString(o, "farm_id", farmId), rationId = readString(o, "ration_id"),
        rationName = readString(o, "ration_name"), outputItemId = readString(o, "output_item_id"),
        outputItemName = readString(o, "output_item_name"), outputQty = readDouble(o, "output_qty"),
        outputUnit = readString(o, "output_unit", "Bag"), components = mixPartsFrom(o), date = readString(o, "date"),
        note = readString(o, "note"), photoPath = readString(o, "photo_path"), madeBy = readString(o, "made_by"),
        createdAt = readLong(o, "created_at"), updatedAt = readLong(o, "updated_at")
    )

    // ---- feeding

    fun encodeFeeding(f: Feeding): JSONObject = JSONObject().apply {
        put("id", f.id); put("farm_id", f.farmId); put("livestock_id", f.livestockId)
        put("livestock_name", f.livestockName); put("date", f.date); put("feed_item_id", f.feedItemId)
        put("feed_item_name", f.feedItemName); put("qty", f.qty); put("unit", f.unit); put("meal", f.meal)
        put("note", f.note); put("photo_path", f.photoPath); put("created_by", f.createdBy)
        put("created_at", f.createdAt); put("updated_at", f.updatedAt)
    }

    fun decodeFeeding(o: JSONObject, farmId: String): Feeding = Feeding(
        id = readString(o, "id"), farmId = readString(o, "farm_id", farmId), livestockId = readString(o, "livestock_id"),
        livestockName = readString(o, "livestock_name"), date = readString(o, "date"),
        feedItemId = readString(o, "feed_item_id"), feedItemName = readString(o, "feed_item_name"),
        qty = readDouble(o, "qty"), unit = readString(o, "unit", "Bag"), meal = readString(o, "meal", "Morning"),
        note = readString(o, "note"), photoPath = readString(o, "photo_path"), createdBy = readString(o, "created_by"),
        createdAt = readLong(o, "created_at"), updatedAt = readLong(o, "updated_at")
    )

    // ---- operation

    fun encodeOperation(o: Operation): JSONObject = JSONObject().apply {
        put("id", o.id); put("farm_id", o.farmId); put("template_key", o.templateKey); put("activity", o.activity)
        put("icon", o.icon); put("scope_type", o.scopeType); put("scope_id", o.scopeId)
        put("scope_label", o.scopeLabel); put("date", o.date); put("next_date", o.nextDate)
        if (o.repeatDays == null) put("repeat_days", JSONObject.NULL) else put("repeat_days", o.repeatDays)
        put("status", o.status); put("notes", o.notes); put("photo_path", o.photoPath)
        put("completed_at", o.completedAt); put("created_by", o.createdBy); put("created_at", o.createdAt)
        put("updated_at", o.updatedAt)
    }

    fun decodeOperation(o: JSONObject, farmId: String): Operation = Operation(
        id = readString(o, "id"), farmId = readString(o, "farm_id", farmId),
        templateKey = readString(o, "template_key", "custom"), activity = readString(o, "activity"),
        icon = readString(o, "icon", "📋"), scopeType = readString(o, "scope_type", "farm"),
        scopeId = readString(o, "scope_id"), scopeLabel = readString(o, "scope_label", "Whole farm"),
        date = readString(o, "date"), nextDate = readString(o, "next_date"),
        repeatDays = readNullableInt(o, "repeat_days"), status = readString(o, "status", OperationStatus.PENDING),
        notes = readString(o, "notes"), photoPath = readString(o, "photo_path"), completedAt = readString(o, "completed_at"),
        createdBy = readString(o, "created_by"), createdAt = readLong(o, "created_at"), updatedAt = readLong(o, "updated_at")
    )

    // ---- treatment

    fun encodeTreatment(t: Treatment): JSONObject = JSONObject().apply {
        put("id", t.id); put("farm_id", t.farmId); put("livestock_id", t.livestockId)
        put("scope_label", t.scopeLabel); put("diagnosis", t.diagnosis); put("medicine_item_id", t.medicineItemId)
        put("medicine_name", t.medicineName); put("qty_used", t.qtyUsed); put("unit", t.unit)
        put("dose_note", t.doseNote); put("date", t.date); put("follow_up_date", t.followUpDate)
        putIntBool("follow_up_done", t.followUpDone); put("follow_up_of", t.followUpOf)
        put("withdrawal_days", t.withdrawalDays); put("withdrawal_end_date", t.withdrawalEndDate)
        put("notes", t.notes); put("photo_path", t.photoPath); put("treated_by", t.treatedBy)
        put("created_at", t.createdAt); put("updated_at", t.updatedAt)
    }

    fun decodeTreatment(o: JSONObject, farmId: String): Treatment = Treatment(
        id = readString(o, "id"), farmId = readString(o, "farm_id", farmId), livestockId = readString(o, "livestock_id"),
        scopeLabel = readString(o, "scope_label", "Whole farm"), diagnosis = readString(o, "diagnosis"),
        medicineItemId = readString(o, "medicine_item_id"), medicineName = readString(o, "medicine_name"),
        qtyUsed = readDouble(o, "qty_used"), unit = readString(o, "unit"), doseNote = readString(o, "dose_note"),
        date = readString(o, "date"), followUpDate = readString(o, "follow_up_date"),
        followUpDone = readBool(o, "follow_up_done"), followUpOf = readString(o, "follow_up_of"),
        withdrawalDays = readInt(o, "withdrawal_days"), withdrawalEndDate = readString(o, "withdrawal_end_date"),
        notes = readString(o, "notes"), photoPath = readString(o, "photo_path"), treatedBy = readString(o, "treated_by"),
        createdAt = readLong(o, "created_at"), updatedAt = readLong(o, "updated_at")
    )

    // ---- sample

    fun encodeSample(s: Sample): JSONObject = JSONObject().apply {
        put("id", s.id); put("farm_id", s.farmId); put("livestock_id", s.livestockId)
        put("scope_label", s.scopeLabel); put("type", s.type)
        if (s.avgWeight == null) put("avg_weight", JSONObject.NULL) else put("avg_weight", s.avgWeight)
        put("sample_count", s.sampleCount); put("description", s.description); put("date", s.date)
        put("note", s.note); put("photo_path", s.photoPath); put("created_by", s.createdBy)
        put("created_at", s.createdAt); put("updated_at", s.updatedAt)
    }

    fun decodeSample(o: JSONObject, farmId: String): Sample = Sample(
        id = readString(o, "id"), farmId = readString(o, "farm_id", farmId), livestockId = readString(o, "livestock_id"),
        scopeLabel = readString(o, "scope_label", "Whole farm"), type = readString(o, "type", "Weigh-in"),
        avgWeight = readNullableDouble(o, "avg_weight"), sampleCount = readInt(o, "sample_count"),
        description = readString(o, "description"), date = readString(o, "date"), note = readString(o, "note"),
        photoPath = readString(o, "photo_path"), createdBy = readString(o, "created_by"),
        createdAt = readLong(o, "created_at"), updatedAt = readLong(o, "updated_at")
    )
}
