@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.client

import platform.Foundation.*

internal actual fun clientScmWorkflowDate(timestamp: Long): String = NSDateFormatter().apply {
    dateFormat = "yyyy-MM-dd"
}.stringFromDate(NSDate.dateWithTimeIntervalSince1970(if (timestamp < 100_000_000_000L) timestamp.toDouble() else timestamp / 1000.0))
