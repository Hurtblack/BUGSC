package com.euedrc.bugsc.client

import com.euedrc.bugsc.timer.HangarTimerStore

expect fun platformTimerStore(): HangarTimerStore

/** Refresh from absolute wall time immediately when the host becomes active. */
expect fun observeTimerForeground(onForeground: () -> Unit): () -> Unit
