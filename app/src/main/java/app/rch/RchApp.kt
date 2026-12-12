package app.rch

import android.app.Application
import app.rch.data.Backend

class RchApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Backend.init(this)
        container = AppContainer(this)
        AppLocale.applyFirstRunDefault(this, container.settings)
    }
}
