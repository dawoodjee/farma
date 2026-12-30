package app.farma.android.data

import java.util.UUID

/** Stable IDs are generated on the phone so offline records can sync without renumbering. */
object Ids {
    fun newId(): String = UUID.randomUUID().toString()
}

object Roles {
    const val OWNER = "Owner"
    const val MANAGER = "Manager"
    const val WORKER = "Worker"
    const val VIEWER = "Viewer"
    val ALL = listOf(OWNER, MANAGER, WORKER, VIEWER)
    fun canManage(role: String): Boolean = role == OWNER || role == MANAGER
    fun canRecord(role: String): Boolean = role != VIEWER
}

object Categories {
    const val FEED = "Feed"
    const val MEDICINE = "Medicine"
    const val CHEMICAL = "Chemical"
    const val SEED = "Seed"
    const val PRODUCT = "Product"
    const val OTHER = "Other"
    val ALL = listOf(FEED, MEDICINE, CHEMICAL, SEED, PRODUCT, OTHER)
}

object Units {
    val SUGGESTED = listOf("Bag", "kg", "Litre", "Bottle", "Dose", "Piece")
    val FEED = listOf("Bag", "kg")
    val MEDICINE = listOf("Bottle", "Dose", "ml", "kg")
}

object Species {
    val ORDER = listOf("Pig", "Goat", "Sheep", "V.chicken", "Ducks", "Geese", "Guineafowl")
    val ALL = ORDER + "Other"
    fun emoji(species: String): String = when (species) {
        "Pig" -> "🐖"
        "Goat" -> "🐐"
        "Sheep" -> "🐑"
        "V.chicken" -> "🐔"
        "Ducks" -> "🦆"
        "Geese" -> "🪿"
        "Guineafowl" -> "🐦"
        "Cattle" -> "🐄"
        else -> "🐾"
    }
    fun pigCategories() = listOf("Sows", "Boars", "Weaners", "Growers", "Finishers", "Piglets", "Mixed herd")
    fun categories(species: String): List<String> =
        if (species == "Pig") pigCategories() else listOf("Breeding", "Growing", "Mixed herd")
}

object EventTypes {
    const val BIRTH = "Birth"
    const val MORTALITY = "Mortality"
    const val SOLD = "Sold"
    const val CULLED = "Culled"
    const val PURCHASE = "Purchase"
    const val ADJUSTMENT = "Adjustment"
    val REPORTED = listOf(BIRTH, MORTALITY, SOLD, CULLED)
}

object StockReasons {
    const val OPENING = "Opening"
    const val PURCHASE = "Purchase"
    const val FEED = "Feed"
    const val MIX = "Mix"
    const val TREATMENT = "Treatment"
    const val ADJUSTMENT = "Adjustment"
    const val RETURN = "Return"
    const val OTHER = "Other"
}

object OperationStatus {
    const val PENDING = "Pending"
    const val DONE = "Done"
    const val SKIPPED = "Skipped"
}

data class Account(
    val id: String,
    val farmId: String,
    val displayName: String,
    val role: String,
    val serverUrl: String = "",
    val apiKey: String = "",
    val apiSecret: String = "",
    val lastSyncAt: Long = 0L,
    val lastSyncMessage: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val farmName: String = ""
) {
    val isConnected: Boolean
        get() = serverUrl.isNotBlank() && apiKey.isNotBlank() && apiSecret.isNotBlank()
}

data class Farm(
    val id: String,
    val name: String,
    val code: String,
    val productionType: String = "Piggery",
    val currency: String = "ZMW",
    val weightUnit: String = "kg",
    val feedUnit: String = "Bag",
    val feedBagKg: Double = 50.0,
    val defaultWithdrawalDays: Int = 0,
    val ownerName: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val dirty: Boolean = false
)

data class Item(
    val id: String,
    val farmId: String,
    val name: String,
    val category: String,
    val unit: String,
    val reorderLevel: Double = 0.0,
    val batchNo: String = "",
    val expiryDate: String = "",
    val withdrawalDays: Int = 0,
    val supplier: String = "",
    val notes: String = "",
    val photoPath: String = "",
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val dirty: Boolean = false
)

