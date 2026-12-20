package dev.deckpad

import android.app.Application
import dev.deckpad.data.library.LibraryRepository
import dev.deckpad.data.net.DeckConnection
import dev.deckpad.data.net.PairingClient
import dev.deckpad.data.store.ConfigCache
import dev.deckpad.data.store.IconCache
import dev.deckpad.data.store.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Hand-wired dependencies (small enough that a DI framework would only add weight). */
class AppContainer(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsStore(app)
    val cache = ConfigCache(app.filesDir)
    val icons = IconCache(app.filesDir)
    val connection = DeckConnection(scope, cache, icons)
    val library = LibraryRepository(scope, app.filesDir, app.cacheDir, connection)
    val pairing = PairingClient()
}

class DeckPadApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
