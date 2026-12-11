package com.euedrc.bugsc

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.euedrc.bugsc.ui.AndroidHudTheme
import com.euedrc.bugsc.client.BugExplorer
import com.euedrc.bugsc.data.BugRepository
import com.euedrc.bugsc.data.BugStore

/** Incremental bridge: the legacy destination remains available for all existing operations. */
class SharedBugFragment : Fragment() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        ComposeView(requireContext()).apply {
            id = R.id.shared_bug_compose
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val repository = remember { BugRepository(requireContext()) }
                val store = remember {
                    object : BugStore {
                        override fun bugs() = repository.getAllBugs()
                        override fun userBugs() = repository.getUserBugs()
                        override fun saveUserBugs(bugs: List<com.euedrc.bugsc.data.Bug>) = repository.saveUserBugs(bugs)
                        override fun favorites() = repository.getFavoriteIds().toSet()
                        override fun saveFavorites(ids: Set<String>) = repository.saveFavoriteIds(ids)
                    }
                }
                AndroidHudTheme {
                    Surface(Modifier.fillMaxSize()) {
                        BugExplorer(
                            store = store,
                            modifier = Modifier.padding(12.dp),
                            copyText = AndroidUserServices(requireContext())::copy,
                            backHandler = { enabled, onBack -> BackHandler(enabled, onBack) },
                            listActions = {
                                TextButton(onClick = { findNavController().navigate(R.id.LegacyBugListFragment) }) {
                                    Text("投稿 / 分享码 / Issue Council / 旧版页面")
                                }
                            },
                        )
                    }
                }
            }
        }
}
