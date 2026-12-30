package app.farma.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.FileOutputStream

/** Photos are compressed into app-private storage; they never require a network. */
object Photos {
    fun save(context: Context, bitmap: Bitmap): String? = try {
        val dir = File(context.filesDir, "photos").apply { mkdirs() }
        val file = File(dir, "farma-${System.currentTimeMillis()}-${(1000..9999).random()}.jpg")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 84, out)
        }
        file.absolutePath
    } catch (_: Exception) {
        null
    }

    fun load(path: String, maxPx: Int = 720): ImageBitmap? = try {
        val file = File(path)
        if (!file.exists()) null else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth / sample > maxPx || bounds.outHeight / sample > maxPx) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
        }
    } catch (_: Exception) {
        null
    }
}
