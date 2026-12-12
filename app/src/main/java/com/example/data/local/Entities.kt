package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

object MessageStatus {
    const val QUEUED = "QUEUED"
    const val SENT = "SENT"
    const val DELIVERED = "DELIVERED"
}

@Entity(tableName = "peers")
data class PeerEntity(
    @PrimaryKey val userId: String,
    val displayName: String,
    val avatarColorHex: Long,
    val endpointId: String? = null,
    val isOnline: Boolean = false,
    val isNearby: Boolean = false,
    val lastSeenTimestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey val chatId: String,
    val title: String,
    val isGroup: Boolean,
    val groupId: String? = null,
    val peerUserId: String? = null,
    val avatarColorHex: Long,
    val lastMessageText: String = "",
    val lastMessageTime: Long = 0L,
    val unreadCount: Int = 0,
    val memberIdsCsv: String = "",
    val memberNamesCsv: String = ""
)

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val messageId: String,
    val chatId: String,
    val groupId: String? = null,
    val senderId: String,
    val senderName: String,
    val senderAvatarColor: Long,
    val text: String,
    val timestamp: Long,
    val isOutgoing: Boolean,
    val status: String,
    val targetUserId: String? = null,
    val ttl: Int = 4,
    val relayed: Boolean = false
)

@Entity(tableName = "seen_messages")
data class SeenMessageEntity(
    @PrimaryKey val messageId: String,
    val seenAt: Long = System.currentTimeMillis()
)
