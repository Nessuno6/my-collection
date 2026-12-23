package com.nessuno6.mycollection

import android.app.Application
import com.nessuno6.mycollection.capture.OvernightAnalysisScheduler
import com.nessuno6.mycollection.data.CollectionDatabase
import com.nessuno6.mycollection.updater.GitHubUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MyCollectionApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        GitHubUpdater.ensureNotificationChannel(this)
        GitHubUpdater.scheduleDailyUpdateCheck(this)
        OvernightAnalysisScheduler.schedulePeriodic(this)
        appScope.launch {
            CollectionDatabase.getInstance(this@MyCollectionApp).purgeExpiredTrash(30)
        }
    }
}
