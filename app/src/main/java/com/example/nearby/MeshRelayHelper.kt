package com.example.nearby

import com.example.data.model.AvatarColors
import com.example.data.model.SalamPayload

data class EndpointMeta(
    val userId: String,
    val avatarColorHex: Long,
    val displayName: String
)

object MeshRelayHelper {
    private const val DELIMITER = "|"

    fun encodeEndpointInfo(userId: String, avatarColorHex: Long, displayName: String): String {
        val safeName = displayName.replace(DELIMITER, " ").trim().take(36)
        return "$userId$DELIMITER$avatarColorHex$DELIMITER$safeName"
    }

    fun decodeEndpointInfo(endpointName: String, fallbackId: String): EndpointMeta {
        val parts = endpointName.split(DELIMITER, limit = 3)
        return if (parts.size == 3 && parts[0].isNotBlank()) {
            val color = parts[1].toLongOrNull() ?: AvatarColors.DEFAULT_GREEN
            val name = parts[2].ifBlank { "Salam" }
            EndpointMeta(userId = parts[0], avatarColorHex = color, displayName = name)
        } else {
            EndpointMeta(
                userId = "peer_$fallbackId",
                avatarColorHex = AvatarColors.DEFAULT_GREEN,
                displayName = endpointName.ifBlank { "Salam" }
            )
        }
    }

    fun shouldInitiateConnection(localUserId: String, remoteUserId: String): Boolean {
        return localUserId < remoteUserId
    }

    fun prepareRelayPayload(payload: SalamPayload): SalamPayload? {
        if (payload.ttl <= 1) return null
        return payload.withDecrementedTtl()
    }
}
