package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PeerDao {
    @Query("SELECT * FROM peers ORDER BY isOnline DESC, isNearby DESC, lastSeenTimestamp DESC")
    fun observeAllPeers(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE userId = :userId LIMIT 1")
    suspend fun getPeerById(userId: String): PeerEntity?

    @Query("SELECT * FROM peers WHERE endpointId = :endpointId LIMIT 1")
    suspend fun getPeerByEndpointId(endpointId: String): PeerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPeer(peer: PeerEntity)

    @Query("UPDATE peers SET isOnline = 0, isNearby = 0, endpointId = NULL WHERE endpointId = :endpointId")
    suspend fun markEndpointDisconnected(endpointId: String)

    @Query("UPDATE peers SET isOnline = 0, isNearby = 0, endpointId = NULL")
    suspend fun markAllOffline()
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats WHERE isGroup = 0 ORDER BY lastMessageTime DESC")
    fun observeDirectChats(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE isGroup = 1 ORDER BY lastMessageTime DESC")
    fun observeGroupChats(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE chatId = :chatId LIMIT 1")
    fun observeChat(chatId: String): Flow<ChatEntity?>

    @Query("SELECT * FROM chats WHERE chatId = :chatId LIMIT 1")
    suspend fun getChatById(chatId: String): ChatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChat(chat: ChatEntity)

    @Query(
        "UPDATE chats SET lastMessageText = :text, lastMessageTime = :time, unreadCount = unreadCount + :increment WHERE chatId = :chatId"
    )
    suspend fun updateLastMessage(chatId: String, text: String, time: Long, increment: Int)

    @Query("UPDATE chats SET unreadCount = 0 WHERE chatId = :chatId")
    suspend fun clearUnread(chatId: String)

    @Query("UPDATE chats SET title = :title, avatarColorHex = :color WHERE peerUserId = :peerUserId AND isGroup = 0")
    suspend fun updatePeerChatMetadata(peerUserId: String, title: String, color: Long)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY timestamp ASC")
    fun observeMessagesForChat(chatId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE isOutgoing = 1 AND status = 'QUEUED' ORDER BY timestamp ASC")
    suspend fun getAllQueuedMessages(): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE isOutgoing = 1 AND status = 'QUEUED' AND targetUserId = :targetUserId ORDER BY timestamp ASC")
    suspend fun getQueuedMessagesForPeer(targetUserId: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(message: MessageEntity)

    @Query("UPDATE messages SET status = :status WHERE messageId = :messageId")
    suspend fun updateMessageStatus(messageId: String, status: String)

    @Query("SELECT * FROM messages WHERE messageId = :messageId LIMIT 1")
    suspend fun getMessageById(messageId: String): MessageEntity?
}

@Dao
interface SeenMessageDao {
    @Query("SELECT EXISTS(SELECT 1 FROM seen_messages WHERE messageId = :messageId)")
    suspend fun exists(messageId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSeen(seen: SeenMessageEntity)

    @Query("DELETE FROM seen_messages WHERE seenAt < :cutoff")
    suspend fun pruneOlderThan(cutoff: Long)
}
