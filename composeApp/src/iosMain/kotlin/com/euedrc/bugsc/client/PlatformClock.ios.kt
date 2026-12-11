package com.euedrc.bugsc.client

import platform.Foundation.NSDate
import platform.Foundation.NSTimeIntervalSince1970

actual fun currentEpochSeconds(): Long =
    (NSDate().timeIntervalSinceReferenceDate + NSTimeIntervalSince1970).toLong()
