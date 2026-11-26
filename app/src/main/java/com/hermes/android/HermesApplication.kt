package com.hermes.android

import android.app.Application
import android.content.ClipboardManager
import com.hermes.android.data.api.HermesApi
import com.hermes.android.data.repository.ConversationRepository
import com.hermes.android.data.repository.GatewaySessionCoordinator
import com.hermes.android.data.repository.SettingsRepository
import com.hermes.android.database.HermesDatabase
import com.hermes.android.database.HermesDatabaseStore
import com.hermes.android.security.AndroidKeystoreTokenStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class HermesApplication : Application() {

    val credentialStore by lazy { AndroidKeystoreTokenStore(this) }
    val database: HermesDatabase by lazy { HermesDatabase.getDatabase(this) }
    val databaseStore: HermesDatabaseStore by lazy { HermesDatabaseStore(database) }
    val gatewayCoordinator: GatewaySessionCoordinator by lazy {
        GatewaySessionCoordinator(databaseStore)
    }
    val conversationRepository: ConversationRepository by lazy {
        ConversationRepository(databaseStore)
    }
    val settingsRepository by lazy { SettingsRepository(this) }

    /** Cached clipboard manager for copy-to-clipboard in code blocks */
    val clipboardManager: ClipboardManager by lazy {
        getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
    }

    /** Lazily create HermesApi from saved settings — retained for v0 UI until Wave 4 */
    fun createApi(): HermesApi {
        val settings = runBlocking { settingsRepository.settings.first() }
        return HermesApi(settings.baseUrl, settings.password)
    }
}
