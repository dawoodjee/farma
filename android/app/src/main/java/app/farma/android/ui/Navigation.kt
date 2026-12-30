package app.farma.android.ui

import app.farma.android.data.Categories
import app.farma.android.data.EventTypes

enum class MainTab(val key: String) {
    HOME("home"), HERD("herd"), FEED("feed"), STOCK("stock"), MORE("more")
}

enum class SubScreen(val title: String) {
    CALENDAR("Calendar"), HEALTH("Health"), SAMPLES("Weigh-ins & samples"), REPORTS("Reports"), SETTINGS("Settings")
}

sealed interface FarmaModal {
    data class FeedNow(val date: String = "") : FarmaModal
    data class CountEvent(val type: String = EventTypes.BIRTH, val livestockId: String = "") : FarmaModal
    data class Treatment(val followUpOf: String = "") : FarmaModal
    data object Sample : FarmaModal
    data class Mix(val rationId: String = "") : FarmaModal
    data class EditRation(val rationId: String = "") : FarmaModal
    data class ItemSheet(val itemId: String? = null, val category: String = Categories.FEED) : FarmaModal
    data class AddLivestock(val livestockId: String? = null, val species: String = "Pig") : FarmaModal
    data class OperationSchedule(val templateKey: String = "custom", val date: String = "") : FarmaModal
    data class OperationComplete(val opId: String) : FarmaModal
    data object AccountSheet : FarmaModal
}
