package com.euedrc.bugsc.client

/** WebKit decisions may describe a same-document action that never starts a new load. */
internal class NewsVerificationNavigation<T : Any>(
    private val publish: (NewsVerificationStatus) -> Unit,
    private val sameNavigation: (T, T) -> Boolean = { first, second -> first === second },
) {
    var current: T? = null
        private set
    private var blocked = false

    fun decided(allow: Boolean) {
        if (!allow) {
            blocked = true
            publish(NewsVerificationStatus.Blocked)
        }
    }

    fun started(id: T?) {
        if (id == null) return
        current = id
        blocked = false
        publish(NewsVerificationStatus.Loading)
    }

    fun finished(id: T?) {
        if (!isCurrent(id)) return
        current = null
        if (!blocked) publish(NewsVerificationStatus.Loaded)
    }

    fun failed(id: T?, policyCancellation: Boolean) {
        if (!isCurrent(id)) return
        current = null
        if (!(blocked && policyCancellation)) publish(NewsVerificationStatus.Failed)
    }

    fun terminated() {
        current = null
        publish(NewsVerificationStatus.Failed)
    }

    private fun isCurrent(id: T?): Boolean {
        val expected = current ?: return false
        return id != null && sameNavigation(expected, id)
    }
}
