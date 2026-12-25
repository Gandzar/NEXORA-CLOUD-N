package com.nexoracloud.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** OCR resolusi terbaca; gambar besar/panjang dipotong per bagian. */
object OcrEngine {
    private const val TILE = 2048
    private const val OVERLAP = 160

    /** null = gagal dibaca (harus dilindungi); "" = tidak ada teks. */
    suspend fun read(ctx: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val rotation = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees }
            }.getOrNull() ?: 0
            @Suppress("DEPRECATION")
            val decoder = ctx.contentResolver.openInputStream(uri)?.use {
                BitmapRegionDecoder.newInstance(it, false)
            } ?: return@withContext null
            try {
                var sample = 1
                while (minOf(decoder.width, decoder.height) / sample > 1600) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val size = TILE * sample
                val step = (TILE - OVERLAP) * sample
                val out = StringBuilder()
                var top = 0
                while (true) {
                    var left = 0
                    while (true) {
                        ensureActive()
                        val rect = Rect(left, top, minOf(left + size, decoder.width), minOf(top + size, decoder.height))
                        val bmp: Bitmap = decoder.decodeRegion(rect, opts) ?: return@withContext null
                        try {
                            out.appendLine(Tasks.await(recognizer.process(InputImage.fromBitmap(bmp, rotation))).text)
                        } finally {
                            bmp.recycle()
                        }
                        if (rect.right >= decoder.width) break
                        left += step
                    }
                    if (top + size >= decoder.height) break
                    top += step
                }
                out.toString().trim()
            } finally {
                decoder.recycle()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } finally {
            recognizer.close()
        }
    }
}
