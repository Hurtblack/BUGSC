package com.euedrc.bugsc

import android.os.SystemClock
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.navigation.findNavController
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.euedrc.bugsc.data.AppServices
import com.euedrc.bugsc.data.DisabledShipOnlineDataSource
import com.google.android.material.chip.ChipGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShipLookupEntryTest {
    @Test fun searchFamilySelectVariantAndFindExplicitOnlineAction() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.findNavController(R.id.nav_host_fragment).navigate(R.id.ShipFitFragment) }
            await(scenario) { it.findViewById<EditText>(R.id.et_ship_id)?.isEnabled == true }
            val available = AppServices.shipOnline !== DisabledShipOnlineDataSource
            scenario.onActivity { activity ->
                val input = activity.findViewById<EditText>(R.id.et_ship_id)
                input.setText("unlikely-model-000000")
                assertEquals(available, activity.findViewById<View>(R.id.search_online).isShown)
                input.setText("600i")
                input.clearFocus()
                val matches = activity.findViewById<ChipGroup>(R.id.ship_matches)
                assertTrue(matches.childCount >= 2)
                assertTrue(matches.getChildAt(0).performClick())
            }
            await(scenario) { it.findViewById<View>(R.id.ship_detail_content).isShown }
            scenario.onActivity { activity ->
                assertEquals("本地数据", activity.findViewById<TextView>(R.id.tv_ship_source).text.toString())
                assertEquals(available, activity.findViewById<View>(R.id.refresh_ship).isShown)
            }
        }
    }

    private fun await(scenario: ActivityScenario<MainActivity>, ready: (MainActivity) -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 20000
        while (SystemClock.elapsedRealtime() < deadline) {
            var done = false
            scenario.onActivity { done = ready(it) }
            if (done) return
            SystemClock.sleep(100)
        }
        error("Ship lookup did not reach the expected state")
    }
}
