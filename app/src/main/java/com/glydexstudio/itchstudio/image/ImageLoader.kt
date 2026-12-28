package com.glydexstudio.itchstudio.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Loads cover images with a memory cache. Images are decoded at a reduced size so large covers
 * do not exhaust memory. Only https is loaded. A view is only updated if it still shows the
 * same URL, so recycled list rows never show the wrong cover.
 */
object ImageLoader {

    private val cacheKb = (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()

    private val cache = object : LruCache<String, Bitmap>(cacheKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private val pool = Executors.newFixedThreadPool(3)

    fun into(view: ImageView, url: String?, maxSidePx: Int) {
        view.tag = url
        view.setImageDrawable(null)
        if (url.isNullOrBlank()) return

        val secure = url.replaceFirst("http://", "https://")
        cache.get(secure)?.let {
            view.setImageBitmap(it)
            return
        }

        pool.execute {
            val bitmap = try {
                download(secure, maxSidePx)
            } catch (e: Exception) {
                null
            }
            if (bitmap != null) cache.put(secure, bitmap)
            view.post {
                if (view.tag == url && bitmap != null) view.setImageBitmap(bitmap)
            }
        }
    }

    private fun download(url: String, maxSidePx: Int): Bitmap? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            if (connection.responseCode !in 200..299) return null
            val bytes = connection.inputStream.use { it.readBytes() }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSidePx) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } finally {
            connection.disconnect()
        }
    }
}
