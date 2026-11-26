# Build Task: Hermes Android

You are building a native Android app called "Hermes Android" — a chat client for the Hermes AI Agent.

Also read PROJECT_SPEC.md for the specification.

## What to create

Create a complete, modern Android project using:
- Kotlin
- Jetpack Compose (Material 3)
- Gradle with Kotlin DSL (build.gradle.kts)
- Target SDK 35, min SDK 28

Implement ALL features from the spec:
1. Settings screen (URL, API key, model selection, test connection)
2. Chat screen with message bubbles, text input, and SSE streaming
3. Session history with Room persistence
4. Error handling with inline banners

## Libraries to use
- Ktor client (OkHttp engine, SSE/events)
- Kotlinx Serialization
- Room (with KSP)
- DataStore Preferences
- Compose Markdown renderer: use `com.github.jeziellago:compose-markdown:0.5.0` or similar stable library
- Navigation Compose for screen navigation

## File structure
Create these files under the project root (~/projects/hermes-android):

```
app/src/main/java/com/hermes/android/
  MainActivity.kt
  HermesApplication.kt
  data/api/HermesApi.kt
  data/api/Models.kt
  data/db/AppDatabase.kt
  data/db/ConversationDao.kt
  data/db/ConversationEntity.kt
  data/db/MessageEntity.kt
  data/repository/ConversationRepository.kt
  data/repository/SettingsRepository.kt
  ui/theme/Color.kt
  ui/theme/Theme.kt
  ui/theme/Type.kt
  ui/chat/ChatScreen.kt
  ui/chat/ChatViewModel.kt
  ui/settings/SettingsScreen.kt
  ui/settings/SettingsViewModel.kt
  ui/history/HistoryScreen.kt
  ui/history/HistoryViewModel.kt
  ui/components/MessageBubble.kt
  ui/components/LoadingIndicator.kt
app/src/main/res/values/colors.xml
app/src/main/res/values/strings.xml
app/src/main/res/values/themes.xml
app/src/main/AndroidManifest.xml
app/build.gradle.kts
build.gradle.kts
settings.gradle.kts
gradle.properties
gradle/wrapper/gradle-wrapper.properties
```

## Critical implementation notes

1. HermesApi.kt must:
   - Read baseUrl and apiKey from SettingsRepository
   - Provide suspend functions: getModels(), chatCompletionStream(messages, model, onChunk)
   - For SSE: POST to "${baseUrl.removeSuffix("/")}/chat/completions" with stream:true
   - Parse each SSE line starting with "data: ". If content == "[DONE]", stop.
   - Parse JSON chunk as: ChatCompletionChunk(id, object, choices: List<Choice>)
   - Choice has delta: ChatDelta(content: String?)
   - Also implement getModels() hitting "${baseUrl.removeSuffix("/")}/models"
   - Implement healthCheck() hitting baseUrl without /v1 (e.g., strip /v1 and hit /health)

2. Models.kt data classes:
   ```kotlin
   @Serializable
   data class ChatRequest(val model: String, val messages: List<Message>, val stream: Boolean = true)
   
   @Serializable
   data class Message(val role: String, val content: String)
   
   @Serializable
   data class ChatCompletionChunk(val id: String, val `object`: String, val choices: List<Choice>)
   
   @Serializable
   data class Choice(val delta: ChatDelta)
   
   @Serializable
   data class ChatDelta(val content: String?)
   
   @Serializable
   data class ModelsResponse(val data: List<ModelItem>)
   
   @Serializable
   data class ModelItem(val id: String)
   ```

3. Room entities:
   - ConversationEntity: id (Long, PK auto), title (String), createdAt (Long), updatedAt (Long)
   - MessageEntity: id (Long, PK auto), conversationId (Long, indexed), role (String), content (String), timestamp (Long)
   - ConversationDao: getAllConversations(), getConversationWithMessages(convId), insertConversation(), insertMessage(), deleteConversation(), updateConversationTitle()

4. SettingsRepository using DataStore:
   - Keys: BASE_URL, API_KEY, SELECTED_MODEL
   - Defaults: baseUrl="http://10.0.2.2:8642/v1", apiKey="", model="hermes-agent"

5. ChatViewModel:
   - State: messages (List<MessageEntity>), isLoading (Boolean), error (String?)
   - Send message: insert user message to Room, call api.chatCompletionStream with full message history, stream assistant response into a StringBuilder, insert final assistant message to Room
   - Load messages for current conversationId

6. UI:
   - Use Material 3 (androidx.compose.material3)
   - MessageBubble: different colors for user vs assistant, markdown rendering for assistant
   - ChatScreen: LazyColumn for messages, TextField at bottom, send button
   - SettingsScreen: OutlinedTextField for URL and API key, Dropdown for model, test connection button
   - HistoryScreen: LazyColumn of conversations, tap to open, swipe to delete (or trailing delete icon)
   - Navigation: Bottom bar or drawer with Chat, History, Settings

7. Dark theme support in Theme.kt using dynamic color or a custom dark palette.

8. Add internet permission to AndroidManifest.xml.

## Quality requirements
- Write production-quality Kotlin with proper coroutine usage (viewModelScope, Dispatchers.IO for DB)
- Use proper Compose state management (remember, collectAsState, etc.)
- Do not use experimental APIs unless necessary
- All files must be complete and compilable (conceptually)
- Do not leave TODOs or placeholders

Write all files now.
