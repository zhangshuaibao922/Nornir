package com.nornir.app

import android.app.Application
import android.content.Context
import com.nornir.app.data.local.EquipmentCatalogSeeder
import com.nornir.app.data.local.NornirDatabase
import com.nornir.app.data.prefs.ConfigStore
import com.nornir.app.domain.L10n
import com.nornir.app.domain.WorkoutTemplateSeeder
import com.nornir.app.system.AutoExpenseNotifier
import com.nornir.app.system.CalendarSyncManager
import com.nornir.app.system.HealthConnectManager
import com.nornir.app.system.NornirLogStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NornirApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: NornirDatabase
        private set
    lateinit var configStore: ConfigStore
        private set
    lateinit var autoExpenseNotifier: AutoExpenseNotifier
        private set
    lateinit var calendarSyncManager: CalendarSyncManager
        private set
    lateinit var healthConnectManager: HealthConnectManager
        private set

    override fun onCreate() {
        super.onCreate()
        L10n.init(this)
        NornirLogStore.init(this)
        database = NornirDatabase.build(this)
        configStore = ConfigStore(this)
        autoExpenseNotifier = AutoExpenseNotifier(this)
        calendarSyncManager = CalendarSyncManager(this, configStore)
        healthConnectManager = HealthConnectManager(this, configStore)

        autoExpenseNotifier.ensureChannel()

        appScope.launch {
            EquipmentCatalogSeeder.seedOrUpgradeIfNeeded(
                context = this@NornirApplication,
                equipmentDao = database.equipmentDao(),
                configStore = configStore
            )
            WorkoutTemplateSeeder.seedIfNeeded(
                templateDao = database.workoutTemplateDao(),
                configStore = configStore
            )
        }
    }

    companion object {
        fun from(context: Context): NornirApplication =
            context.applicationContext as NornirApplication
    }
}
