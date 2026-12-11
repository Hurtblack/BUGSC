package com.euedrc.bugsc.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal class NewsOriginalLink(
    private val scope: CoroutineScope,
    private val opener: suspend (String) -> Boolean = ::platformOpenUrlAwait,
) {
    var failed by mutableStateOf(false)
        private set
    private var generation = 0L
    private var pending: Job? = null

    fun invalidate() {
        generation++
        pending?.cancel()
        pending = null
        failed = false
    }

    fun open(raw: String): Job {
        invalidate()
        val attempt = generation
        return scope.launch {
            val accepted = try {
                raw.none { it.isWhitespace() || it.isISOControl() || it == '\\' } &&
                    platformIsNewsOriginalUrl(raw) && opener(raw)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                false
            }
            ensureActive()
            if (attempt == generation) failed = !accepted
        }.also { pending = it }
    }
}

internal expect fun platformIsNewsOriginalUrl(raw: String): Boolean
internal expect fun reportNewsReaderVisibleLine(blockKey: String, start: Int, end: Int)
