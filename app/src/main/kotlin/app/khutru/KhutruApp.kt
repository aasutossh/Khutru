package app.khutru

import android.app.Application
import app.khutru.settings.SettingsRepository

class KhutruApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Manual dependency container; keeps the build free of DI frameworks. */
class AppContainer(app: Application) {
    val settings = SettingsRepository(app)
}
