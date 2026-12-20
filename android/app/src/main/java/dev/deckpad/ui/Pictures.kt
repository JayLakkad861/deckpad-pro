package dev.deckpad.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import dev.deckpad.data.library.Answer
import dev.deckpad.data.net.DeckConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Pictures chosen on the phone are made smaller here and stored on the PC, so they belong to the deck. */
object Pictures {
    /** The "img:..." name to put into the config, or what went wrong. */
    suspend fun upload(context: Context, connection: DeckConnection, uri: Uri, background: Boolean): Answer<String> = try {
        val bytes = withContext(Dispatchers.IO) { shrink(context, uri, background) }
        Answer.Ok(connection.uploadIcon(bytes, background))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Answer.Failed("The picture could not be used: ${e.message}")
    }

    private fun shrink(context: Context, uri: Uri, background: Boolean): ByteArray {
        val side = if (background) 1600 else 256
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("this file is not a picture")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= side * 2) sample *= 2
        val bmp = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("it could not be read")
        val scale = side.toFloat() / maxOf(bmp.width, bmp.height)
        val out = if (scale < 1f) {
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
        } else bmp
        return ByteArrayOutputStream().use { stream ->
            if (background) out.compress(Bitmap.CompressFormat.JPEG, 88, stream) else out.compress(Bitmap.CompressFormat.PNG, 100, stream)
            stream.toByteArray()
        }
    }
}
