package com.fearmikey.handyprinter

import android.app.Application
import com.fearmikey.handyprinter.data.PrinterStore
import com.fearmikey.handyprinter.printer.ConnectionManager
import com.fearmikey.handyprinter.service.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Manual dependency container: one store and one connection manager for the process. */
class AppContainer(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store = PrinterStore(app)
    val connections = ConnectionManager(store, appScope)
}

class HandyPrinterApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifications.createChannels(this)
    }
}

val android.content.Context.appContainer: AppContainer
    get() = (applicationContext as HandyPrinterApp).container
