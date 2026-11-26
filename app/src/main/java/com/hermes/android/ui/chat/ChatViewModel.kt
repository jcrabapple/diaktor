package com.hermes.android.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.hermes.android.data.api.HermesApi
import com.hermes.android.data.api.Message
import com.hermes.android.data.api.ToolProgress
import com.hermes.android.data.db.MessageEntity
import com.hermes.android.data.repository.ConversationRepository
import com.hermes.android.data.repository.SettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ChatViewModel(
    private val repository: ConversationRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    var messages by mutableStateOf<List<MessageEntity>>(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var currentConversationId by mutableStateOf<Long?>(null)
        private set
    var toolProgress by mutableStateOf<List<ToolProgress>>(emptyList())
        private set
    var isGenerating by mutableStateOf(false)
        private set
    var streamingContent by mutableStateOf("")
        private set

    private var api: HermesApi? = null
    private var generationJob: Job? = null

    private suspend fun getApi(): HermesApi {
        val existing = api
        if (existing != null) return existing
        val settings = settingsRepository.settings.first()
        return HermesApi(settings.baseUrl, settings.password).also { api = it }
    }

    fun loadConversation(conversationId: Long) {
        currentConversationId = conversationId
        viewModelScope.launch {
            repository.getMessages(conversationId).collect { messages = it }
        }
    }

    fun startNewConversation() {
        generationJob?.cancel()
        currentConversationId = null
        messages = emptyList()
        error = null
        toolProgress = emptyList()
        streamingContent = ""
        isGenerating = false
        isLoading = false
    }

    fun sendMessage(text: String) {
        if (text.isBlank() || isGenerating) return

        generationJob = viewModelScope.launch {
            try {
                error = null
                toolProgress = emptyList()
                streamingContent = ""
                isGenerating = true

                if (currentConversationId == null) {
                    currentConversationId = repository.createConversation(generateTitle(text))
                }
                val convId = currentConversationId!!

                // Add user message to DB and reload
                repository.addMessage(convId, "user", text)
                messages = repository.getMessagesList(convId)

                isLoading = true
                val api = getApi()
                val settings = settingsRepository.settings.first()

                // Ensure we're authenticated (cookie-based session)
                android.util.Log.d("HermesChat", "Logging in to ${settings.baseUrl}...")
                val authResult = api.login()
                if (authResult.isFailure) {
                    android.util.Log.e("HermesChat", "Login failed: ${authResult.exceptionOrNull()?.message}")
                    throw Exception("Login failed: ${authResult.exceptionOrNull()?.message}")
                }
                android.util.Log.d("HermesChat", "Login OK, sending chat request with model=${settings.selectedModel}")

                // Build message history for API
                val history = messages
                    .filter { it.content.isNotBlank() }
                    .map { Message(role = it.role, content = it.content) }

                val responseBuilder = StringBuilder()
                var hasContent = false

                // This now SUSPENDS until streaming is complete
                api.chatCompletionStream(
                    messages = history,
                    model = settings.selectedModel,
                    onChunk = { chunk ->
                        responseBuilder.append(chunk)
                        hasContent = true
                        streamingContent = responseBuilder.toString()
                        // Update UI: replace any existing streaming message, or append
                        val baseMessages = messages.filter { it.id != Long.MAX_VALUE }
                        messages = baseMessages + MessageEntity(
                            id = Long.MAX_VALUE,
                            conversationId = convId,
                            role = "assistant",
                            content = responseBuilder.toString(),
                            timestamp = System.currentTimeMillis()
                        )
                    },
                    onToolProgress = { progress ->
                        val current = toolProgress.toMutableList()
                        when (progress.status) {
                            "running" -> {
                                val idx = current.indexOfFirst { it.toolCallId == progress.toolCallId }
                                if (idx >= 0) current[idx] = progress else current.add(progress)
                            }
                            "completed" -> {
                                val idx = current.indexOfFirst { it.toolCallId == progress.toolCallId }
                                if (idx >= 0) current[idx] = current[idx].copy(status = "completed")
                                else current.add(progress.copy(status = "completed"))
                            }
                            else -> {
                                val idx = current.indexOfFirst { it.toolCallId == progress.toolCallId }
                                if (idx >= 0) current[idx] = progress else current.add(progress)
                            }
                        }
                        toolProgress = current
                    }
                )

                // Streaming is now complete — persist the response
                if (hasContent && responseBuilder.isNotEmpty()) {
                    repository.addMessage(convId, "assistant", responseBuilder.toString())
                    repository.renameConversation(convId, text.take(50))
                }
                // Reload from DB to get proper IDs
                messages = repository.getMessagesList(convId)

            } catch (e: kotlinx.coroutines.CancellationException) {
                // Save partial content if we have any
                if (streamingContent.isNotBlank() && currentConversationId != null) {
                    val convId = currentConversationId!!
                    messages = messages.filter { it.id != Long.MAX_VALUE }
                    repository.addMessage(convId, "assistant", streamingContent)
                    messages = repository.getMessagesList(convId)
                }
                throw e // Re-throw to let coroutine handle cancellation properly
            } catch (e: java.net.SocketTimeoutException) {
                android.util.Log.e("HermesChat", "Timeout", e)
                error = "Connection timed out. Check your network or API URL."
            } catch (e: java.net.ConnectException) {
                android.util.Log.e("HermesChat", "Connect error", e)
                error = "Cannot connect to server. Check your API URL in Settings."
            } catch (e: Exception) {
                android.util.Log.e("HermesChat", "Chat error", e)
                val msg = e.message ?: "Unknown error"
                if (!msg.contains("cancelled", ignoreCase = true) &&
                    !msg.contains("canceled", ignoreCase = true) &&
                    !msg.contains("ClosedChannel", ignoreCase = true) &&
                    !msg.contains("Job was cancelled", ignoreCase = true)
                ) {
                    error = msg
                }
            } finally {
                isGenerating = false
                isLoading = false
                streamingContent = ""
                if (toolProgress.any { it.status == "completed" }) {
                    delay(1500)
                    toolProgress = emptyList()
                }
            }
        }
    }

    fun stopGeneration() {
        generationJob?.cancel()
        generationJob = null
        isGenerating = false
        isLoading = false
        streamingContent = ""
        toolProgress = emptyList()
    }

    private fun generateTitle(text: String): String {
        val cleaned = text.trim().replace("\n", " ").take(50)
        return if (cleaned.length >= 50) "$cleaned..." else cleaned
    }

    fun clearError() {
        error = null
    }

    fun clearToolProgress() {
        toolProgress = emptyList()
    }

    override fun onCleared() {
        super.onCleared()
        generationJob?.cancel()
        api?.close()
    }
}

class ChatViewModelFactory(
    private val repository: ConversationRepository,
    private val settingsRepository: SettingsRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return ChatViewModel(repository, settingsRepository) as T
    }
}
