# Hermes Android — Native Android Client for Hermes Agent

## Overview
A native Android chat app that connects to a self-hosted Hermes Agent instance via its OpenAI-compatible API gateway.

## Target API
- OpenAI-compatible chat completions API (`/v1/chat/completions`)
- Hermes gateway default: `http://HOST:8642/v1`
- Authentication: Bearer token via `API_SERVER_KEY`
- Streaming via SSE (`stream: true`)

## Tech Stack
- Kotlin
- Jetpack Compose (Material 3)
- Ktor Client (with OkHttp engine + SSE support)
- Kotlinx Serialization
- Compose Markdown (or similar) for rendering assistant messages
- DataStore for persisting settings

## Core Features
1. **Settings Screen**
   - Base URL input (default suggestion: `http://10.0.2.2:8642/v1` for emulator, or custom)
   - API Key input (obscured, toggle visibility)
   - Model selection dropdown populated from `/v1/models`
   - "Test Connection" button that hits `/health` or `/v1/models`

2. **Chat Screen**
   - Message list (user bubbles right, assistant left)
   - Text input with send button
   - Streaming response display (text appears incrementally)
   - Tool execution indicators (parse `[tool: ...]` or similar markers if present in stream; otherwise just stream text)
   - Markdown rendering for assistant messages
   - Copy message action
   - New chat / clear conversation

3. **Session History**
   - Simple list of past conversations (stored locally in Room or DataStore JSON)
   - Tap to resume, swipe to delete
   - Conversation title auto-generated from first user message

4. **Error Handling**
   - Network errors shown as inline banners
   - Invalid API key / connection failure messages
   - Retry failed message

## API Contract
```
POST /v1/chat/completions
Headers: Authorization: Bearer <API_SERVER_KEY>
Body: {
  "model": "hermes-agent",
  "messages": [{"role":"user","content":"..."}],
  "stream": true
}
```
Response: SSE stream of JSON chunks, each containing `choices[0].delta.content`.

## Architecture
- MVVM pattern
- `HermesApi` class wrapping Ktor client
- `ChatViewModel` managing conversation state and streaming
- `SettingsViewModel` for preferences
- `ConversationRepository` for local persistence

## UI/UX Notes
- Dark theme by default (respects system setting)
- Monospace font for code blocks in markdown
- Indeterminate progress indicator while assistant is "thinking" / streaming
- Status bar showing connection state (connected / disconnected)

## Out of Scope (for v1)
- Voice input/output
- Image generation or vision
- Multiple profiles
- Push notifications
- File attachments
