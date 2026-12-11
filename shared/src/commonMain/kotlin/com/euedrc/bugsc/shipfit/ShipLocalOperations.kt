package com.euedrc.bugsc.shipfit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Fetch AND decode inside [load], so a corrupt primary also permits the backup. */
suspend fun <T> loadShipImage(urls: List<String>, load: suspend (String) -> T): T? {
    for (url in urls.filter(String::isNotBlank).distinct()) {
        currentCoroutineContext().ensureActive()
        try {
            val value = load(url)
            currentCoroutineContext().ensureActive()
            return value
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { /* Images never invalidate the local record. */ }
    }
    return null
}

suspend fun openShipOfficialUrl(url: String, open: suspend (String) -> Boolean): Boolean = try {
    open(url).also { currentCoroutineContext().ensureActive() }
} catch (cancel: CancellationException) { throw cancel }
catch (_: Exception) { false }
