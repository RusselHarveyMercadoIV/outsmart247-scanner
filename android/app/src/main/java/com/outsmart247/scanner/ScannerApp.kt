package com.outsmart247.scanner

import com.outsmart247.scanner.ui.common.Feedback
import android.app.Application
import com.outsmart247.scanner.data.CartStore
import com.outsmart247.scanner.data.OutboxRepository
import com.outsmart247.scanner.data.ProductRepository
import com.outsmart247.scanner.data.SettlementRepository
import com.outsmart247.scanner.data.SyncScheduler
import com.outsmart247.scanner.data.Updater
import com.outsmart247.scanner.data.local.AppDatabase
import com.outsmart247.scanner.data.remote.SheetApi
import com.outsmart247.scanner.data.settings.SettingsStore

/** Simple manual dependency container. */
class AppContainer(app: Application) {
    val settings = SettingsStore(app)
    val api = SheetApi()
    val db = AppDatabase.create(app)
    val sync = SyncScheduler(app)
    val products = ProductRepository(api, db, settings, onEnqueued = sync::uploadSoon)
    val updater = Updater(app)
    val outbox = OutboxRepository(api, db, settings, onEnqueued = sync::uploadSoon, onLinkChanged = sync::syncSoon)
    val settlement = SettlementRepository(api, settings, outbox)
    val cart = CartStore(app, outbox)
    val feedback = Feedback(app)
    val hardwareScanner = HardwareScanner()
}

class ScannerApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.sync.schedulePeriodic()
    }
}
