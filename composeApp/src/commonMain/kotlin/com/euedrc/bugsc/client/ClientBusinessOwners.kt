package com.euedrc.bugsc.client

import com.euedrc.bugsc.scm.ScmClientSession

/** UI-thread lifecycle bridge. Main-account invalidation must precede the next composition. */
internal object ClientBusinessOwners {
    private class Authority(val service: Any, val owner: Any, val current: (ScmClientSession) -> Boolean)
    private class Registration(val service: Any, val invalidate: () -> Unit)
    private val authorities = mutableListOf<Authority>()
    private val registrations = mutableListOf<Registration>()
    fun bind(services: List<Any?>, owner: Any, current: (ScmClientSession) -> Boolean): () -> Unit {
        services.filterNotNull().forEach { service ->
            authorities.removeAll { it.service === service }
            authorities += Authority(service, owner, current)
        }
        return { authorities.removeAll { it.owner === owner } }
    }
    fun isAllowed(service: Any?, session: ScmClientSession?): Boolean {
        if (session?.isLoggedIn != true) return true
        return authorities.firstOrNull { it.service === service }?.current?.invoke(session) ?: true
    }
    fun register(service: Any?, invalidate: () -> Unit): () -> Unit {
        if (service == null) return {}
        val entry = Registration(service, invalidate)
        registrations += entry
        return { registrations.remove(entry) }
    }
    fun invalidate(vararg services: Any?) {
        val old = registrations.filter { entry -> services.any { it === entry.service } }
        registrations.removeAll(old.toSet())
        old.forEach { runCatching { it.invalidate() } }
    }
}
