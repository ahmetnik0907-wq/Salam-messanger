package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.MessageEntity
import com.example.data.local.MessageStatus
import com.example.data.local.PeerEntity
import com.example.data.local.SalamDatabase
import com.example.data.model.AvatarColors
import com.example.data.model.PayloadType
import com.example.data.model.SalamPayload
import com.example.data.repository.SalamRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: SalamDatabase
    private lateinit var repository: SalamRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SalamDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = SalamRepository(
            peerDao = db.peerDao(),
            chatDao = db.chatDao(),
            messageDao = db.messageDao(),
            seenMessageDao = db.seenMessageDao()
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun turkmenStringsAreConfigured() {
        assertEquals("Salam", context.getString(R.string.app_name))
        assertEquals("Söhbetler", context.getString(R.string.tab_chats))
        assertEquals("Toparlar", context.getString(R.string.tab_groups))
        assertEquals("Ýakyndaky adamlar", context.getString(R.string.nearby_people))
        assertEquals("Sazlamalar", context.getString(R.string.tab_settings))
    }

    @Test
    fun salamPayloadRoundTripJson() {
        val original = SalamPayload(
            type = PayloadType.GROUP_TEXT,
            messageId = "msg-42",
            senderId = "sender-1",
            senderName = "Aman",
            chatId = "grp_10",
            groupId = "grp_10",
            text = "Okuw haçan başlaýar?",
            timestamp = 1700000000000L,
            ttl = 4,
            groupName = "10-njy synp",
            memberIds = listOf("sender-1", "peer-2"),
            memberNames = listOf("Aman", "Selbi")
        )

        val decoded = SalamPayload.fromBytes(original.toBytes())
        assertNotNull(decoded)
        assertEquals(original.type, decoded!!.type)
        assertEquals(original.messageId, decoded.messageId)
        assertEquals(original.senderId, decoded.senderId)
        assertEquals(original.senderName, decoded.senderName)
        assertEquals(original.chatId, decoded.chatId)
        assertEquals(original.groupId, decoded.groupId)
        assertEquals(original.text, decoded.text)
        assertEquals(original.timestamp, decoded.timestamp)
        assertEquals(original.ttl, decoded.ttl)
        assertEquals(listOf("sender-1", "peer-2"), decoded.memberIds)
    }

    @Test
    fun offlineQueueAndDeduplicationWorkCorrectly() = runTest {
        val peer = PeerEntity(
            userId = "peer-99",
            displayName = "Läle",
            avatarColorHex = AvatarColors.DEFAULT_GREEN,
            isOnline = false
        )
        repository.upsertPeer(peer)
        val chat = repository.ensureDirectChat("me-1", peer)

        val queuedMsg = MessageEntity(
            messageId = "q-1",
            chatId = chat.chatId,
            senderId = "me-1",
            senderName = "Merdan",
            senderAvatarColor = AvatarColors.DEFAULT_GREEN,
            text = "Salam, ertir mekdepde görüşeris!",
            timestamp = 1000L,
            isOutgoing = true,
            status = MessageStatus.QUEUED,
            targetUserId = "peer-99"
        )
        repository.saveOutgoingMessage(queuedMsg)

        val queuedForPeer = repository.getQueuedMessagesForPeer("peer-99")
        assertEquals(1, queuedForPeer.size)
        assertEquals("q-1", queuedForPeer.first().messageId)

        repository.updateMessageStatus("q-1", MessageStatus.DELIVERED)
        // Ensure DELIVERED is not downgraded
        repository.updateMessageStatus("q-1", MessageStatus.SENT)
        assertEquals(MessageStatus.DELIVERED, db.messageDao().getMessageById("q-1")?.status)

        assertFalse(repository.isMessageSeen("mesh-101"))
        repository.markMessageSeen("mesh-101")
        assertTrue(repository.isMessageSeen("mesh-101"))
    }
}
