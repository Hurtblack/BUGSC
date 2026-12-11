package com.euedrc.bugsc

import android.app.Activity
import android.app.Instrumentation.ActivityResult
import android.content.Intent
import android.content.IntentFilter
import android.os.PatternMatcher
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MoreToolsLinkTest {
    @Test fun selectingMoreToolsRequestsThePublicHomepage() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val homepage = IntentFilter(Intent.ACTION_VIEW).apply {
            addDataScheme("https")
            addDataAuthority("flowcld.xyz", null)
            addDataPath("/", PatternMatcher.PATTERN_LITERAL)
        }
        val monitor = instrumentation.addMonitor(homepage, ActivityResult(Activity.RESULT_OK, null), true)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    assertTrue(activity.findViewById<View>(R.id.card_coming).performClick())
                }
                assertEquals(1, monitor.hits)
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }
}
