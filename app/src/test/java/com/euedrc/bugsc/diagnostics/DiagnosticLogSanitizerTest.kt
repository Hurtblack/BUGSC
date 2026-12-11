package com.euedrc.bugsc.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticLogSanitizerTest {

    @Test
    fun redactsCredentialsEmailsAndMultilineContent() {
        val clean = DiagnosticLogSanitizer.clean(
            "user=pilot@example.com token=abcd1234 password=hunter2\nAuthorization: Bearer secret.value"
        )

        assertFalse(clean.contains("pilot@example.com"))
        assertFalse(clean.contains("abcd1234"))
        assertFalse(clean.contains("hunter2"))
        assertFalse(clean.contains("secret.value"))
        assertFalse(clean.contains('\n'))
        assertTrue(clean.contains("[redacted-email]"))
    }

    @Test
    fun normalizesFieldNames() {
        assertTrue(DiagnosticLogSanitizer.cleanKey("HTTP status / code") == "http_status___code")
        assertTrue(DiagnosticLogSanitizer.cleanField("access_token", "raw-secret") == "[redacted]")
        assertTrue(DiagnosticLogSanitizer.cleanField("token_present", "true") == "true")
    }
}
