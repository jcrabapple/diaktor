package com.hermes.android.data.db

/**
 * Lightweight compatibility projection of `:core:database` `TimelineItemEntity` for the legacy v0
 * Compose screens until Wave 4 replaces the UI shell (`WAVE2_ANDROID_SPEC.md` §5.1).
 */
data class MessageEntity(
    val id: Long = 0,
    val conversationId: Long,
    val role: String,
    val content: String,
    val timestamp: Long,
)
