package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.ChatEntity
import com.example.data.local.MessageEntity
import com.example.data.local.PeerEntity
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.preferences.UserProfile
import com.example.data.repository.SalamRepository
import com.example.nearby.NearbyConnectionsManager
import com.example.nearby.NearbyStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(
    private val repository: SalamRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val nearbyManager: NearbyConnectionsManager
) : ViewModel() {

    val userProfile: StateFlow<UserProfile?> = preferencesRepository.userProfileFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val nearbyStatus: StateFlow<NearbyStatus> = nearbyManager.status
    val connectedCount: StateFlow<Int> = nearbyManager.connectedCount

    val directChats: StateFlow<List<ChatEntity>> = repository.directChats
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val groupChats: StateFlow<List<ChatEntity>> = repository.groupChats
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val nearbyPeers: StateFlow<List<PeerEntity>> = repository.allPeers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _profileSavedSignal = MutableStateFlow(false)
    val profileSavedSignal: StateFlow<Boolean> = _profileSavedSignal

    init {
        viewModelScope.launch {
            preferencesRepository.getOrCreateUserProfile()
        }
    }

    fun completeOnboarding(name: String, avatarColorHex: Long) {
        viewModelScope.launch {
            preferencesRepository.completeOnboarding(name, avatarColorHex)
        }
    }

    fun updateProfile(name: String, avatarColorHex: Long) {
        viewModelScope.launch {
            preferencesRepository.updateProfile(name, avatarColorHex)
            val updated = preferencesRepository.userProfileFlow.first()
            nearbyManager.updateLocalProfile(updated)
            _profileSavedSignal.value = true
        }
    }

    fun consumeProfileSavedSignal() {
        _profileSavedSignal.value = false
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
        }
    }

    fun restartNearby() {
        nearbyManager.restartNearby()
    }

    fun openDirectChat(peer: PeerEntity, onChatReady: (String) -> Unit) {
        viewModelScope.launch {
            val profile = preferencesRepository.getOrCreateUserProfile()
            val chat = repository.ensureDirectChat(profile.userId, peer)
            onChatReady(chat.chatId)
        }
    }

    fun createGroup(
        groupName: String,
        selectedMembers: List<PeerEntity>,
        onGroupCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            val profile = preferencesRepository.getOrCreateUserProfile()
            val chat = repository.createGroupChat(
                groupName = groupName,
                creatorId = profile.userId,
                creatorName = profile.userName,
                selectedMembers = selectedMembers
            )
            nearbyManager.broadcastGroupCreation(chat)
            onGroupCreated(chat.chatId)
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(
                repository = container.salamRepository,
                preferencesRepository = container.preferencesRepository,
                nearbyManager = container.nearbyManager
            ) as T
        }
    }
}

class ChatViewModel(
    private val chatId: String,
    private val repository: SalamRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val nearbyManager: NearbyConnectionsManager
) : ViewModel() {

    val chat: StateFlow<ChatEntity?> = repository.observeChat(chatId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val messages: StateFlow<List<MessageEntity>> = repository.observeMessages(chatId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val userProfile: StateFlow<UserProfile> = preferencesRepository.userProfileFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserProfile())

    val connectedCount: StateFlow<Int> = nearbyManager.connectedCount

    val isPeerOnline: StateFlow<Boolean> = combine(
        chat,
        repository.allPeers,
        nearbyManager.connectedCount
    ) { currentChat, peers, count ->
        if (currentChat == null) {
            false
        } else if (currentChat.isGroup) {
            count > 0
        } else {
            peers.firstOrNull { it.userId == currentChat.peerUserId }?.isOnline == true
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        nearbyManager.setActiveChat(chatId)
    }

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        viewModelScope.launch {
            val currentChat = repository.getChatById(chatId) ?: return@launch
            if (currentChat.isGroup) {
                nearbyManager.sendGroupMessage(currentChat, text)
            } else {
                nearbyManager.sendDirectMessage(currentChat, text)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        if (nearbyManager.activeChatId.value == chatId) {
            nearbyManager.setActiveChat(null)
        }
    }

    class Factory(
        private val chatId: String,
        private val container: AppContainer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ChatViewModel(
                chatId = chatId,
                repository = container.salamRepository,
                preferencesRepository = container.preferencesRepository,
                nearbyManager = container.nearbyManager
            ) as T
        }
    }
}
