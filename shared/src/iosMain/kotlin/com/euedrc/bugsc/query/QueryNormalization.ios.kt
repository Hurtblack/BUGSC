@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package com.euedrc.bugsc.query

import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.precomposedStringWithCompatibilityMapping

internal actual fun normalizeQueryCompatibility(value: String): String =
    NSString.create(string = value).precomposedStringWithCompatibilityMapping
