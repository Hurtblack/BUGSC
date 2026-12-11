package com.euedrc.bugsc

import android.app.Application
import com.euedrc.bugsc.blueprint.BlueprintDataRepository
import com.euedrc.bugsc.data.DistributionServices
import com.euedrc.bugsc.shipfit.ShipQueryRepositoryProvider
import com.euedrc.bugsc.shipfit.ShipFitDataRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class BugApplication : Application() {
    private val catalogScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        DistributionServices.install(this)
        catalogScope.launch {
            runCatching { ShipQueryRepositoryProvider.get(this@BugApplication) }
            runCatching { ShipFitDataRepository(this@BugApplication).loadComponents() }
            val blueprints = BlueprintDataRepository(this@BugApplication)
            runCatching { blueprints.loadScCraftIndex() }
            runCatching { blueprints.loadAllMissions() }
        }
    }
}
