package com.inkfolio.reader

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.inkfolio.reader.data.repository.UserPreferences
import com.inkfolio.reader.ui.library.LibraryScreen
import com.inkfolio.reader.ui.reader.ReaderScreen
import com.inkfolio.reader.ui.scan.ScanAndImportScreen
import com.inkfolio.reader.ui.series.SeriesDetailScreen
import com.inkfolio.reader.ui.settings.SettingsAndStatsScreen
import com.inkfolio.reader.ui.theme.InkFolioTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val externalOpenBookId = MutableStateFlow<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appContainer = (application as InkFolioApp).container
        handleIncomingViewIntent(intent, appContainer)

        setContent {
            val prefs by appContainer.preferencesRepository.preferencesFlow.collectAsState(
                initial = UserPreferences()
            )
            val pendingExternalBookId by externalOpenBookId.collectAsState()

            InkFolioTheme(themeMode = prefs.appThemeMode) {
                InkFolioRootApp(
                    container = appContainer,
                    pendingExternalBookId = pendingExternalBookId,
                    onConsumedExternalBook = { externalOpenBookId.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val appContainer = (application as InkFolioApp).container
        handleIncomingViewIntent(intent, appContainer)
    }

    private fun handleIncomingViewIntent(intent: Intent?, container: AppContainer) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val uri = intent.data ?: return
            lifecycleScope.launch {
                val beforeBooks = container.database.libraryDao().getAllBooks().map { it.id }.toSet()
                container.scanner.importFromSafUris(listOf(uri))
                val afterBooks = container.database.libraryDao().getAllBooks()
                val target = afterBooks.firstOrNull { it.id !in beforeBooks } ?: afterBooks.maxByOrNull { it.addedAt }
                if (target != null) {
                    externalOpenBookId.value = target.id
                }
            }
        }
    }
}

private data class BottomTabRoute(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

@Composable
private fun InkFolioRootApp(
    container: AppContainer,
    pendingExternalBookId: Long?,
    onConsumedExternalBook: () -> Unit
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val bottomTabs = listOf(
        BottomTabRoute(
            route = "tab_library",
            label = "书房",
            selectedIcon = Icons.Filled.CollectionsBookmark,
            unselectedIcon = Icons.Outlined.CollectionsBookmark
        ),
        BottomTabRoute(
            route = "tab_scan",
            label = "导入",
            selectedIcon = Icons.Filled.LibraryAdd,
            unselectedIcon = Icons.Outlined.LibraryAdd
        ),
        BottomTabRoute(
            route = "tab_settings",
            label = "馆藏",
            selectedIcon = Icons.Filled.Inventory2,
            unselectedIcon = Icons.Outlined.Inventory2
        )
    )
    val showBottomBar = currentRoute in bottomTabs.map { it.route }

    LaunchedEffect(pendingExternalBookId) {
        if (pendingExternalBookId != null && pendingExternalBookId > 0) {
            onConsumedExternalBook()
            navController.navigate("reader/$pendingExternalBookId")
        }
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                        thickness = 0.8.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        bottomTabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (!selected) {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "tab_library",
            enterTransition = { fadeIn(animationSpec = tween(180)) },
            exitTransition = { fadeOut(animationSpec = tween(160)) },
            modifier = if (showBottomBar) Modifier.padding(bottom = innerPadding.calculateBottomPadding()) else Modifier
        ) {
            composable("tab_library") {
                LibraryScreen(
                    container = container,
                    onOpenBook = { bookId -> navController.navigate("reader/$bookId") },
                    onOpenSeries = { seriesId -> navController.navigate("series/$seriesId") },
                    onNavigateToScan = {
                        navController.navigate("tab_scan") {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }

            composable("tab_scan") {
                ScanAndImportScreen(
                    container = container,
                    onJumpToShelf = {
                        navController.navigate("tab_library") {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }

            composable("tab_settings") {
                SettingsAndStatsScreen(container = container)
            }

            composable(
                route = "series/{seriesId}",
                arguments = listOf(navArgument("seriesId") { type = NavType.LongType }),
                enterTransition = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Left,
                        tween(200, easing = FastOutSlowInEasing)
                    ) + fadeIn(tween(170))
                },
                popExitTransition = {
                    slideOutOfContainer(
                        AnimatedContentTransitionScope.SlideDirection.Right,
                        tween(200, easing = FastOutSlowInEasing)
                    ) + fadeOut(tween(150))
                }
            ) { backStackEntry ->
                val seriesId = backStackEntry.arguments?.getLong("seriesId") ?: return@composable
                SeriesDetailScreen(
                    container = container,
                    seriesId = seriesId,
                    onBack = { navController.popBackStack() },
                    onOpenVolume = { bookId -> navController.navigate("reader/$bookId") }
                )
            }

            composable(
                route = "reader/{bookId}",
                arguments = listOf(navArgument("bookId") { type = NavType.LongType }),
                enterTransition = { fadeIn(tween(170)) },
                exitTransition = { fadeOut(tween(150)) },
                popExitTransition = { fadeOut(tween(150)) }
            ) { backStackEntry ->
                val bookId = backStackEntry.arguments?.getLong("bookId") ?: return@composable
                ReaderScreen(
                    container = container,
                    bookId = bookId,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}
