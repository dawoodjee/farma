package app.farma.android.ui

import app.farma.android.data.Categories

fun categoryEmoji(category: String): String = when (category) {
    Categories.FEED -> "🌾"
    Categories.MEDICINE -> "💊"
    Categories.CHEMICAL -> "🧪"
    Categories.SEED -> "🌱"
    Categories.PRODUCT -> "📦"
    Categories.OTHER -> "🧰"
    else -> "📦"
}

fun isLowStock(balance: Double, reorderLevel: Double): Boolean =
    balance < 0.0 || (reorderLevel > 0.0 && balance <= reorderLevel)

fun stockBadge(balance: Double, reorderLevel: Double): String? = when {
    balance < 0.0 -> "BELOW ZERO"
    balance <= 0.0 && reorderLevel > 0.0 -> "OUT"
    reorderLevel > 0.0 && balance <= reorderLevel -> "LOW"
    else -> null
}
