package com.euedrc.bugsc.client

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal enum class NewsImageSize(val maxEdge: Int) { Card(384), Detail(2048) }

internal sealed interface NewsImageError {
    data object InvalidUrl : NewsImageError
    data object Network : NewsImageError
    data object Timeout : NewsImageError
    data class HttpStatus(val status: Int) : NewsImageError
    data object EmptyBody : NewsImageError
    data object TooLarge : NewsImageError
    data object InvalidImage : NewsImageError
    data object InvalidSize : NewsImageError
}

internal class NewsImageException(val error: NewsImageError) : Exception(error.toString())

private val newsImageJobs = Semaphore(2)
private const val MAX_SOURCE_EDGE = 16_384L
private const val MAX_SOURCE_PIXELS = 32L * 1024 * 1024
private const val MAX_ENCODED_BYTES = 8 * 1024 * 1024

internal class NewsImageLoader(
    private val allowSource: (String) -> Boolean = { true },
    private val fetch: suspend (TransportRequest) -> BinaryHttpResult = { platformExecute(it) },
    private val decode: suspend (ByteArray, Int) -> ImageBitmap = ::platformDecodeNewsImage,
) {
    suspend fun load(url: String, size: NewsImageSize): ImageBitmap {
        currentCoroutineContext().ensureActive()
        val allowed = try {
            url.none { it.isISOControl() || it.isWhitespace() || it == '\\' } &&
                platformIsNewsImageUrl(url) && allowSource(url)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            false
        }
        currentCoroutineContext().ensureActive()
        if (!allowed) throw NewsImageException(NewsImageError.InvalidUrl)

        return newsImageJobs.withPermit {
            val response = try {
                fetch(TransportRequest(ServiceScope.NEWS, "GET", url, mapOf("Accept" to "image/*")))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                val error = when ((failure as? TransportException)?.failure) {
                    TransportFailure.INVALID_REQUEST -> NewsImageError.InvalidUrl
                    TransportFailure.TIMEOUT -> NewsImageError.Timeout
                    TransportFailure.TOO_LARGE -> NewsImageError.TooLarge
                    else -> NewsImageError.Network
                }
                throw NewsImageException(error)
            }
            currentCoroutineContext().ensureActive()
            if (response.status !in 200..299) throw NewsImageException(NewsImageError.HttpStatus(response.status))
            if (response.body.isEmpty()) throw NewsImageException(NewsImageError.EmptyBody)
            checkNewsImageBytes(response.body)
            val bitmap = mapNewsDecodeFailures { decode(response.body, size.maxEdge) }
            currentCoroutineContext().ensureActive()
            checkNewsImageOutput(bitmap.width.toLong(), bitmap.height.toLong(), size.maxEdge)
            bitmap
        }
    }
}

internal expect fun platformIsNewsImageUrl(candidate: String): Boolean

internal expect suspend fun platformDecodeNewsImage(bytes: ByteArray, targetPixels: Int): ImageBitmap

private fun checkNewsImageBytes(bytes: ByteArray) {
    if (bytes.size > MAX_ENCODED_BYTES) throw NewsImageException(NewsImageError.TooLarge)
}

internal fun checkNewsImageSource(width: Long, height: Long) {
    if (width < 1 || height < 1) throw NewsImageException(NewsImageError.InvalidImage)
    if (width > MAX_SOURCE_EDGE || height > MAX_SOURCE_EDGE || width * height > MAX_SOURCE_PIXELS) {
        throw NewsImageException(NewsImageError.TooLarge)
    }
}

internal fun checkNewsImageOutput(width: Long, height: Long, target: Int) {
    if (width < 1 || height < 1) throw NewsImageException(NewsImageError.InvalidImage)
    if (maxOf(width, height) > target || width * height > target.toLong() * target) {
        throw NewsImageException(NewsImageError.TooLarge)
    }
}

internal suspend inline fun decodeNewsImageOnWorker(
    bytes: ByteArray,
    target: Int,
    crossinline decode: () -> ImageBitmap,
): ImageBitmap = withContext(Dispatchers.Default) {
    ensureActive()
    if (target !in 1..NewsImageSize.Detail.maxEdge) throw NewsImageException(NewsImageError.InvalidSize)
    if (bytes.isEmpty()) throw NewsImageException(NewsImageError.InvalidImage)
    checkNewsImageBytes(bytes)
    val bitmap = mapNewsDecodeFailures { decode() }
    ensureActive()
    bitmap
}

private suspend inline fun <T> mapNewsDecodeFailures(block: () -> T): T = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    currentCoroutineContext().ensureActive()
    throw failure as? NewsImageException ?: NewsImageException(NewsImageError.InvalidImage)
}
