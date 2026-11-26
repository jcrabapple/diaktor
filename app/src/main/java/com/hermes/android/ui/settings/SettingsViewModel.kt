package com.hermes.android.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hermes.android.data.api.HermesApi
import com.hermes.android.data.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    var settings by mutableStateOf(SettingsRepository.Settings("", "", "", true))
    var models by mutableStateOf<List<String>>(emptyList())
    var isLoading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var testStatus by mutableStateOf<String?>(null)
    var isSaving by mutableStateOf(false)
    var isLoggedIn by mutableStateOf(false)
    var isLoggingIn by mutableStateOf(false)
    var loginStatus by mutableStateOf<String?>(null)

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings = it }
        }
    }

    fun saveSettings(baseUrl: String, password: String, selectedModel: String) {
        viewModelScope.launch {
            isSaving = true
            settingsRepository.saveSettings(baseUrl, password, selectedModel, settings.isDarkTheme)
            // Invalidate cached API and login state when settings change
            isLoggedIn = false
            loginStatus = null
            isSaving = false
        }
    }

    fun toggleDarkTheme() {
        viewModelScope.launch {
            val newValue = !settings.isDarkTheme
            settings = settings.copy(isDarkTheme = newValue)
            settingsRepository.setDarkTheme(newValue)
        }
    }

    /**
     * Attempt to log in with the current password from settings.
     */
    fun login() {
        viewModelScope.launch {
            isLoggingIn = true
            loginStatus = null
            try {
                val api = HermesApi(settings.baseUrl, settings.password)
                val result = api.login()
                result.onSuccess {
                    isLoggedIn = true
                    loginStatus = "Logged in"
                }.onFailure {
                    isLoggedIn = false
                    loginStatus = "Login failed: ${it.message}"
                }
                api.close()
            } catch (e: Exception) {
                isLoggedIn = false
                loginStatus = "Login failed: ${e.message}"
            } finally {
                isLoggingIn = false
            }
        }
    }

    /**
     * Login with specific credentials (from the UI fields before saving).
     */
    fun loginWith(baseUrl: String, password: String) {
        viewModelScope.launch {
            isLoggingIn = true
            loginStatus = null
            try {
                val api = HermesApi(baseUrl, password)
                val result = api.login()
                result.onSuccess {
                    isLoggedIn = true
                    loginStatus = "Logged in"
                }.onFailure {
                    isLoggedIn = false
                    loginStatus = "Login failed: ${it.message}"
                }
                api.close()
            } catch (e: Exception) {
                isLoggedIn = false
                loginStatus = "Login failed: ${e.message}"
            } finally {
                isLoggingIn = false
            }
        }
    }

    fun fetchModels() {
        viewModelScope.launch {
            isLoading = true
            error = null
            try {
                val api = HermesApi(settings.baseUrl, settings.password)
                val result = api.getModels()
                result.onSuccess { models = it }.onFailure { error = it.message }
                api.close()
            } catch (e: Exception) {
                error = e.message
            } finally {
                isLoading = false
            }
        }
    }

    fun testConnection() {
        viewModelScope.launch {
            testStatus = null
            try {
                val api = HermesApi(settings.baseUrl, settings.password)
                val result = api.healthCheck()
                result.onSuccess { testStatus = "Connected: $it" }
                    .onFailure { testStatus = "Failed: ${it.message}" }
                api.close()
            } catch (e: Exception) {
                testStatus = "Failed: ${e.message}"
            }
        }
    }
}

class SettingsViewModelFactory(
    private val settingsRepository: SettingsRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(settingsRepository) as T
}
