package com.euedrc.bugsc.client

/** Anonymous, cancellable transport dedicated to timer synchronization. */
expect suspend fun platformFetchTimerScript(): String
