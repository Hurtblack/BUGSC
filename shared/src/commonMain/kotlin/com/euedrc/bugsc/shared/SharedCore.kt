package com.euedrc.bugsc.shared

/**
 * Marker for code shared by Android and iOS.
 *
 * The module deliberately contains no UI or platform APIs. Existing domain code
 * can move here without changing its package name, so Android call sites remain
 * source-compatible while iOS consume the same implementation.
 */
object SharedCore {
    const val schemaVersion: Int = 1
}
