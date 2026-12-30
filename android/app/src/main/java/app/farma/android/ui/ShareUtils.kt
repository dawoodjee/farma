package app.farma.android.ui

import android.content.Context
import android.content.Intent

object ShareUtils {
    private fun sendToPackage(context: Context, text: String, subject: String, pkg: String): Boolean = try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            setPackage(pkg)
        }
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }

    /**
     * Opens WhatsApp (or WhatsApp Business) when installed. Otherwise falls back to the
     * Android share sheet so the report can still be sent by any installed app.
     */
    fun shareToWhatsApp(context: Context, text: String, subject: String = "Farma daily report"): Boolean {
        if (sendToPackage(context, text, subject, "com.whatsapp")) return true
        if (sendToPackage(context, text, subject, "com.whatsapp.w4b")) return true
        return try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                putExtra(Intent.EXTRA_SUBJECT, subject)
            }
            context.startActivity(Intent.createChooser(send, "Share farm report"))
            true
        } catch (_: Exception) {
            false
        }
    }
}
