package com.euedrc.bugsc

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.ImageView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

object ImageLoader {
    private const val DISK_CACHE_MAX_SIZE = 50L * 1024 * 1024
    private const val DISK_CACHE_MAX_AGE = 7L * 24 * 60 * 60 * 1000

    private val memoryCacheSize = (Runtime.getRuntime().maxMemory() / 8)
        .coerceIn(20L * 1024 * 1024, 64L * 1024 * 1024)
        .toInt()
    private val cache = object : android.util.LruCache<String, Bitmap>(memoryCacheSize) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val inFlight = ConcurrentHashMap<String, Deferred<Bitmap?>>()
    @Volatile
    private var diskCache: ImageDiskCache? = null

    fun load(
        fragment: Fragment,
        imageView: ImageView,
        url: String?,
        headers: Map<String, String> = emptyMap(),
        requestedWidth: Int = 0,
        requestedHeight: Int = 0,
        onUnavailable: (() -> Unit)? = null,
    ) {
        if (url.isNullOrBlank()) return
        val width = requestedWidth.takeIf { it > 0 } ?: imageView.width.takeIf { it > 0 } ?: 0
        val height = requestedHeight.takeIf { it > 0 } ?: imageView.height.takeIf { it > 0 } ?: 0
        val requestKey = requestKey(url, width, height)
        imageView.tag = requestKey
        cache.get(requestKey)?.let {
            imageView.setImageBitmap(it)
            return
        }
        val cacheDirectory = fragment.requireContext().cacheDir
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val bitmap = loadShared(requestKey) {
                withContext(Dispatchers.IO) {
                    val persistentCache = getDiskCache(cacheDirectory)
                    persistentCache.read(url)
                        ?.let { decodeBitmap(it, width, height) }
                        ?: loadWithOneRetry { download(url, headers) }
                            ?.also { persistentCache.write(url, it) }
                            ?.let { decodeBitmap(it, width, height) }
                }
            }
            if (imageView.tag != requestKey) return@launch
            if (bitmap == null) {
                onUnavailable?.invoke()
            } else {
                cache.put(requestKey, bitmap)
                imageView.setImageBitmap(bitmap)
            }
        }
    }

    private suspend fun loadShared(key: String, loader: suspend () -> Bitmap?): Bitmap? {
        cache.get(key)?.let { return it }
        val mine = CompletableDeferred<Bitmap?>()
        val existing = inFlight.putIfAbsent(key, mine)
        if (existing != null) return existing.await()
        return try {
            loader().also { mine.complete(it) }
        } catch (error: Throwable) {
            mine.complete(null)
            null
        } finally {
            inFlight.remove(key, mine)
        }
    }

    private fun getDiskCache(cacheDirectory: File): ImageDiskCache {
        diskCache?.let { return it }
        return synchronized(this) {
            diskCache ?: ImageDiskCache(
                directory = File(cacheDirectory, "image_cache"),
                maxSizeBytes = DISK_CACHE_MAX_SIZE,
                maxAgeMillis = DISK_CACHE_MAX_AGE,
            ).also { diskCache = it }
        }
    }

    private fun download(url: String, headers: Map<String, String>): ByteArray? {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
        headers.forEach { (key, value) -> conn.setRequestProperty(key, value) }
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { it.readBytes() }.takeIf(ByteArray::isNotEmpty)
        } finally {
            conn.disconnect()
        }
    }

    private fun decodeBitmap(bytes: ByteArray, requestedWidth: Int, requestedHeight: Int): Bitmap? {
        if (requestedWidth <= 0 || requestedHeight <= 0) {
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= requestedWidth &&
            bounds.outHeight / (sampleSize * 2) >= requestedHeight
        ) {
            sampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = max(1, sampleSize) },
        )
    }

    private fun requestKey(url: String, width: Int, height: Int): String =
        if (width > 0 && height > 0) "$url@$width" + "x$height" else url
}
