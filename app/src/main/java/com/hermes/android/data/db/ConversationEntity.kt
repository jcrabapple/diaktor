package com.hermes.android.data.db

/**
 * Lightweight compatibility projection of `:core:database` `SessionEntity` for the legacy v0
 * Compose screens until Wave 4 replaces the UI shell (`WAVE2_ANDROID_SPEC.md` §5.1).
 */
data class ConversationEntity(
    val id: Long = 0,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
)
