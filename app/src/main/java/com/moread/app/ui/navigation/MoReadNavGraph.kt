package com.moread.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.moread.app.core.AppContainer
import com.moread.app.ui.bookshelf.BookshelfScreen
import com.moread.app.ui.bookshelf.BookshelfViewModel
import com.moread.app.ui.reader.ReaderScreen
import com.moread.app.ui.reader.ReaderViewModel
import com.moread.app.ui.settings.SettingsScreen
import com.moread.app.ui.settings.SettingsViewModel
import kotlinx.coroutines.flow.SharedFlow

object Routes {
    const val BOOKSHELF = "bookshelf"
    const val READER = "reader/{bookId}"
    const val SETTINGS = "settings"

    fun reader(bookId: Long): String = "reader/$bookId"
}

@Composable
fun MoReadNavGraph(
    container: AppContainer,
    volumePageEvent: SharedFlow<Int>,
    pendingOpenBookId: Long?,
    onConsumePendingBook: () -> Unit,
    onReaderActiveChanged: (Boolean) -> Unit
) {
    val navController = rememberNavController()
    val ttsState by container.ttsController.state.collectAsState()

    // 若从系统文件管理器直接打开电子书，导入完成后直达阅读页
    LaunchedEffect(pendingOpenBookId) {
        val targetId = pendingOpenBookId ?: return@LaunchedEffect
        navController.navigate(Routes.reader(targetId)) {
            launchSingleTop = true
        }
        onConsumePendingBook()
    }

    NavHost(
        navController = navController,
        startDestination = Routes.BOOKSHELF
    ) {
        composable(Routes.BOOKSHELF) {
            LaunchedEffect(Unit) { onReaderActiveChanged(false) }
            val vm: BookshelfViewModel = viewModel(
                factory = simpleFactory {
                    BookshelfViewModel(container.libraryRepository, container.preferences)
                }
            )
            BookshelfScreen(
                viewModel = vm,
                ttsState = ttsState,
                onOpenBook = { id -> navController.navigate(Routes.reader(id)) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onToggleTts = { container.ttsController.togglePlayPause() },
                onStopTts = { container.ttsController.stop() }
            )
        }

        composable(
            route = Routes.READER,
            arguments = listOf(navArgument("bookId") { type = NavType.LongType })
        ) { backStackEntry ->
            val bookId = backStackEntry.arguments?.getLong("bookId") ?: return@composable
            LaunchedEffect(bookId) { onReaderActiveChanged(true) }
            val vm: ReaderViewModel = viewModel(
                key = "reader_$bookId",
                factory = simpleFactory {
                    ReaderViewModel(
                        bookId = bookId,
                        repository = container.libraryRepository,
                        preferences = container.preferences,
                        storage = container.storage,
                        ttsController = container.ttsController
                    )
                }
            )
            ReaderScreen(
                viewModel = vm,
                volumePageEvent = volumePageEvent,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.SETTINGS) {
            LaunchedEffect(Unit) { onReaderActiveChanged(false) }
            val vm: SettingsViewModel = viewModel(
                factory = simpleFactory {
                    SettingsViewModel(
                        preferences = container.preferences,
                        storage = container.storage,
                        backupManager = container.backupManager
                    )
                }
            )
            SettingsScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() }
            )
        }
    }
}

private fun <T : ViewModel> simpleFactory(creator: () -> T): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = creator() as VM
    }
