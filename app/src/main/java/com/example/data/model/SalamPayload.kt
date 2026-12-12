package com.example.data.model

import org.json.JSONArray
import org.json.JSONObject

object PayloadType {
    const val TEXT = "TEXT"
    const val GROUP_TEXT = "GROUP_TEXT"
    const val GROUP_CREATE = "GROUP_CREATE"
    const val ACK = "ACK"
    const val PROFILE = "PROFILE"
}

data class SalamPayload(
    val type: String,
    val messageId: String,
    val senderId: String,
    val senderName: String,
    val chatId: String,
    val groupId: String? = null,
    val text: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val ttl: Int = 4,
    val recipientId: String? = null,
    val senderColor: Long = AvatarColors.DEFAULT_GREEN,
    val groupName: String? = null,
    val memberIds: List<String> = emptyList(),
    val memberNames: List<String> = emptyList(),
    val ackForMessageId: String? = null
) {
    fun toJsonString(): String {
        val json = JSONObject().apply {
            put("type", type)
            put("messageId", messageId)
            put("senderId", senderId)
            put("senderName", senderName)
            put("chatId", chatId)
            put("groupId", groupId ?: JSONObject.NULL)
            put("text", text)
            put("timestamp", timestamp)
            put("ttl", ttl)
            put("recipientId", recipientId ?: JSONObject.NULL)
            put("senderColor", senderColor)
            put("groupName", groupName ?: JSONObject.NULL)
            put("ackForMessageId", ackForMessageId ?: JSONObject.NULL)
            put("memberIds", JSONArray(memberIds))
            put("memberNames", JSONArray(memberNames))
        }
        return json.toString()
    }

    fun toBytes(): ByteArray = toJsonString().toByteArray(Charsets.UTF_8)

    fun withDecrementedTtl(): SalamPayload = copy(ttl = (ttl - 1).coerceAtLeast(0))

    companion object {
        fun fromBytes(bytes: ByteArray): SalamPayload? {
            return fromJsonString(bytes.toString(Charsets.UTF_8))
        }

        fun fromJsonString(raw: String): SalamPayload? {
            return try {
                val json = JSONObject(raw)
                val memberIdsJson = json.optJSONArray("memberIds")
                val memberIds = buildList {
                    if (memberIdsJson != null) {
                        for (i in 0 until memberIdsJson.length()) {
                            add(memberIdsJson.optString(i))
                        }
                    }
                }.filter { it.isNotBlank() }

                val memberNamesJson = json.optJSONArray("memberNames")
                val memberNames = buildList {
                    if (memberNamesJson != null) {
                        for (i in 0 until memberNamesJson.length()) {
                            add(memberNamesJson.optString(i))
                        }
                    }
                }.filter { it.isNotBlank() }

                SalamPayload(
                    type = json.optString("type", PayloadType.TEXT),
                    messageId = json.optString("messageId", ""),
                    senderId = json.optString("senderId", ""),
                    senderName = json.optString("senderName", ""),
                    chatId = json.optString("chatId", ""),
                    groupId = json.optString("groupId").takeIf { it.isNotBlank() && it != "null" },
                    text = json.optString("text", ""),
                    timestamp = json.optLong("timestamp", System.currentTimeMillis()),
                    ttl = json.optInt("ttl", 4),
                    recipientId = json.optString("recipientId").takeIf { it.isNotBlank() && it != "null" },
                    senderColor = json.optLong("senderColor", AvatarColors.DEFAULT_GREEN),
                    groupName = json.optString("groupName").takeIf { it.isNotBlank() && it != "null" },
                    memberIds = memberIds,
                    memberNames = memberNames,
                    ackForMessageId = json.optString("ackForMessageId").takeIf { it.isNotBlank() && it != "null" }
                ).takeIf { it.messageId.isNotBlank() && it.senderId.isNotBlank() }
            } catch (_: Exception) {
                null
            }
        }
    }
}

object AvatarColors {
    const val DEFAULT_GREEN = 0xFF16A34AL

    val palette: List<Long> = listOf(
        0xFF16A34AL, // Salam Green
        0xFF0D9488L, // Teal
        0xFF0284C7L, // Sky Blue
        0xFF4F46E5L, // Indigo
        0xFF9333EAL, // Violet
        0xFFE11D48L, // Rose
        0xFFEA580CL, // Warm Orange
        0xFFD97706L  // Amber Gold
    )
}

fun directChatId(userA: String, userB: String): String {
    return if (userA <= userB) "dm_${userA}_$userB" else "dm_${userB}_$userA"
}
