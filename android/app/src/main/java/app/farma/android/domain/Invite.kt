package app.farma.android.domain

/** Team invite text shared from Settings (and the "farm created" banner). */
object Invite {
    const val APP_LINK = "https://github.com/dawoodjee/farma/releases/latest"

    fun text(farmKey: String): String = buildString {
        append("Join our Farma daily report\n")
        append("Farm key: ").append(farmKey).append('\n')
        append("App: ").append(APP_LINK)
    }
}
