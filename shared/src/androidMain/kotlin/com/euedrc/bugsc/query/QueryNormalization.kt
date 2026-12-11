package com.euedrc.bugsc.query

import java.text.Normalizer

internal actual fun normalizeQueryCompatibility(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
