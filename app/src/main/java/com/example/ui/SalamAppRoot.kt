package com.example.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.AppContainer
import com.example.R
import com.example.data.preferences.ThemeMode
import com.example.nearby.SalamForegroundService
import com.example.ui.screens.ChatDetailScreen
import com.example.ui.screens.ChatsScreen
import com.example.ui.screens.GroupsScreen
import com.example.ui.screens.NearbyPeersScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.SalamTheme
import com.example.ui.viewmodel.ChatViewModel
import com.example.ui.viewmodel.MainViewModel
import com.example.util.PermissionHelper

object SalamRoutes {
    const val CHATS = "chats"
    const val GROUPS = "groups"
    const val SETTINGS = "settings"
    const val NEARBY = "nearby_peers"
    const val CHAT = "chat/{chatId}"

    fun chatRoute(chatId: String): String = "chat/$chatId"
}

private data class BottomNavTab(
    val route: String,
    val labelResId: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun SalamAppRoot(
    container: AppContainer,
    initialChatId: String?,
    onConsumedInitialChatId: () -> Unit
) {
    val mainViewModel: MainViewModel = viewModel(factory = MainViewModel.Factory(container))
    val userProfile by mainViewModel.userProfile.collectAsStateWithLifecycle()
    val nearbyStatus by mainViewModel.nearbyStatus.collectAsStateWithLifecycle()
    val connectedCount by mainViewModel.connectedCount.collectAsStateWithLifecycle()
    val directChats by mainViewModel.directChats.collectAsStateWithLifecycle()
    val groupChats by mainViewModel.groupChats.collectAsStateWithLifecycle()
    val nearbyPeers by mainViewModel.nearbyPeers.collectAsStateWithLifecycle()
    val profileSavedSignal by mainViewModel.profileSavedSignal.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var hasCorePermissions by remember {
        mutableStateOf(PermissionHelper.hasCoreNearbyPermissions(context))
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasCorePermissions = PermissionHelper.hasCoreNearbyPermissions(context)
        if (hasCorePermissions && userProfile?.isOnboarded == true) {
            SalamForegroundService.startIfPermitted(context)
        }
    }

    val darkTheme = userProfile?.themeMode == ThemeMode.DARK

    SalamTheme(darkTheme = darkTheme) {
        val profile = userProfile
        if (profile == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@SalamTheme
        }

        if (!profile.isOnboarded) {
            OnboardingScreen(
                onContinue = { name, color ->
                    mainViewModel.completeOnboarding(name, color)
                    if (!PermissionHelper.hasAllRequestedPermissions(context)) {
                        permissionLauncher.launch(PermissionHelper.allRequiredPermissions())
                    }
                }
            )
            return@SalamTheme
        }

        // Start foreground service once onboarded and permitted
        LaunchedEffect(profile.isOnboarded, hasCorePermissions) {
            if (profile.isOnboarded && hasCorePermissions) {
                SalamForegroundService.startIfPermitted(context)
            } else if (profile.isOnboarded && !hasCorePermissions) {
                permissionLauncher.launch(PermissionHelper.allRequiredPermissions())
            }
        }

        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route

        LaunchedEffect(initialChatId) {
            if (!initialChatId.isNullOrBlank()) {
                navController.navigate(SalamRoutes.chatRoute(initialChatId)) {
                    launchSingleTop = true
                }
                onConsumedInitialChatId()
            }
        }

        val tabs = remember {
            listOf(
                BottomNavTab(
                    route = SalamRoutes.CHATS,
                    labelResId = R.string.tab_chats,
                    selectedIcon = Icons.Rounded.ChatBubble,
                    unselectedIcon = Icons.Outlined.ChatBubbleOutline,
                    testTag = "nav_tab_chats"
                ),
                BottomNavTab(
                    route = SalamRoutes.GROUPS,
                    labelResId = R.string.tab_groups,
                    selectedIcon = Icons.Rounded.Groups,
                    unselectedIcon = Icons.Outlined.Groups,
                    testTag = "nav_tab_groups"
                ),
                BottomNavTab(
                    route = SalamRoutes.SETTINGS,
                    labelResId = R.string.tab_settings,
                    selectedIcon = Icons.Rounded.Settings,
                    unselectedIcon = Icons.Outlined.Settings,
                    testTag = "nav_tab_settings"
                )
            )
        }

        val showBottomBar = currentRoute in setOf(
            SalamRoutes.CHATS,
            SalamRoutes.GROUPS,
            SalamRoutes.SETTINGS
        )

        Scaffold(
            bottomBar = {
                if (showBottomBar) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelResId)
                                    )
                                },
                                label = { Text(stringResource(tab.labelResId)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = SalamRoutes.CHATS,
                modifier = Modifier.padding(innerPadding)
            ) {
                composable(SalamRoutes.CHATS) {
                    ChatsScreen(
                        chats = directChats,
                        peers = nearbyPeers,
                        nearbyStatus = nearbyStatus,
                        connectedCount = connectedCount,
                        hasCorePermissions = hasCorePermissions,
                        onRequestPermissions = {
                            permissionLauncher.launch(PermissionHelper.allRequiredPermissions())
                        },
                        onOpenNearby = {
                            navController.navigate(SalamRoutes.NEARBY)
                        },
                        onOpenChat = { chatId ->
                            navController.navigate(SalamRoutes.chatRoute(chatId))
                        }
                    )
                }

                composable(SalamRoutes.GROUPS) {
                    GroupsScreen(
                        groups = groupChats,
                        knownPeers = nearbyPeers,
                        nearbyStatus = nearbyStatus,
                        connectedCount = connectedCount,
                        hasCorePermissions = hasCorePermissions,
                        onRequestPermissions = {
                            permissionLauncher.launch(PermissionHelper.allRequiredPermissions())
                        },
                        onCreateGroup = { groupName, members ->
                            mainViewModel.createGroup(groupName, members) { chatId ->
                                navController.navigate(SalamRoutes.chatRoute(chatId))
                            }
                        },
                        onOpenGroupChat = { chatId ->
                            navController.navigate(SalamRoutes.chatRoute(chatId))
                        }
                    )
                }

                composable(SalamRoutes.SETTINGS) {
                    SettingsScreen(
                        profile = profile,
                        profileSavedSignal = profileSavedSignal,
                        onConsumeSavedSignal = mainViewModel::consumeProfileSavedSignal,
                        onSaveProfile = { name, color ->
                            mainViewModel.updateProfile(name, color)
                        },
                        onSelectTheme = mainViewModel::setThemeMode
                    )
                }

                composable(SalamRoutes.NEARBY) {
                    NearbyPeersScreen(
                        peers = nearbyPeers,
                        nearbyStatus = nearbyStatus,
                        connectedCount = connectedCount,
                        hasCorePermissions = hasCorePermissions,
                        onRequestPermissions = {
                            permissionLauncher.launch(PermissionHelper.allRequiredPermissions())
                        },
                        onRestartDiscovery = mainViewModel::restartNearby,
                        onPeerClick = { peer ->
                            mainViewModel.openDirectChat(peer) { chatId ->
                                navController.navigate(SalamRoutes.chatRoute(chatId))
                            }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    route = SalamRoutes.CHAT,
                    arguments = listOf(navArgument("chatId") { type = NavType.StringType })
                ) { entry ->
                    val chatId = entry.arguments?.getString("chatId").orEmpty()
                    val chatViewModel: ChatViewModel = viewModel(
                        key = "chat_$chatId",
                        factory = ChatViewModel.Factory(chatId, container)
                    )
                    val chat by chatViewModel.chat.collectAsStateWithLifecycle()
                    val messages by chatViewModel.messages.collectAsStateWithLifecycle()
                    val isPeerOnline by chatViewModel.isPeerOnline.collectAsStateWithLifecycle()
                    val meshCount by chatViewModel.connectedCount.collectAsStateWithLifecycle()

                    ChatDetailScreen(
                        chat = chat,
                        messages = messages,
                        isPeerOnline = isPeerOnline,
                        connectedCount = meshCount,
                        onSendMessage = chatViewModel::sendMessage,
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }
}
