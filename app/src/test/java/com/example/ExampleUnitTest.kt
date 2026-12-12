package com.example

import com.example.data.model.AvatarColors
import com.example.data.model.PayloadType
import com.example.data.model.SalamPayload
import com.example.data.model.directChatId
import com.example.nearby.MeshRelayHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun directChatId_isDeterministicRegardlessOfOrder() {
        val id1 = directChatId("uuid-b", "uuid-a")
        val id2 = directChatId("uuid-a", "uuid-b")
        assertEquals(id1, id2)
        assertEquals("dm_uuid-a_uuid-b", id1)
    }

    @Test
    fun meshRelayHelper_encodesAndDecodesEndpointInfo() {
        val encoded = MeshRelayHelper.encodeEndpointInfo(
            userId = "user-123",
            avatarColorHex = AvatarColors.DEFAULT_GREEN,
            displayName = "Mergen | 9A"
        )
        val decoded = MeshRelayHelper.decodeEndpointInfo(encoded, "ep1")
        assertEquals("user-123", decoded.userId)
        assertEquals(AvatarColors.DEFAULT_GREEN, decoded.avatarColorHex)
        assertEquals("Mergen   9A", decoded.displayName)
    }

    @Test
    fun meshRelayHelper_decrementsTtlAndStopsAtOne() {
        val payload = SalamPayload(
            type = PayloadType.GROUP_TEXT,
            messageId = "msg-1",
            senderId = "u1",
            senderName = "Aýna",
            chatId = "grp_1",
            groupId = "grp_1",
            text = "Salam!",
            ttl = 2
        )
        val relayedOnce = MeshRelayHelper.prepareRelayPayload(payload)
        assertNotNull(relayedOnce)
        assertEquals(1, relayedOnce!!.ttl)

        val relayedTwice = MeshRelayHelper.prepareRelayPayload(relayedOnce)
        assertNull(relayedTwice)
    }

    @Test
    fun meshRelayHelper_connectionInitiationTieBreaker() {
        assertTrue(MeshRelayHelper.shouldInitiateConnection("aaa", "bbb"))
        assertFalse(MeshRelayHelper.shouldInitiateConnection("bbb", "aaa"))
    }
}
