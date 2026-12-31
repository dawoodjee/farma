package app.farma.android.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent

/** Text sharing/copying helpers. No permissions needed. */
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
     * Opens WhatsApp (or WhatsApp Business) when installed, otherwise falls back to the
     * Android share chooser so the report can be sent through any installed app.
     */
    fun shareToWhatsApp(context: Context, text: String, subject: String = "Farma daily report"): Boolean {
        if (sendToPackage(context, text, subject, "com.whatsapp")) return true
        if (sendToPackage(context, text, subject, "com.whatsapp.w4b")) return true
        return shareText(context, text, subject)
    }

    fun shareText(context: Context, text: String, subject: String, chooserTitle: String = "Share farm report"): Boolean = try {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, subject)
        }
        context.startActivity(Intent.createChooser(send, chooserTitle))
        true
    } catch (_: Exception) {
        false
    }

    fun copyText(context: Context, label: String, text: String): Boolean = try {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText(label, text))
        true
    } catch (_: Exception) {
        false
    }
}
