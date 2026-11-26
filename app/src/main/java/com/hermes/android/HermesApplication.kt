package com.hermes.android

import android.app.Application
import android.content.ClipboardManager
import com.hermes.android.data.api.HermesApi
import com.hermes.android.data.db.AppDatabase
import com.hermes.android.data.repository.ConversationRepository
import com.hermes.android.data.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class HermesApplication : Application() {

    val database by lazy { AppDatabase.getDatabase(this) }
    val conversationRepository by lazy { ConversationRepository(database.conversationDao()) }
    val settingsRepository by lazy { SettingsRepository(this) }

    /** Cached clipboard manager for copy-to-clipboard in code blocks */
    val clipboardManager: ClipboardManager by lazy {
        getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
    }

    /** Lazily create HermesApi from saved settings — avoids recreating HttpClient per message */
    fun createApi(): HermesApi {
        val settings = runBlocking { settingsRepository.settings.first() }
        return HermesApi(settings.baseUrl, settings.password)
    }
}
