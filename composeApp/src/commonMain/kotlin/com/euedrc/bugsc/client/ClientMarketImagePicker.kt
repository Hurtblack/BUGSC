package com.euedrc.bugsc.client

/** Opens a single explicit system file choice; cancellation returns null and reads no other files. */
internal expect suspend fun platformPickMarketImage(): ClientMarketImage?
