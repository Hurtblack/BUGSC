package com.euedrc.bugsc

import android.os.SystemClock
import android.widget.EditText
import androidx.navigation.fragment.NavHostFragment
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MissionQueryListTest {
    @Test fun scrollAndSearchReachTheEndOfTheLocalCatalog() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val host = activity.supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
                host.navController.navigate(R.id.MissionQueryFragment)
            }
            lateinit var lastGuid: String
            lateinit var lastTitle: String
            var total = 0
            awaitList(scenario) { list, rows ->
                if (rows.itemCount < 100 || list.childCount < 2) return@awaitList false
                total = rows.itemCount
                val last = rows.currentList.last()
                lastGuid = last.guid
                lastTitle = last.displayTitle
                assertTrue(list.childCount < 40)
                list.scrollToPosition(total) // header occupies position zero
                true
            }
            awaitList(scenario) { list, _ ->
                if (list.findViewHolderForAdapterPosition(total) == null) return@awaitList false
                assertTrue(list.childCount < 40)
                list.scrollToPosition(0)
                true
            }
            awaitList(scenario) { list, _ ->
                val header = list.findViewHolderForAdapterPosition(0) ?: return@awaitList false
                header.itemView.findViewById<EditText>(R.id.et_search).setText(lastTitle)
                true
            }
            awaitList(scenario) { _, rows ->
                rows.itemCount in 1 until total && rows.currentList.any { it.guid == lastGuid }
            }
            scenario.onActivity { activity -> activity.findViewById<EditText>(R.id.et_search).setText("") }
            awaitList(scenario) { _, rows ->
                if (rows.itemCount != total) return@awaitList false
                assertEquals(lastGuid, rows.currentList.last().guid)
                true
            }
        }
    }

    private fun awaitList(scenario: ActivityScenario<MainActivity>, condition: (RecyclerView, MissionResultsAdapter) -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 90_000
        while (SystemClock.elapsedRealtime() < deadline) {
            var done = false
            scenario.onActivity { activity ->
                val list = activity.findViewById<RecyclerView>(R.id.mission_results) ?: return@onActivity
                val rows = (list.adapter as ConcatAdapter).adapters.last() as MissionResultsAdapter
                done = condition(list, rows)
            }
            if (done) return
            SystemClock.sleep(100)
        }
        throw AssertionError("Timed out waiting for the mission list")
    }
}
