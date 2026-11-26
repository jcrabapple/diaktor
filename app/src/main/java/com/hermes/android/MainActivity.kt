package com.hermes.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.hermes.android.ui.chat.ChatScreen
import com.hermes.android.ui.chat.ChatViewModelFactory
import com.hermes.android.ui.history.HistoryScreen
import com.hermes.android.ui.history.HistoryViewModelFactory
import com.hermes.android.ui.settings.SettingsScreen
import com.hermes.android.ui.settings.SettingsViewModelFactory
import com.hermes.android.ui.theme.HermesTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as HermesApplication
        val settingsRepo = app.settingsRepository

        val initialDark = runBlocking {
            try {
                settingsRepo.settings.first().isDarkTheme
            } catch (_: Exception) {
                true
            }
        }

        setContent {
            val currentSettings by settingsRepo.settings.collectAsState(initial = runBlocking {
                settingsRepo.settings.first()
            })

            HermesTheme(darkTheme = currentSettings.isDarkTheme) {
                val navController = rememberNavController()

                NavHost(
                    navController = navController,
                    startDestination = "chat",
                    enterTransition = {
                        androidx.compose.animation.slideInHorizontally(
                            animationSpec = tween(300)
                        ) { fullWidth -> fullWidth } + fadeIn(tween(300))
                    },
                    exitTransition = {
                        androidx.compose.animation.slideOutHorizontally(
                            animationSpec = tween(300)
                        ) { fullWidth -> -fullWidth / 3 } + fadeOut(tween(200))
                    },
                    popEnterTransition = {
                        androidx.compose.animation.slideInHorizontally(
                            animationSpec = tween(300)
                        ) { fullWidth -> -fullWidth / 3 } + fadeIn(tween(300))
                    },
                    popExitTransition = {
                        androidx.compose.animation.slideOutHorizontally(
                            animationSpec = tween(300)
                        ) { fullWidth -> fullWidth } + fadeOut(tween(200))
                    }
                ) {
                    composable("chat") {
                        ChatScreen(
                            viewModel = viewModel(
                                factory = ChatViewModelFactory(
                                    app.conversationRepository,
                                    app.settingsRepository
                                )
                            ),
                            onNavigateToSettings = { navController.navigate("settings") },
                            onNavigateToHistory = { navController.navigate("history") }
                        )
                    }

                    composable("settings") {
                        SettingsScreen(
                            viewModel = viewModel(
                                factory = SettingsViewModelFactory(app.settingsRepository)
                            ),
                            onNavigateBack = { navController.popBackStack() }
                        )
                    }

                    composable("history") {
                        HistoryScreen(
                            viewModel = viewModel(
                                factory = HistoryViewModelFactory(app.conversationRepository)
                            ),
                            onConversationSelected = { id -> navController.navigate("chat/$id") },
                            onNavigateBack = { navController.popBackStack() }
                        )
                    }

                    composable("chat/{conversationId}") { backStackEntry ->
                        val convId = backStackEntry.arguments?.getString("conversationId")?.toLongOrNull()
                        val vm = viewModel<com.hermes.android.ui.chat.ChatViewModel>(
                            factory = ChatViewModelFactory(
                                app.conversationRepository,
                                app.settingsRepository
                            )
                        )
                        ChatScreen(
                            viewModel = vm,
                            onNavigateToSettings = { navController.navigate("settings") },
                            onNavigateToHistory = { navController.navigate("history") }
                        )
                        LaunchedEffect(convId) {
                            convId?.let { vm.loadConversation(it) }
                        }
                    }
                }
            }
        }
    }
}
