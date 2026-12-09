package com.arth.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.arth.android.data.Repository
import com.arth.core.LedgerState

sealed interface Screen {
    data object Welcome : Screen
    data object Sources : Screen
    data object Accounts : Screen
    data object Home : Screen
    data object Budget : Screen
    data object Insights : Screen
    data object Tax : Screen
    data object Privacy : Screen
    data class Review(val txnId: String?) : Screen
    data class AlertDetail(val id: String) : Screen
    data object Alerts : Screen
    data object AllTxns : Screen
    data object TaxProfileEdit : Screen
    data class TestMessage(val prefill: String?) : Screen
    /** Month as "2026-11". */
    data class Monthly(val month: String) : Screen
    data object Email : Screen
}

/** Everything a screen needs: current data, the repository, and navigation. */
class Nav(private val stack: MutableList<Screen>) {
    val current: Screen get() = stack.last()
    fun go(s: Screen) { stack.add(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun replaceAll(s: Screen) { stack.clear(); stack.add(s) }
    val canGoBack: Boolean get() = stack.size > 1
}

private data class Tab(val screen: Screen, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Screen.Home, "Home", Icons.Filled.Home),
    Tab(Screen.Budget, "Budget", Icons.Filled.DateRange),
    Tab(Screen.Insights, "Insights", Icons.Filled.Star),
    Tab(Screen.Tax, "Tax", Icons.Filled.List),
    Tab(Screen.Privacy, "Privacy", Icons.Filled.Lock),
)

@Composable
fun AppRoot(repo: Repository, resumeTick: Int, pendingAlertId: MutableState<String?>, sharedText: MutableState<String?>) {
    val state: LedgerState by repo.state.collectAsState()
    val stack = remember { mutableStateListOf<Screen>(if (state.settings.onboarded) Screen.Home else Screen.Welcome) }
    val nav = remember { Nav(stack) }

    LaunchedEffect(pendingAlertId.value) {
        pendingAlertId.value?.let { id ->
            if (state.settings.onboarded) nav.go(Screen.AlertDetail(id))
            pendingAlertId.value = null
        }
    }
    LaunchedEffect(sharedText.value) {
        sharedText.value?.let { text ->
            if (text == com.arth.android.MainActivity.OPEN_REVIEW) { if (state.settings.onboarded) nav.go(Screen.Review(null)) }
            else nav.go(Screen.TestMessage(text))
            sharedText.value = null
        }
    }
    BackHandler(enabled = nav.canGoBack) { nav.back() }

    val current = stack.last()
    val tabScreen = tabs.firstOrNull { it.screen == current }
    Scaffold(
        containerColor = C.ground,
        bottomBar = {
            if (tabScreen != null) {
                NavigationBar(containerColor = C.card) {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = t.screen == current,
                            onClick = { nav.replaceAll(t.screen) },
                            icon = { Icon(t.icon, contentDescription = null) },
                            label = { Text(t.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = C.green, selectedTextColor = C.green, indicatorColor = C.greenTint,
                                unselectedIconColor = C.muted, unselectedTextColor = C.muted,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val s = current) {
                Screen.Welcome -> WelcomeScreen(repo, nav)
                Screen.Sources -> SourcesScreen(repo, state, nav, resumeTick)
                Screen.Accounts -> AccountsScreen(repo, state, nav)
                Screen.Home -> HomeScreen(repo, state, nav)
                Screen.Budget -> BudgetScreen(repo, state, nav)
                Screen.Insights -> InsightsScreen(state, nav)
                Screen.Tax -> TaxScreen(repo, state, nav)
                Screen.Privacy -> PrivacyScreen(repo, state, nav, resumeTick)
                is Screen.Review -> ReviewScreen(repo, state, nav, s.txnId)
                is Screen.AlertDetail -> AlertScreen(repo, state, nav, s.id)
                Screen.Alerts -> AlertsListScreen(state, nav)
                Screen.AllTxns -> AllTxnsScreen(state, nav)
                Screen.TaxProfileEdit -> TaxProfileScreen(repo, state, nav)
                is Screen.TestMessage -> TestMessageScreen(repo, nav, s.prefill)
                is Screen.Monthly -> MonthlyScreen(repo, state, nav, s.month)
                Screen.Email -> EmailScreen(repo, state, nav)
            }
        }
    }
}