/** Append-only stock ledger row. Balance = sum of delta. */
data class StockMove(
    val id: String,
    val farmId: String,
    val itemId: String,
    val itemName: String,
    val delta: Double,
    val unit: String,
    val date: String,
    val reason: String,
    val refType: String = "",
    val refId: String = "",
    val note: String = "",
    val createdBy: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val dirty: Boolean = false
)

data class Livestock(
    val id: String,
    val farmId: String,
    val species: String,
    val name: String,
    val category: String = "",
    val tag: String = "",
    val isIndividual: Boolean = false,
    val count: Int = 0,
    val photoPath: String = "",
    val notes: String = "",
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val dirty: Boolean = false
) {
    val emoji: String get() = Species.emoji(species)
    val displayName: String
        get() = when {
            isIndividual && tag.isNotBlank() -> "$species · $tag"
            tag.isNotBlank() -> "$name · $tag"
            else -> name
        }
}

data class LivestockEvent(
    val id: String,
    val farmId: String,
    val livestockId: String,
    val species: String,
    val type: String,
    val count: Int,
    val date: String,
    val note: String = "",
    val photoPath: String = "",
    val createdBy: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val dirty: Boolean = false
)

data class RationPart(
    val itemId: String,
    val itemName: String,
    val parts: Double
)

data class MixPart(
    val itemId: String,
    val itemName: String,
    val parts: Double,
    val qty: Double
)

data class Ration(
    val id: String,
    val farmId: String,
    val name: String,
    val outputItemId: String,
    val outputItemName: String,
    val components: List<RationPart>,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val dirty: Boolean = false
)

data class MixBatch(
    val id: String,
    val farmId: String,
    val rationId: String,
    val rationName: String,
    val outputItemId: String,
    val outputItemName: String,
    val outputQty: Double,
    val outputUnit: String,
    val components: List<MixPart>,
    val date: String,
    val note: String = "",
    val photoPath: String = "",
    val madeBy: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val dirty: Boolean = false
)

data class Feeding(
    val id: String,
    val farmId: String,
    val livestockId: String,
    val livestockName: String,
    val date: String,
    val feedItemId: String,
    val feedItemName: String,
    val qty: Double,
    val unit: String,
    val meal: String = "Morning",
    val note: String = "",
    val photoPath: String = "",
    val createdBy: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val dirty: Boolean = false
)

data class Operation(
    val id: String,
    val farmId: String,
    val templateKey: String = "custom",
    val activity: String,
    val icon: String = "📋",
    val scopeType: String = "farm",
    val scopeId: String = "",
    val scopeLabel: String = "Whole farm",
    val date: String,
    val nextDate: String = "",
    val repeatDays: Int? = null,
    val status: String = OperationStatus.PENDING,
    val notes: String = "",
    val photoPath: String = "",
    val completedAt: String = "",
    val createdBy: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val dirty: Boolean = false
) {
    fun isOverdue(today: String): Boolean = status == OperationStatus.PENDING && date < today
}

data class Treatment(
    val id: String,
    val farmId: String,
    val livestockId: String = "",
    val scopeLabel: String = "Whole farm",
    val diagnosis: String,
    val medicineItemId: String = "",
    val medicineName: String = "",
    val qtyUsed: Double,
    val unit: String = "",
    val doseNote: String = "",
    val date: String,
    val followUpDate: String = "",
    val followUpDone: Boolean = false,
    val followUpOf: String = "",
    val withdrawalDays: Int = 0,
    val withdrawalEndDate: String = "",
    val notes: String = "",
    val photoPath: String = "",
    val treatedBy: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val dirty: Boolean = false
) {
    val followUpDue: Boolean get() = !followUpDone && followUpDate.isNotBlank()
}

data class Sample(
    val id: String,
    val farmId: String,
    val livestockId: String = "",
    val scopeLabel: String = "Whole farm",
    val type: String = "Weigh-in",
    val avgWeight: Double? = null,
    val sampleCount: Int = 0,
    val description: String = "",
    val date: String,
    val note: String = "",
    val photoPath: String = "",
    val createdBy: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val dirty: Boolean = false
)

data class Member(
    val id: String,
    val farmId: String,
    val user: String,
    val displayName: String,
    val role: String,
    val active: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis()
)

data class SyncOutcome(
    val ok: Boolean,
    val pushed: Int = 0,
    val pulled: Int = 0,
    val message: String = ""
)
