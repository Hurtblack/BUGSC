package com.euedrc.bugsc.client

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.euedrc.bugsc.news.NewsFeedFailure
import com.euedrc.bugsc.news.NewsFeedSession
import com.euedrc.bugsc.news.NewsFetchError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal enum class NewsVerificationStatus { Loading, Loaded, Failed, Blocked, SystemAccepted }

internal fun interface NewsVerificationSurface {
    fun close()
}

/** Commands and platform callbacks run on the feed session's dispatcher. */
internal class NewsVerificationOwner(
    internal val scope: CoroutineScope,
    private val session: NewsFeedSession,
) {
    class Attempt internal constructor(internal val failure: NewsFeedFailure)

    private data class Display(val attempt: Attempt, val status: NewsVerificationStatus)

    private var display by mutableStateOf<Display?>(null)
    private var surface: NewsVerificationSurface? = null
    private var surfaceLifetime: Job? = null
    val attempt: Attempt? get() = display?.attempt
    val status: NewsVerificationStatus? get() = display?.status

    fun open(displayedFailure: NewsFeedFailure): Attempt? {
        if (!scope.isActive) return null
        val currentFailure = session.state.value.failure ?: return null
        if (currentFailure.fetchError != NewsFetchError.Verification || currentFailure != displayedFailure) return null

        // The UI may still show an equal older value. Freeze the current instance for this opening.
        val opening = Attempt(currentFailure)
        invalidate()
        display = Display(opening, NewsVerificationStatus.Loading)
        return opening
    }

    fun acquireSurface(from: Attempt, create: () -> NewsVerificationSurface): NewsVerificationSurface? {
        if (!isCurrent(from)) return null
        surface?.let { return it }
        val created = create()
        if (!isCurrent(from)) {
            created.close()
            return null
        }
        surface = created
        // Cancellation resumes this child on the owner's dispatcher, including native view cleanup.
        surfaceLifetime = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (attempt === from) invalidate()
            }
        }
        return created
    }

    fun invalidate() {
        display = null
        val closing = surface
        surface = null
        val lifetime = surfaceLifetime
        surfaceLifetime = null
        lifetime?.cancel()
        closing?.close()
    }

    fun cancel(from: Attempt) {
        if (attempt === from) invalidate()
    }

    fun updateStatus(from: Attempt, status: NewsVerificationStatus) {
        if (isCurrent(from)) display = Display(from, status)
    }

    fun retry(from: Attempt): Job? {
        if (!isCurrent(from)) return null
        invalidate()
        return session.retryIfCurrent(from.failure)
    }

    fun isCurrent(from: Attempt): Boolean =
        scope.isActive && attempt === from && session.state.value.failure === from.failure
}
