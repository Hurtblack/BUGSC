package com.euedrc.bugsc.client

import androidx.compose.ui.graphics.ImageBitmap
import com.euedrc.bugsc.shipfit.loadShipImage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// Bound the entire fetch/decode pipeline across cards and host instances. A decoder that
// is still returning retains its reservation even if the display has been cancelled.
private val catalogImageJobs = Semaphore(2)

/** Anonymous catalog media; it does not use the news or account HTTP sessions. */
internal class CatalogImageLoader(
    private val fetch: suspend (String) -> ByteArray = ::platformShipImage,
    private val decode: suspend (ByteArray, Int) -> ImageBitmap = ::platformDecodeNewsImage,
) {
    suspend fun load(urls: List<String>, maxEdge: Int = 384): ImageBitmap? {
        require(maxEdge in 1..NewsImageSize.Detail.maxEdge)
        currentCoroutineContext().ensureActive()
        return catalogImageJobs.withPermit {
            loadShipImage(urls) { url ->
                val bytes = fetch(url)
                currentCoroutineContext().ensureActive()
                check(bytes.isNotEmpty() && bytes.size <= SHIP_IMAGE_MAX_BYTES)
                val image = decode(bytes, maxEdge)
                currentCoroutineContext().ensureActive()
                checkNewsImageOutput(image.width.toLong(), image.height.toLong(), maxEdge)
                image
            }
        }
    }
}
