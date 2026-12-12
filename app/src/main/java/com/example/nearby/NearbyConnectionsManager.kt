package com.example.nearby

import android.content.Context
import android.util.Log
import com.example.data.local.ChatEntity
import com.example.data.local.MessageEntity
import com.example.data.local.MessageStatus
import com.example.data.local.PeerEntity
import com.example.data.model.AvatarColors
import com.example.data.model.PayloadType
import com.example.data.model.SalamPayload
import com.example.data.model.directChatId
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.preferences.UserProfile
import com.example.data.repository.SalamRepository
import com.example.util.PermissionHelper
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class NearbyStatus {
    IDLE,
    SEARCHING,
    CONNECTED
}

class NearbyConnectionsManager(
    private val context: Context,
    private val repository: SalamRepository,
    private val preferencesRepository: UserPreferencesRepository
) {
    companion object {
        private const val TAG = "SalamNearby"
        private const val SERVICE_ID = "com.aistudio.salam.nearby.MESH_V1"
        private const val DEFAULT_TTL = 4
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectionsClient: ConnectionsClient by lazy { Nearby.getConnectionsClient(context) }

    // endpointId -> remote userId
    private val connectedEndpoints = ConcurrentHashMap<String, String>()
    // endpointId -> discovered EndpointMeta
    private val discoveredMeta = ConcurrentHashMap<String, EndpointMeta>()
    // endpoints currently in connection handshake
    private val pendingConnections = ConcurrentHashMap.newKeySet<String>()

    private val _status = MutableStateFlow(NearbyStatus.IDLE)
    val status: StateFlow<NearbyStatus> = _status.asStateFlow()

    private val _connectedCount = MutableStateFlow(0)
    val connectedCount: StateFlow<Int> = _connectedCount.asStateFlow()

    private val _activeChatId = MutableStateFlow<String?>(null)
    val activeChatId: StateFlow<String?> = _activeChatId.asStateFlow()

    private var isAdvertising = false
    private var isDiscovering = false
    private var currentProfile: UserProfile? = null

    fun setActiveChat(chatId: String?) {
        _activeChatId.value = chatId
        if (chatId != null) {
            scope.launch {
                repository.clearUnread(chatId)
            }
        }
    }

    fun startNearby(profile: UserProfile) {
        if (!profile.isOnboarded || profile.userName.isBlank()) return
        if (!PermissionHelper.hasCoreNearbyPermissions(context)) return

        currentProfile = profile
        startAdvertising(profile)
        startDiscovery()
        updateOverallStatus()
    }

    fun restartNearby() {
        scope.launch {
            val profile = preferencesRepository.userProfileFlow.first()
            if (!profile.isOnboarded || !PermissionHelper.hasCoreNearbyPermissions(context)) return@launch
            stopAdvertisingAndDiscovery()
            delay(300)
            startNearby(profile)
        }
    }

    fun updateLocalProfile(profile: UserProfile) {
        val previousName = currentProfile?.userName
        val previousColor = currentProfile?.avatarColorHex
        currentProfile = profile
        if (isAdvertising && (previousName != profile.userName || previousColor != profile.avatarColorHex)) {
            connectionsClient.stopAdvertising()
            isAdvertising = false
            startAdvertising(profile)
            broadcastProfileUpdate(profile)
        }
    }

    fun stopNearby() {
        stopAdvertisingAndDiscovery()
        connectionsClient.stopAllEndpoints()
        connectedEndpoints.clear()
        discoveredMeta.clear()
        pendingConnections.clear()
        _connectedCount.value = 0
        _status.value = NearbyStatus.IDLE
        scope.launch {
            repository.markAllPeersOffline()
        }
    }

    private fun stopAdvertisingAndDiscovery() {
        if (isAdvertising) {
            connectionsClient.stopAdvertising()
            isAdvertising = false
        }
        if (isDiscovering) {
            connectionsClient.stopDiscovery()
            isDiscovering = false
        }
    }

    private fun startAdvertising(profile: UserProfile) {
        if (isAdvertising) return
        val endpointName = MeshRelayHelper.encodeEndpointInfo(
            userId = profile.userId,
            avatarColorHex = profile.avatarColorHex,
            displayName = profile.userName
        )
        val options = AdvertisingOptions.Builder()
            .setStrategy(Strategy.P2P_CLUSTER)
            .build()

        connectionsClient.startAdvertising(
            endpointName,
            SERVICE_ID,
            connectionLifecycleCallback,
            options
        ).addOnSuccessListener {
            isAdvertising = true
            updateOverallStatus()
            Log.d(TAG, "Advertising started as $endpointName")
        }.addOnFailureListener { e ->
            Log.w(TAG, "Advertising failed: ${e.message}")
            isAdvertising = false
            updateOverallStatus()
        }
    }

    private fun startDiscovery() {
        if (isDiscovering) return
        val options = DiscoveryOptions.Builder()
            .setStrategy(Strategy.P2P_CLUSTER)
            .build()

        connectionsClient.startDiscovery(
            SERVICE_ID,
            endpointDiscoveryCallback,
            options
        ).addOnSuccessListener {
            isDiscovering = true
            updateOverallStatus()
            Log.d(TAG, "Discovery started")
        }.addOnFailureListener { e ->
            Log.w(TAG, "Discovery failed: ${e.message}")
            isDiscovering = false
            updateOverallStatus()
        }
    }

    private val endpointDiscoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val meta = MeshRelayHelper.decodeEndpointInfo(info.endpointName, endpointId)
            val localId = currentProfile?.userId ?: return
            if (meta.userId == localId) return

            discoveredMeta[endpointId] = meta
            scope.launch {
                val existing = repository.getPeerById(meta.userId)
                repository.upsertPeer(
                    PeerEntity(
                        userId = meta.userId,
                        displayName = meta.displayName,
                        avatarColorHex = meta.avatarColorHex,
                        endpointId = endpointId,
                        isOnline = existing?.isOnline == true && connectedEndpoints.containsKey(endpointId),
                        isNearby = true,
                        lastSeenTimestamp = System.currentTimeMillis()
                    )
                )
            }

            if (!connectedEndpoints.containsKey(endpointId) && !pendingConnections.contains(endpointId)) {
                if (MeshRelayHelper.shouldInitiateConnection(localId, meta.userId)) {
                    initiateConnection(endpointId)
                } else {
                    // Fallback if the peer did not initiate within 2 seconds
                    scope.launch {
                        delay(2000)
                        if (!connectedEndpoints.containsKey(endpointId) &&
                            !pendingConnections.contains(endpointId) &&
                            discoveredMeta.containsKey(endpointId)
                        ) {
                            initiateConnection(endpointId)
                        }
                    }
                }
            }
        }

        override fun onEndpointLost(endpointId: String) {
            discoveredMeta.remove(endpointId)
            if (!connectedEndpoints.containsKey(endpointId)) {
                scope.launch {
                    repository.markEndpointDisconnected(endpointId)
                }
            }
        }
    }

    private fun initiateConnection(endpointId: String) {
        val profile = currentProfile ?: return
        if (pendingConnections.contains(endpointId) || connectedEndpoints.containsKey(endpointId)) return
        pendingConnections.add(endpointId)

        val localInfo = MeshRelayHelper.encodeEndpointInfo(
            userId = profile.userId,
            avatarColorHex = profile.avatarColorHex,
            displayName = profile.userName
        )

        connectionsClient.requestConnection(localInfo, endpointId, connectionLifecycleCallback)
            .addOnFailureListener { e ->
                pendingConnections.remove(endpointId)
                Log.w(TAG, "requestConnection failed for $endpointId: ${e.message}")
            }
    }

    private val connectionLifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, connectionInfo: ConnectionInfo) {
            val meta = MeshRelayHelper.decodeEndpointInfo(connectionInfo.endpointName, endpointId)
            discoveredMeta[endpointId] = meta
            pendingConnections.add(endpointId)

            connectionsClient.acceptConnection(endpointId, payloadCallback)
                .addOnFailureListener { e ->
                    pendingConnections.remove(endpointId)
                    Log.w(TAG, "acceptConnection failed: ${e.message}")
                }
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            pendingConnections.remove(endpointId)
            if (result.status.statusCode == ConnectionsStatusCodes.STATUS_OK) {
                val meta = discoveredMeta[endpointId]
                val peerUserId = meta?.userId ?: "peer_$endpointId"
                connectedEndpoints[endpointId] = peerUserId
                _connectedCount.value = connectedEndpoints.size
                updateOverallStatus()

                scope.launch {
                    repository.upsertPeer(
                        PeerEntity(
                            userId = peerUserId,
                            displayName = meta?.displayName ?: "Salam",
                            avatarColorHex = meta?.avatarColorHex ?: AvatarColors.DEFAULT_GREEN,
                            endpointId = endpointId,
                            isOnline = true,
                            isNearby = true,
                            lastSeenTimestamp = System.currentTimeMillis()
                        )
                    )
                    currentProfile?.let { sendProfilePayload(endpointId, it) }
                    flushQueuedMessages(peerUserId, endpointId)
                }
            } else {
                Log.w(TAG, "Connection rejected/failed: ${result.status.statusCode}")
            }
        }

        override fun onDisconnected(endpointId: String) {
            pendingConnections.remove(endpointId)
            connectedEndpoints.remove(endpointId)
            _connectedCount.value = connectedEndpoints.size
            updateOverallStatus()

            scope.launch {
                repository.markEndpointDisconnected(endpointId)
            }
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            val parsed = SalamPayload.fromBytes(bytes) ?: return
            scope.launch {
                handleIncomingPayload(endpointId, parsed)
            }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            // Byte payloads arrive in a single transfer
        }
    }

    private suspend fun handleIncomingPayload(fromEndpointId: String, payload: SalamPayload) {
        val profile = currentProfile ?: preferencesRepository.getOrCreateUserProfile()

        // Ignore packets originally sent by us
        if (payload.senderId == profile.userId && payload.type != PayloadType.ACK) {
            return
        }

        if (payload.type == PayloadType.PROFILE) {
            connectedEndpoints[fromEndpointId] = payload.senderId
            repository.upsertPeer(
                PeerEntity(
                    userId = payload.senderId,
                    displayName = payload.senderName,
                    avatarColorHex = payload.senderColor,
                    endpointId = fromEndpointId,
                    isOnline = true,
                    isNearby = true,
                    lastSeenTimestamp = System.currentTimeMillis()
                )
            )
            flushQueuedMessages(payload.senderId, fromEndpointId)
            return
        }

        // Mesh deduplication check
        if (repository.isMessageSeen(payload.messageId)) {
            return
        }
        repository.markMessageSeen(payload.messageId)

        when (payload.type) {
            PayloadType.ACK -> {
                if (payload.recipientId == profile.userId && !payload.ackForMessageId.isNullOrBlank()) {
                    repository.updateMessageStatus(payload.ackForMessageId, MessageStatus.DELIVERED)
                } else {
                    relayToOtherPeers(fromEndpointId, payload)
                }
            }

            PayloadType.TEXT -> {
                if (payload.recipientId == profile.userId) {
                    val chatId = directChatId(profile.userId, payload.senderId)
                    val existingChat = repository.getChatById(chatId)
                    if (existingChat == null) {
                        repository.upsertPeer(
                            PeerEntity(
                                userId = payload.senderId,
                                displayName = payload.senderName,
                                avatarColorHex = payload.senderColor,
                                endpointId = fromEndpointId,
                                isOnline = connectedEndpoints.containsKey(fromEndpointId),
                                isNearby = true,
                                lastSeenTimestamp = System.currentTimeMillis()
                            )
                        )
                        val peer = repository.getPeerById(payload.senderId)
                        if (peer != null) {
                            repository.ensureDirectChat(profile.userId, peer)
                        }
                    }

                    val isViewingChat = _activeChatId.value == chatId
                    repository.saveIncomingMessage(
                        message = MessageEntity(
                            messageId = payload.messageId,
                            chatId = chatId,
                            groupId = null,
                            senderId = payload.senderId,
                            senderName = payload.senderName,
                            senderAvatarColor = payload.senderColor,
                            text = payload.text,
                            timestamp = payload.timestamp,
                            isOutgoing = false,
                            status = MessageStatus.DELIVERED,
                            targetUserId = profile.userId,
                            ttl = payload.ttl,
                            relayed = payload.ttl < DEFAULT_TTL
                        ),
                        incrementUnread = !isViewingChat
                    )

                    if (!isViewingChat) {
                        NotificationHelper.showNewMessageNotification(
                            context = context,
                            chatId = chatId,
                            chatTitle = payload.senderName,
                            senderName = payload.senderName,
                            messageText = payload.text
                        )
                    }

                    sendAck(
                        profile = profile,
                        ackForMessageId = payload.messageId,
                        recipientId = payload.senderId,
                        chatId = chatId,
                        preferredEndpointId = fromEndpointId
                    )
                } else {
                    // Relay 1:1 message through mesh if TTL permits
                    relayToOtherPeers(fromEndpointId, payload)
                }
            }

            PayloadType.GROUP_CREATE -> {
                val gId = payload.groupId ?: payload.chatId
                if (profile.userId in payload.memberIds) {
                    repository.upsertIncomingGroupChat(
                        groupId = gId,
                        groupName = payload.groupName ?: payload.text,
                        colorHex = payload.senderColor,
                        memberIds = payload.memberIds,
                        memberNames = payload.memberNames
                    )
                }
                relayToOtherPeers(fromEndpointId, payload)
            }

            PayloadType.GROUP_TEXT -> {
                val gId = payload.groupId ?: payload.chatId
                val existingGroup = repository.getChatById(gId)
                val isMember = existingGroup != null || profile.userId in payload.memberIds

                if (isMember) {
                    if (existingGroup == null) {
                        repository.upsertIncomingGroupChat(
                            groupId = gId,
                            groupName = payload.groupName ?: payload.senderName,
                            colorHex = payload.senderColor,
                            memberIds = payload.memberIds,
                            memberNames = payload.memberNames
                        )
                    }

                    val groupTitle = existingGroup?.title ?: payload.groupName ?: payload.senderName
                    val isViewingChat = _activeChatId.value == gId
                    repository.saveIncomingMessage(
                        message = MessageEntity(
                            messageId = payload.messageId,
                            chatId = gId,
                            groupId = gId,
                            senderId = payload.senderId,
                            senderName = payload.senderName,
                            senderAvatarColor = payload.senderColor,
                            text = payload.text,
                            timestamp = payload.timestamp,
                            isOutgoing = false,
                            status = MessageStatus.DELIVERED,
                            ttl = payload.ttl,
                            relayed = payload.ttl < DEFAULT_TTL
                        ),
                        incrementUnread = !isViewingChat
                    )

                    if (!isViewingChat) {
                        NotificationHelper.showNewMessageNotification(
                            context = context,
                            chatId = gId,
                            chatTitle = groupTitle,
                            senderName = payload.senderName,
                            messageText = payload.text
                        )
                    }

                    sendAck(
                        profile = profile,
                        ackForMessageId = payload.messageId,
                        recipientId = payload.senderId,
                        chatId = gId,
                        preferredEndpointId = fromEndpointId
                    )
                }

                // Always mesh-relay group messages to other connected peers (ignoring duplicates via seen_messages)
                relayToOtherPeers(fromEndpointId, payload)
            }
        }
    }

    private fun relayToOtherPeers(fromEndpointId: String, payload: SalamPayload) {
        val nextPayload = MeshRelayHelper.prepareRelayPayload(payload) ?: return
        val targets = connectedEndpoints.keys.filter { it != fromEndpointId }
        if (targets.isEmpty()) return
        val bytes = nextPayload.toBytes()
        targets.forEach { targetEndpoint ->
            connectionsClient.sendPayload(targetEndpoint, Payload.fromBytes(bytes))
        }
    }

    private fun sendProfilePayload(endpointId: String, profile: UserProfile) {
        val payload = SalamPayload(
            type = PayloadType.PROFILE,
            messageId = UUID.randomUUID().toString(),
            senderId = profile.userId,
            senderName = profile.userName,
            chatId = "profile",
            timestamp = System.currentTimeMillis(),
            senderColor = profile.avatarColorHex
        )
        connectionsClient.sendPayload(endpointId, Payload.fromBytes(payload.toBytes()))
    }

    private fun broadcastProfileUpdate(profile: UserProfile) {
        connectedEndpoints.keys.forEach { endpointId ->
            sendProfilePayload(endpointId, profile)
        }
    }

    private suspend fun sendAck(
        profile: UserProfile,
        ackForMessageId: String,
        recipientId: String,
        chatId: String,
        preferredEndpointId: String
    ) {
        val ackId = "ack_${ackForMessageId}_${profile.userId}"
        repository.markMessageSeen(ackId)
        val ackPayload = SalamPayload(
            type = PayloadType.ACK,
            messageId = ackId,
            senderId = profile.userId,
            senderName = profile.userName,
            chatId = chatId,
            timestamp = System.currentTimeMillis(),
            ttl = DEFAULT_TTL,
            recipientId = recipientId,
            ackForMessageId = ackForMessageId
        )
        val bytes = ackPayload.toBytes()
        val directEndpoint = connectedEndpoints.entries.firstOrNull { it.value == recipientId }?.key
        if (directEndpoint != null) {
            connectionsClient.sendPayload(directEndpoint, Payload.fromBytes(bytes))
        } else {
            connectionsClient.sendPayload(preferredEndpointId, Payload.fromBytes(bytes))
            connectedEndpoints.keys.filter { it != preferredEndpointId }.forEach { ep ->
                connectionsClient.sendPayload(ep, Payload.fromBytes(bytes))
            }
        }
    }

    suspend fun sendDirectMessage(chat: ChatEntity, text: String) {
        val profile = currentProfile ?: preferencesRepository.getOrCreateUserProfile()
        val targetUserId = chat.peerUserId ?: return
        val messageId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        val payload = SalamPayload(
            type = PayloadType.TEXT,
            messageId = messageId,
            senderId = profile.userId,
            senderName = profile.userName,
            chatId = chat.chatId,
            groupId = null,
            text = text.trim(),
            timestamp = now,
            ttl = DEFAULT_TTL,
            recipientId = targetUserId,
            senderColor = profile.avatarColorHex
        )

        val directEndpoint = connectedEndpoints.entries.firstOrNull { it.value == targetUserId }?.key
        val initialStatus = if (directEndpoint != null) MessageStatus.SENT else MessageStatus.QUEUED

        repository.saveOutgoingMessage(
            MessageEntity(
                messageId = messageId,
                chatId = chat.chatId,
                groupId = null,
                senderId = profile.userId,
                senderName = profile.userName,
                senderAvatarColor = profile.avatarColorHex,
                text = text.trim(),
                timestamp = now,
                isOutgoing = true,
                status = initialStatus,
                targetUserId = targetUserId,
                ttl = DEFAULT_TTL
            )
        )

        if (directEndpoint != null) {
            connectionsClient.sendPayload(directEndpoint, Payload.fromBytes(payload.toBytes()))
        }
    }

    suspend fun sendGroupMessage(chat: ChatEntity, text: String) {
        val profile = currentProfile ?: preferencesRepository.getOrCreateUserProfile()
        val messageId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val memberIds = chat.memberIdsCsv.split(",").filter { it.isNotBlank() }
        val memberNames = chat.memberNamesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }

        val payload = SalamPayload(
            type = PayloadType.GROUP_TEXT,
            messageId = messageId,
            senderId = profile.userId,
            senderName = profile.userName,
            chatId = chat.chatId,
            groupId = chat.groupId ?: chat.chatId,
            text = text.trim(),
            timestamp = now,
            ttl = DEFAULT_TTL,
            senderColor = profile.avatarColorHex,
            groupName = chat.title,
            memberIds = memberIds,
            memberNames = memberNames
        )

        val endpoints = connectedEndpoints.keys.toList()
        val initialStatus = if (endpoints.isNotEmpty()) MessageStatus.SENT else MessageStatus.QUEUED

        repository.saveOutgoingMessage(
            MessageEntity(
                messageId = messageId,
                chatId = chat.chatId,
                groupId = chat.groupId ?: chat.chatId,
                senderId = profile.userId,
                senderName = profile.userName,
                senderAvatarColor = profile.avatarColorHex,
                text = text.trim(),
                timestamp = now,
                isOutgoing = true,
                status = initialStatus,
                ttl = DEFAULT_TTL
            )
        )

        if (endpoints.isNotEmpty()) {
            val bytes = payload.toBytes()
            endpoints.forEach { ep ->
                connectionsClient.sendPayload(ep, Payload.fromBytes(bytes))
            }
        }
    }

    suspend fun broadcastGroupCreation(chat: ChatEntity) {
        val profile = currentProfile ?: preferencesRepository.getOrCreateUserProfile()
        val messageId = UUID.randomUUID().toString()
        repository.markMessageSeen(messageId)
        val memberIds = chat.memberIdsCsv.split(",").filter { it.isNotBlank() }
        val memberNames = chat.memberNamesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }

        val payload = SalamPayload(
            type = PayloadType.GROUP_CREATE,
            messageId = messageId,
            senderId = profile.userId,
            senderName = profile.userName,
            chatId = chat.chatId,
            groupId = chat.groupId ?: chat.chatId,
            text = chat.title,
            timestamp = System.currentTimeMillis(),
            ttl = DEFAULT_TTL,
            senderColor = chat.avatarColorHex,
            groupName = chat.title,
            memberIds = memberIds,
            memberNames = memberNames
        )
        val bytes = payload.toBytes()
        connectedEndpoints.keys.forEach { ep ->
            connectionsClient.sendPayload(ep, Payload.fromBytes(bytes))
        }
    }

    private suspend fun flushQueuedMessages(connectedPeerUserId: String, endpointId: String) {
        // 1. Flush queued 1:1 messages targeting this peer
        val directQueued = repository.getQueuedMessagesForPeer(connectedPeerUserId)
        for (msg in directQueued) {
            val payload = SalamPayload(
                type = PayloadType.TEXT,
                messageId = msg.messageId,
                senderId = msg.senderId,
                senderName = msg.senderName,
                chatId = msg.chatId,
                groupId = null,
                text = msg.text,
                timestamp = msg.timestamp,
                ttl = DEFAULT_TTL,
                recipientId = connectedPeerUserId,
                senderColor = msg.senderAvatarColor
            )
            connectionsClient.sendPayload(endpointId, Payload.fromBytes(payload.toBytes()))
            repository.updateMessageStatus(msg.messageId, MessageStatus.SENT)
        }

        // 2. Flush any queued group messages when any peer connects
        val allQueued = repository.getAllQueuedMessages().filter { it.groupId != null }
        for (msg in allQueued) {
            val chat = repository.getChatById(msg.chatId)
            val memberIds = chat?.memberIdsCsv?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
            val memberNames = chat?.memberNamesCsv?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList()
            val payload = SalamPayload(
                type = PayloadType.GROUP_TEXT,
                messageId = msg.messageId,
                senderId = msg.senderId,
                senderName = msg.senderName,
                chatId = msg.chatId,
                groupId = msg.groupId,
                text = msg.text,
                timestamp = msg.timestamp,
                ttl = DEFAULT_TTL,
                senderColor = msg.senderAvatarColor,
                groupName = chat?.title,
                memberIds = memberIds,
                memberNames = memberNames
            )
            connectionsClient.sendPayload(endpointId, Payload.fromBytes(payload.toBytes()))
            repository.updateMessageStatus(msg.messageId, MessageStatus.SENT)
        }
    }

    private fun updateOverallStatus() {
        _status.value = when {
            connectedEndpoints.isNotEmpty() -> NearbyStatus.CONNECTED
            isAdvertising || isDiscovering -> NearbyStatus.SEARCHING
            else -> NearbyStatus.IDLE
        }
    }
}
