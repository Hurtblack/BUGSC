package com.euedrc.bugsc.blueprint

import android.os.SystemClock
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.euedrc.bugsc.MainActivity
import com.euedrc.bugsc.R
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BlueprintMissionRowsTest {
    @Test fun blueprintWithMissionLinksCanExpandAndOpenMissionDetails() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var blueprint: BlueprintDetailSheet
            scenario.onActivity { activity ->
                blueprint = BlueprintDetailSheet.newInstance("10-Series Greatsword Cannon")
                blueprint.showNow(activity.supportFragmentManager, "blueprint_detail")
            }
            waitForView(scenario) {
                (blueprint.view?.findViewById<LinearLayout>(R.id.container_missions)?.childCount ?: 0) > 0
            }
            scenario.onActivity {
                val rows = blueprint.requireView().findViewById<LinearLayout>(R.id.container_missions)
                val originalSize = rows.childCount
                val more = rows.getChildAt(originalSize - 1)
                assertNotNull(more.foreground)
                assertTrue(more.performClick())
                assertTrue(rows.childCount > originalSize)
                val firstMission = rows.getChildAt(0)
                assertNotNull(firstMission.foreground)
                assertTrue(firstMission.performClick())
            }
            waitForView(scenario) { activity ->
                val sheet = activity.supportFragmentManager.findFragmentByTag("mission_detail")
                val view = sheet?.view ?: return@waitForView false
                val content = view.findViewById<LinearLayout>(R.id.container_root)
                view.findViewById<TextView>(R.id.tv_mission_title).text.isNotBlank() &&
                    content.getChildAt(0) is LinearLayout
            }
        }
    }

    private fun waitForView(scenario: ActivityScenario<MainActivity>, ready: (MainActivity) -> Boolean) {
        // The first run may import the packaged mission catalog into Room.
        val deadline = SystemClock.elapsedRealtime() + 90_000
        while (SystemClock.elapsedRealtime() < deadline) {
            var loaded = false
            scenario.onActivity { loaded = ready(it) }
            if (loaded) return
            SystemClock.sleep(100)
        }
        throw AssertionError("Timed out waiting for blueprint or mission data")
    }
}
