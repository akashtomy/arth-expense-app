package com.arth.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
    data object Payments : Screen
    data class Txn(val id: String) : Screen
    data object BudgetSuggest : Screen
    data object Investments : Screen
    data object WhatsNew : Screen
    data object Menu : Screen
    data object Notifications : Screen
    data object Categories : Screen
    data object DailySummary : Screen
    data class AccountList(val group: AccountGroup) : Screen
}

/** What the Payments tab shows, besides the month (shared with Home). */
data class PaymentFilter(
    val kind: com.arth.core.engine.TxnQuery.Kind = com.arth.core.engine.TxnQuery.Kind.ALL,
    val categories: Set<String> = emptySet(),
    val text: String = "",
    val accountId: String? = null,
    /** Within the single chosen category; "" = none set. */
    val subcategory: String? = null,
    /** A quarter or a year, when opened from a quarterly or yearly budget. */
    val span: com.arth.core.engine.Span? = null,
)

/** Everything a screen needs: current data, the repository, and navigation. */
class Nav(private val stack: MutableList<Screen>) {
    /** Month picked on Home or Payments; both screens follow it. */
    var month by mutableStateOf(java.time.YearMonth.now())
    var paymentFilter by mutableStateOf(PaymentFilter())
    /** Month, quarter or year on the Budget tab, kept while moving between tabs. */
    var budgetView by mutableStateOf(com.arth.core.BudgetPeriod.MONTH)
    /** One-line message to show on the next screen (e.g. "3 budgets updated"). */
    var flash by mutableStateOf<String?>(null)

    /** Opens the Payments tab for a month with a filter. */
    fun payments(month: java.time.YearMonth, filter: PaymentFilter = PaymentFilter()) {
        this.month = month
        paymentFilter = filter
        replaceAll(Screen.Payments)
    }

    /** Payments opened from another screen (a budget line): Back returns there. */
    fun paymentsFrom(month: java.time.YearMonth, filter: PaymentFilter) {
        this.month = month
        paymentFilter = filter
        go(Screen.Payments)
    }

    val current: Screen get() = stack.last()
    fun go(s: Screen) { stack.add(s) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun replaceAll(s: Screen) { stack.clear(); stack.add(s) }
    val canGoBack: Boolean get() = stack.size > 1
}

private data class Tab(val screen: Screen, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Screen.Home, "Home", Icons.Filled.Home),
    Tab(Screen.Payments, "Payments", Icons.Filled.List),
    Tab(Screen.Budget, "Budget", Icons.Filled.DateRange),
    Tab(Screen.Insights, "Insights", Icons.Filled.Star),
    Tab(Screen.Tax, "Tax", Icons.Filled.Info),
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
                is Screen.Review -> if (s.txnId == null) ReviewQueueScreen(repo, state, nav) else ReviewScreen(repo, state, nav, s.txnId)
                is Screen.AlertDetail -> AlertScreen(repo, state, nav, s.id)
                Screen.Alerts -> AlertsListScreen(state, nav)
                Screen.AllTxns -> PaymentsScreen(repo, state, nav)
                Screen.TaxProfileEdit -> TaxProfileScreen(repo, state, nav)
                is Screen.TestMessage -> TestMessageScreen(repo, nav, s.prefill)
                is Screen.Monthly -> MonthlyScreen(repo, state, nav, s.month)
                Screen.Email -> EmailScreen(repo, state, nav)
                Screen.Payments -> PaymentsScreen(repo, state, nav)
                is Screen.Txn -> TxnDetailScreen(repo, state, nav, s.id)
                Screen.BudgetSuggest -> BudgetSuggestScreen(repo, state, nav)
                Screen.Investments -> InvestmentsScreen(repo, state, nav)
                Screen.WhatsNew -> WhatsNewScreen(repo, state, nav)
                Screen.Menu -> MenuScreen(repo, state, nav)
                Screen.Notifications -> NotificationsScreen(repo, state, nav)
                Screen.Categories -> CategoriesScreen(repo, state, nav)
                Screen.DailySummary -> PrivacyScreen(repo, state, nav, resumeTick, SettingsPart.SUMMARY)
                is Screen.AccountList -> AccountListScreen(repo, state, nav, s.group)
            }
        }
    }
}
