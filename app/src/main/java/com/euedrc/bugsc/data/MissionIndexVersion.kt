package com.euedrc.bugsc.data

/** A failed transactional rebuild can retain nonempty old rows; their stamp still governs every read. */
internal fun <T> readMatchingMissionIndex(
    expectedSourceVersion: String,
    persistedSourceVersion: () -> String?,
    read: () -> T,
): T? = if (persistedSourceVersion() == expectedSourceVersion) read() else null
