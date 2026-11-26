package com.hermes.android.data.repository

import com.hermes.android.data.db.ConversationDao
import com.hermes.android.data.db.ConversationEntity
import com.hermes.android.data.db.MessageEntity
import kotlinx.coroutines.flow.Flow

class ConversationRepository(private val dao: ConversationDao) {

    val conversations: Flow<List<ConversationEntity>> = dao.getAllConversations()

    fun getMessages(conversationId: Long): Flow<List<MessageEntity>> =
        dao.getMessagesForConversation(conversationId)

    suspend fun getMessagesList(conversationId: Long): List<MessageEntity> =
        dao.getMessagesList(conversationId)

    suspend fun createConversation(title: String): Long {
        val conv = ConversationEntity(
            title = title,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        return dao.insertConversation(conv)
    }

    suspend fun addMessage(conversationId: Long, role: String, content: String): Long {
        val msg = MessageEntity(
            conversationId = conversationId,
            role = role,
            content = content,
            timestamp = System.currentTimeMillis()
        )
        val id = dao.insertMessage(msg)
        dao.touchConversation(conversationId, System.currentTimeMillis())
        return id
    }

    suspend fun renameConversation(id: Long, title: String) {
        dao.renameConversation(id, title, System.currentTimeMillis())
    }

    suspend fun deleteConversation(conversationId: Long) {
        dao.deleteMessagesForConversation(conversationId)
        dao.deleteConversation(conversationId)
    }
}
