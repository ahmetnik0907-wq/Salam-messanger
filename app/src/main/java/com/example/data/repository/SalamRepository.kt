package com.example.data.repository

import com.example.data.local.ChatDao
import com.example.data.local.ChatEntity
import com.example.data.local.MessageDao
import com.example.data.local.MessageEntity
import com.example.data.local.MessageStatus
import com.example.data.local.PeerDao
import com.example.data.local.PeerEntity
import com.example.data.local.SeenMessageDao
import com.example.data.local.SeenMessageEntity
import com.example.data.model.AvatarColors
import com.example.data.model.directChatId
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class SalamRepository(
    private val peerDao: PeerDao,
    private val chatDao: ChatDao,
    private val messageDao: MessageDao,
    private val seenMessageDao: SeenMessageDao
) {
    val allPeers: Flow<List<PeerEntity>> = peerDao.observeAllPeers()
    val directChats: Flow<List<ChatEntity>> = chatDao.observeDirectChats()
    val groupChats: Flow<List<ChatEntity>> = chatDao.observeGroupChats()

    fun observeChat(chatId: String): Flow<ChatEntity?> = chatDao.observeChat(chatId)

    fun observeMessages(chatId: String): Flow<List<MessageEntity>> =
        messageDao.observeMessagesForChat(chatId)

    suspend fun getChatById(chatId: String): ChatEntity? = chatDao.getChatById(chatId)

    suspend fun getPeerById(userId: String): PeerEntity? = peerDao.getPeerById(userId)

    suspend fun getPeerByEndpointId(endpointId: String): PeerEntity? =
        peerDao.getPeerByEndpointId(endpointId)

    suspend fun upsertPeer(peer: PeerEntity) {
        val existing = peerDao.getPeerById(peer.userId)
        val merged = if (existing != null) {
            peer.copy(
                displayName = peer.displayName.ifBlank { existing.displayName },
                avatarColorHex = peer.avatarColorHex
            )
        } else {
            peer
        }
        peerDao.upsertPeer(merged)
        chatDao.updatePeerChatMetadata(merged.userId, merged.displayName, merged.avatarColorHex)
    }

    suspend fun markEndpointDisconnected(endpointId: String) {
        peerDao.markEndpointDisconnected(endpointId)
    }

    suspend fun markAllPeersOffline() {
        peerDao.markAllOffline()
    }

    suspend fun ensureDirectChat(localUserId: String, peer: PeerEntity): ChatEntity {
        val chatId = directChatId(localUserId, peer.userId)
        val existing = chatDao.getChatById(chatId)
        if (existing != null) return existing
        val newChat = ChatEntity(
            chatId = chatId,
            title = peer.displayName,
            isGroup = false,
            peerUserId = peer.userId,
            avatarColorHex = peer.avatarColorHex,
            lastMessageText = "",
            lastMessageTime = System.currentTimeMillis(),
            unreadCount = 0
        )
        chatDao.upsertChat(newChat)
        return newChat
    }

    suspend fun createGroupChat(
        groupName: String,
        creatorId: String,
        creatorName: String,
        selectedMembers: List<PeerEntity>,
        groupColor: Long = AvatarColors.palette.random()
    ): ChatEntity {
        val groupId = "grp_${UUID.randomUUID()}"
        val allIds = (listOf(creatorId) + selectedMembers.map { it.userId }).distinct()
        val allNames = (listOf(creatorName) + selectedMembers.map { it.displayName }).distinct()
        val chat = ChatEntity(
            chatId = groupId,
            title = groupName.trim(),
            isGroup = true,
            groupId = groupId,
            peerUserId = null,
            avatarColorHex = groupColor,
            lastMessageText = "",
            lastMessageTime = System.currentTimeMillis(),
            unreadCount = 0,
            memberIdsCsv = allIds.joinToString(","),
            memberNamesCsv = allNames.joinToString(", ")
        )
        chatDao.upsertChat(chat)
        return chat
    }

    suspend fun upsertIncomingGroupChat(
        groupId: String,
        groupName: String,
        colorHex: Long,
        memberIds: List<String>,
        memberNames: List<String>
    ) {
        val existing = chatDao.getChatById(groupId)
        val merged = if (existing != null) {
            existing.copy(
                title = groupName.ifBlank { existing.title },
                memberIdsCsv = if (memberIds.isNotEmpty()) memberIds.joinToString(",") else existing.memberIdsCsv,
                memberNamesCsv = if (memberNames.isNotEmpty()) memberNames.joinToString(", ") else existing.memberNamesCsv
            )
        } else {
            ChatEntity(
                chatId = groupId,
                title = groupName,
                isGroup = true,
                groupId = groupId,
                avatarColorHex = colorHex,
                lastMessageText = "",
                lastMessageTime = System.currentTimeMillis(),
                unreadCount = 0,
                memberIdsCsv = memberIds.joinToString(","),
                memberNamesCsv = memberNames.joinToString(", ")
            )
        }
        chatDao.upsertChat(merged)
    }

    suspend fun saveOutgoingMessage(message: MessageEntity) {
        seenMessageDao.insertSeen(SeenMessageEntity(message.messageId))
        messageDao.insertMessage(message)
        chatDao.updateLastMessage(
            chatId = message.chatId,
            text = message.text,
            time = message.timestamp,
            increment = 0
        )
    }

    suspend fun saveIncomingMessage(message: MessageEntity, incrementUnread: Boolean) {
        messageDao.insertMessage(message)
        chatDao.updateLastMessage(
            chatId = message.chatId,
            text = message.text,
            time = message.timestamp,
            increment = if (incrementUnread) 1 else 0
        )
    }

    suspend fun clearUnread(chatId: String) {
        chatDao.clearUnread(chatId)
    }

    suspend fun updateMessageStatus(messageId: String, status: String) {
        val existing = messageDao.getMessageById(messageId) ?: return
        // Do not downgrade DELIVERED back to SENT or QUEUED
        if (existing.status == MessageStatus.DELIVERED) return
        if (existing.status == MessageStatus.SENT && status == MessageStatus.QUEUED) return
        messageDao.updateMessageStatus(messageId, status)
    }

    suspend fun getAllQueuedMessages(): List<MessageEntity> =
        messageDao.getAllQueuedMessages()

    suspend fun getQueuedMessagesForPeer(peerUserId: String): List<MessageEntity> =
        messageDao.getQueuedMessagesForPeer(peerUserId)

    suspend fun isMessageSeen(messageId: String): Boolean =
        seenMessageDao.exists(messageId)

    suspend fun markMessageSeen(messageId: String) {
        seenMessageDao.insertSeen(SeenMessageEntity(messageId))
    }

    suspend fun pruneOldSeenMessages(olderThanMs: Long = 24L * 60 * 60 * 1000) {
        seenMessageDao.pruneOlderThan(System.currentTimeMillis() - olderThanMs)
    }
}
