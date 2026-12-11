package com.euedrc.bugsc.client

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** A recreated UI host must join the existing history writer, not restore a competing one. */
internal class GuideOwnerRegistry(
    private val applicationScope: CoroutineScope,
    private val create: (CoroutineScope) -> GuideSessionOwner = { GuideSessionOwner(it) },
) {
    private val owner by lazy { create(applicationScope) }
    fun forHost(): GuideSessionOwner = owner
}

/** The process owns the session and write queue; page/host disposal cannot destroy them. */
internal object ApplicationGuide {
    private val registry = GuideOwnerRegistry(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    fun forHost(): GuideSessionOwner = registry.forHost()
    fun forHost(services: ClientOnlineServices, accounts: AccountSessionOwner): GuideSessionOwner = registry.forHost().also { it.configure(services, accounts) }
}

/** Opaque identity for one page opening; an obsolete host cannot close a newer opening. */
internal class GuidePageLease
