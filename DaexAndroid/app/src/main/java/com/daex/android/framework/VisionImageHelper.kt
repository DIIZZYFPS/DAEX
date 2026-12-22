package com.daex.android.framework

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileOutputStream

private const val TAG = "VisionImageHelper"
private const val MAX_DIMENSION_PX = 1024
private const val JPEG_QUALITY = 85
private const val VISION_PREFIX = "vision_"
private const val VISION_SUFFIX = ".jpg"
private const val MAX_AGE_MS = 24L * 60L * 60L * 1000L

/**
 * Persists bitmaps (assistant screenshots) and content URIs (photo picker / share sheet) as
 * compact JPEG files in app cache for LiteRT-LM `Content.ImageFile` multimodal prompts.
 */
object VisionImageHelper {

    fun saveBitmapToCache(context: Context, bitmap: Bitmap): String? = runCatching {
        val scaled = scaleDown(bitmap, MAX_DIMENSION_PX)
        val file = File(context.cacheDir, "$VISION_PREFIX${System.currentTimeMillis()}$VISION_SUFFIX")
        FileOutputStream(file).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        }
        if (scaled !== bitmap) scaled.recycle()
        file.absolutePath
    }.onFailure {
        Log.e(TAG, "Failed to save bitmap for vision input", it)
    }.getOrNull()

    fun saveUriToCache(context: Context, uri: Uri): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_DIMENSION_PX)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return@runCatching null
        val path = saveBitmapToCache(context, decoded)
        decoded.recycle()
        path
    }.onFailure {
        Log.e(TAG, "Failed to decode URI for vision input", it)
    }.getOrNull()

    fun cleanupOldCache(context: Context) {
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        runCatching {
            context.cacheDir.listFiles()?.forEach { file ->
                if (file.name.startsWith(VISION_PREFIX) &&
                    file.name.endsWith(VISION_SUFFIX) &&
                    file.lastModified() < cutoff
                ) {
                    file.delete()
                }
            }
            Unit
        }.getOrElse {}
    }

    private fun scaleDown(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = maxOf(w, h)
        if (longest <= maxEdge || longest <= 0) return bitmap
        val ratio = maxEdge.toFloat() / longest
        val targetW = (w * ratio).toInt().coerceAtLeast(1)
        val targetH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        var longest = maxOf(width, height)
        while (longest / 2 >= maxEdge) {
            longest /= 2
            sample *= 2
        }
        return sample
    }
}
