package com.example.personalbudget

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.core.content.ContextCompat
import com.plaid.link.OnLoadCallback
import com.plaid.link.OpenPlaidLink
import com.plaid.link.Plaid
import com.plaid.link.PlaidLinkSession
import com.plaid.link.PlaidSession
import com.plaid.link.configuration.linkTokenConfiguration
import com.plaid.link.result.LinkExit
import com.plaid.link.result.LinkResult
import com.plaid.link.result.LinkSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import kotlin.math.absoluteValue


private val Evergreen = Color(0xFF16302B)
private val DeepEvergreen = Color(0xFF0D211E)
private val Mint = Color(0xFFBCE8D5)
private val Cream = Color(0xFFF5F1E8)
private val Paper = Color(0xFFFFFCF6)
private val Ink = Color(0xFF17211F)
private val MutedInk = Color(0xFF65706B)
private val Amber = Color(0xFFE2A94B)
private val Danger = Color(0xFFC94E45)
private val Success = Color(0xFF2D7A5C)

private val currencyFormatter = NumberFormat.getCurrencyInstance()
private val monthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")
private val shortDateFormatter = DateTimeFormatter.ofPattern("MMM d")

private val allCategories = listOf(
    "Groceries", "Dining", "Housing/Utilities", "Transportation", "Health", "Personal",
    "Entertainment", "Business", "Travel", "Shopping", "Subscriptions", "Education",
    "Home", "Giving", "Savings/Investments", "Family", "Childcare", "Other",
    "Paycheck", "Interest", "Peer-to-peer", "Freelance",
)


data class AccountSummary(
    val id: String,
    val name: String,
    val mask: String?,
    val type: String? = null,
    val subtype: String? = null,
)

data class BankConnection(
    val itemId: String,
    val institutionId: String,
    val institutionName: String,
    val accounts: List<AccountSummary>,
)

data class BudgetCategory(
    val name: String,
    val planned: Double,
    val spent: Double,
    val remaining: Double,
    val progress: Float,
)

data class BudgetTransaction(
    val transactionId: String,
    val date: String,
    val amount: Double,
    val description: String,
    val institutionName: String,
    val accountName: String?,
    val kind: String,
    val category: String,
    val pending: Boolean,
    val needsReview: Boolean,
    val excludeReason: String?,
)

data class AccountBalance(
    val accountId: String,
    val institutionName: String,
    val name: String,
    val mask: String?,
    val type: String?,
    val subtype: String?,
    val currentBalance: Double?,
    val availableBalance: Double?,
)

data class SubscriptionRenewal(
    val key: String,
    val name: String,
    val amount: Double,
    val monthlyCost: Double,
    val cadence: String,
    val nextRenewalDate: String,
    val lastChargeDate: String,
    val occurrenceCount: Int,
    val confidence: String,
    val confirmed: Boolean,
)

data class SubscriptionData(
    val subscriptions: List<SubscriptionRenewal>,
    val monthlyTotal: Double,
    val detectedCount: Int,
    val generatedAt: String?,
)

data class DashboardData(
    val year: Int,
    val month: Int,
    val planned: Double,
    val spent: Double,
    val remaining: Double,
    val income: Double,
    val net: Double,
    val safeToSpendToday: Double,
    val daysRemaining: Int,
    val yearSpent: Double,
    val yearIncome: Double,
    val reviewCount: Int,
    val pendingCount: Int,
    val transferCount: Int,
    val categories: List<BudgetCategory>,
    val recentTransactions: List<BudgetTransaction>,
    val cardPayments: List<BudgetTransaction>,
    val accounts: List<AccountBalance>,
    val lastSyncedAt: String?,
)

enum class AppTab(val label: String) {
    TODAY("Today"),
    TRANSACTIONS("Transactions"),
    BUDGET("Budget"),
    SUBSCRIPTIONS("Subscriptions"),
    ACCOUNTS("Accounts"),
}

data class ScreenState(
    val loading: Boolean = true,
    val syncing: Boolean = false,
    val serverOnline: Boolean = false,
    val environment: String = "production",
    val selectedTab: AppTab = AppTab.TODAY,
    val selectedYear: Int = LocalDate.now().year,
    val selectedMonth: Int = LocalDate.now().monthValue,
    val selectedFilter: String = "all",
    val connections: List<BankConnection> = emptyList(),
    val dashboard: DashboardData? = null,
    val transactions: List<BudgetTransaction> = emptyList(),
    val subscriptionData: SubscriptionData? = null,
    val message: String? = null,
    val darkTheme: Boolean = false,
)


class MainActivity : ComponentActivity() {
    private val api = BudgetApi(BuildConfig.API_BASE_URL, BuildConfig.API_AUTH_TOKEN)
    private val preferences by lazy { getSharedPreferences("personal-budget-cache", MODE_PRIVATE) }
    private var screenState by mutableStateOf(ScreenState())

    private val openLink: ActivityResultLauncher<PlaidSession> =
        registerForActivityResult(OpenPlaidLink()) { result -> handleLinkResult(result) }

    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) BudgetNotificationScheduler.runNow(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restoreCache()
        setContent {
            CinematicBudgetTheme(darkTheme = screenState.darkTheme) {
                CinematicBudgetApp(
                    state = screenState,
                    onTabSelected = { screenState = screenState.copy(selectedTab = it) },
                    onSync = { refreshAll(syncFirst = true) },
                    onMonthDelta = ::changeMonth,
                    onFilterSelected = ::changeFilter,
                    onEditTransaction = ::updateTransaction,
                    onEditBudget = ::updateBudget,
                    onConnect = ::connectAccount,
                    onToggleTheme = {
                        val darkTheme = !screenState.darkTheme
                        preferences.edit().putBoolean("dark_theme", darkTheme).apply()
                        screenState = screenState.copy(darkTheme = darkTheme)
                    },
                )
            }
        }
        BudgetNotificationScheduler.createChannels(this)
        BudgetNotificationScheduler.schedule(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            BudgetNotificationScheduler.runNow(this)
        }
        refreshAll(syncFirst = true)
    }

    private fun restoreCache() {
        runCatching {
            val darkTheme = preferences.getBoolean("dark_theme", false)
            val dashboard = preferences.getString("dashboard", null)?.let { parseDashboard(JSONObject(it)) }
            val connections = preferences.getString("connections", null)?.let { parseConnections(JSONObject(it)).second }.orEmpty()
            val transactions = preferences.getString("transactions", null)?.let { parseTransactions(JSONObject(it)) }.orEmpty()
            val subscriptionData = preferences.getString("subscriptions", null)?.let { parseSubscriptions(JSONObject(it)) }
            screenState = screenState.copy(darkTheme = darkTheme)
            if (dashboard != null) {
                screenState = screenState.copy(
                    loading = false,
                    dashboard = dashboard,
                    connections = connections,
                    transactions = transactions,
                    subscriptionData = subscriptionData,
                    selectedYear = dashboard.year,
                    selectedMonth = dashboard.month,
                    message = "Showing the last saved snapshot while the secure cloud sync reconnects.",
                    darkTheme = darkTheme,
                )
            }
        }
    }

    private fun refreshAll(syncFirst: Boolean = false) {
        screenState = screenState.copy(loading = screenState.dashboard == null, syncing = syncFirst, message = null)
        lifecycleScope.launch {
            runCatching {
                if (syncFirst) api.sync()
                val dashboardJson = api.getDashboard(screenState.selectedYear, screenState.selectedMonth)
                val transactionJson = api.getTransactions(
                    screenState.selectedYear,
                    screenState.selectedMonth,
                    screenState.selectedFilter,
                )
                val connectionJson = api.getConnectionsJson()
                val subscriptionJson = api.getSubscriptions()
                ApiSnapshot(dashboardJson, transactionJson, connectionJson, subscriptionJson)
            }.onSuccess { snapshot ->
                preferences.edit()
                    .putString("dashboard", snapshot.dashboard.toString())
                    .putString("transactions", snapshot.transactions.toString())
                    .putString("connections", snapshot.connections.toString())
                    .putString("subscriptions", snapshot.subscriptions.toString())
                    .apply()
                val connectionData = parseConnections(snapshot.connections)
                screenState = screenState.copy(
                    loading = false,
                    syncing = false,
                    serverOnline = true,
                    environment = connectionData.first,
                    dashboard = parseDashboard(snapshot.dashboard),
                    transactions = parseTransactions(snapshot.transactions),
                    subscriptionData = parseSubscriptions(snapshot.subscriptions),
                    connections = connectionData.second,
                    message = null,
                )
            }.onFailure { error ->
                screenState = screenState.copy(
                    loading = false,
                    syncing = false,
                    serverOnline = false,
                    message = if (screenState.dashboard != null) {
                        "Offline snapshot. Cloud sync will retry automatically when your connection returns."
                    } else {
                        error.message ?: "The private budget service is not reachable."
                    },
                )
            }
        }
    }

    private fun changeMonth(delta: Int) {
        val date = LocalDate.of(screenState.selectedYear, screenState.selectedMonth, 1).plusMonths(delta.toLong())
        screenState = screenState.copy(selectedYear = date.year, selectedMonth = date.monthValue)
        refreshAll()
    }

    private fun changeFilter(filter: String) {
        screenState = screenState.copy(selectedFilter = filter, loading = true)
        lifecycleScope.launch {
            runCatching { api.getTransactions(screenState.selectedYear, screenState.selectedMonth, filter) }
                .onSuccess { json ->
                    preferences.edit().putString("transactions", json.toString()).apply()
                    screenState = screenState.copy(loading = false, serverOnline = true, transactions = parseTransactions(json))
                }
                .onFailure { error ->
                    screenState = screenState.copy(loading = false, message = error.message)
                }
        }
    }

    private fun updateTransaction(transaction: BudgetTransaction, category: String, kind: String) {
        screenState = screenState.copy(loading = true)
        lifecycleScope.launch {
            runCatching { api.updateTransaction(transaction.transactionId, category, kind) }
                .onSuccess { refreshAll() }
                .onFailure { error -> screenState = screenState.copy(loading = false, message = error.message) }
        }
    }

    private fun updateBudget(category: BudgetCategory, plannedAmount: Double) {
        screenState = screenState.copy(loading = true)
        lifecycleScope.launch {
            runCatching {
                api.updateBudget(screenState.selectedYear, screenState.selectedMonth, category.name, plannedAmount)
            }.onSuccess { refreshAll() }
                .onFailure { error -> screenState = screenState.copy(loading = false, message = error.message) }
        }
    }

    private fun connectAccount() {
        screenState = screenState.copy(loading = true, message = "Preparing a secure Plaid session…")
        lifecycleScope.launch {
            runCatching { api.createLinkToken() }
                .onSuccess { token -> preparePlaidLink(token) }
                .onFailure { error -> screenState = screenState.copy(loading = false, message = error.message) }
        }
    }

    private fun preparePlaidLink(token: String) {
        lateinit var session: PlaidLinkSession
        val configuration = linkTokenConfiguration {
            this.token = token
            onLoad = OnLoadCallback {
                screenState = screenState.copy(loading = false, message = null)
                openLink.launch(session)
            }
        }
        session = Plaid.createPlaidLinkSession(this, configuration)
    }

    private fun handleLinkResult(result: LinkResult) {
        when (result) {
            is LinkSuccess -> exchangePublicToken(result)
            is LinkExit -> {
                val message = result.error?.displayMessage ?: result.error?.errorMessage ?: "Bank connection canceled."
                screenState = screenState.copy(loading = false, message = message)
            }
        }
    }

    private fun exchangePublicToken(result: LinkSuccess) {
        val institution = result.metadata.institution
        if (institution == null) {
            screenState = screenState.copy(loading = false, message = "Plaid did not return institution details.")
            return
        }
        val accounts = result.metadata.accounts.map { account ->
            AccountSummary(
                id = account.id,
                name = account.name ?: "Account",
                mask = account.mask,
                type = account.subtype.accountType.json,
                subtype = account.subtype.json,
            )
        }
        lifecycleScope.launch {
            runCatching {
                api.exchangePublicToken(result.publicToken, institution.id, institution.name, accounts)
            }.onSuccess { refreshAll(syncFirst = true) }
                .onFailure { error -> screenState = screenState.copy(loading = false, message = error.message) }
        }
    }
}


private data class ApiSnapshot(
    val dashboard: JSONObject,
    val transactions: JSONObject,
    val connections: JSONObject,
    val subscriptions: JSONObject,
)

internal class BudgetApi(private val baseUrl: String, private val authToken: String) {
    suspend fun createLinkToken(): String = withContext(Dispatchers.IO) {
        request("POST", "/api/link-token").getString("link_token")
    }

    suspend fun sync(): JSONObject = withContext(Dispatchers.IO) { request("POST", "/api/sync") }

    suspend fun getDashboard(year: Int, month: Int): JSONObject = withContext(Dispatchers.IO) {
        request("GET", "/api/dashboard?year=$year&month=$month")
    }

    suspend fun getTransactions(year: Int, month: Int, filter: String): JSONObject = withContext(Dispatchers.IO) {
        request("GET", "/api/transactions?year=$year&month=$month&filter=$filter&limit=500")
    }

    suspend fun getConnectionsJson(): JSONObject = withContext(Dispatchers.IO) {
        request("GET", "/api/connections")
    }

    suspend fun getSubscriptions(): JSONObject = withContext(Dispatchers.IO) {
        request("GET", "/api/subscriptions")
    }

    suspend fun getWeeklySummary(): JSONObject = withContext(Dispatchers.IO) {
        request("GET", "/api/weekly-summary")
    }

    suspend fun updateTransaction(transactionId: String, category: String, kind: String) = withContext(Dispatchers.IO) {
        request(
            "PATCH",
            "/api/transactions/${java.net.URLEncoder.encode(transactionId, "UTF-8")}",
            JSONObject().put("category", category).put("kind", kind),
        )
    }

    suspend fun updateBudget(year: Int, month: Int, category: String, amount: Double) = withContext(Dispatchers.IO) {
        request(
            "PUT",
            "/api/budgets",
            JSONObject().put("year", year).put("month", month).put("category", category).put("planned_amount", amount),
        )
    }

    suspend fun exchangePublicToken(
        publicToken: String,
        institutionId: String,
        institutionName: String,
        accounts: List<AccountSummary>,
    ) = withContext(Dispatchers.IO) {
        val accountJson = JSONArray()
        accounts.forEach { account ->
            accountJson.put(
                JSONObject()
                    .put("id", account.id)
                    .put("name", account.name)
                    .put("mask", account.mask ?: JSONObject.NULL)
                    .put("type", account.type ?: JSONObject.NULL)
                    .put("subtype", account.subtype ?: JSONObject.NULL)
            )
        }
        request(
            "POST",
            "/api/exchange-public-token",
            JSONObject()
                .put("public_token", publicToken)
                .put("institution_id", institutionId)
                .put("institution_name", institutionName)
                .put("accounts", accountJson),
        )
    }

    private fun request(method: String, path: String, body: JSONObject? = null): JSONObject {
        val connection = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8_000
            readTimeout = if (path == "/api/sync") 120_000 else 30_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $authToken")
            setRequestProperty("User-Agent", "PersonalBudgetAndroid/${BuildConfig.VERSION_NAME}")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                outputStream.bufferedWriter().use { it.write(body.toString()) }
            }
        }
        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = if (text.isBlank()) JSONObject() else JSONObject(text)
            if (status !in 200..299) {
                throw IllegalStateException(json.optString("message").ifBlank { "Budget service request failed ($status)." })
            }
            json
        } finally {
            connection.disconnect()
        }
    }
}


private fun parseConnections(json: JSONObject): Pair<String, List<BankConnection>> {
    val array = json.optJSONArray("connections") ?: JSONArray()
    val connections = buildList {
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val accountArray = item.optJSONArray("accounts") ?: JSONArray()
            val accounts = buildList {
                for (accountIndex in 0 until accountArray.length()) {
                    val account = accountArray.getJSONObject(accountIndex)
                    add(
                        AccountSummary(
                            id = account.optString("id", account.optString("account_id")),
                            name = account.optString("name", "Account"),
                            mask = account.optNullableString("mask"),
                            type = account.optNullableString("type"),
                            subtype = account.optNullableString("subtype"),
                        )
                    )
                }
            }
            add(
                BankConnection(
                    itemId = item.optString("item_id"),
                    institutionId = item.optString("institution_id"),
                    institutionName = item.optString("institution_name"),
                    accounts = accounts,
                )
            )
        }
    }
    return json.optString("environment", "production") to connections
}

private fun parseDashboard(json: JSONObject): DashboardData {
    val categories = json.optJSONArray("categories").toObjectList { item ->
        BudgetCategory(
            name = item.optString("category"),
            planned = item.optDouble("planned"),
            spent = item.optDouble("spent"),
            remaining = item.optDouble("remaining"),
            progress = item.optDouble("progress").toFloat(),
        )
    }
    val accounts = json.optJSONArray("accounts").toObjectList { item ->
        AccountBalance(
            accountId = item.optString("account_id"),
            institutionName = item.optString("institution_name"),
            name = item.optString("name"),
            mask = item.optNullableString("mask"),
            type = item.optNullableString("type"),
            subtype = item.optNullableString("subtype"),
            currentBalance = item.optNullableDouble("current_balance"),
            availableBalance = item.optNullableDouble("available_balance"),
        )
    }
    return DashboardData(
        year = json.optInt("year"),
        month = json.optInt("month"),
        planned = json.optDouble("planned"),
        spent = json.optDouble("spent"),
        remaining = json.optDouble("remaining"),
        income = json.optDouble("income"),
        net = json.optDouble("net"),
        safeToSpendToday = json.optDouble("safe_to_spend_today"),
        daysRemaining = json.optInt("days_remaining"),
        yearSpent = json.optDouble("year_spent"),
        yearIncome = json.optDouble("year_income"),
        reviewCount = json.optInt("review_count"),
        pendingCount = json.optInt("pending_count"),
        transferCount = json.optInt("transfer_count"),
        categories = categories,
        recentTransactions = parseTransactionArray(json.optJSONArray("recent_transactions")),
        cardPayments = parseTransactionArray(json.optJSONArray("card_payments")),
        accounts = accounts,
        lastSyncedAt = json.optNullableString("last_synced_at"),
    )
}

private fun parseTransactions(json: JSONObject): List<BudgetTransaction> =
    parseTransactionArray(json.optJSONArray("transactions"))

internal fun parseSubscriptions(json: JSONObject): SubscriptionData {
    val subscriptions = json.optJSONArray("subscriptions").toObjectList { item ->
        SubscriptionRenewal(
            key = item.optString("key"),
            name = item.optString("name", "Subscription"),
            amount = item.optDouble("amount"),
            monthlyCost = item.optDouble("monthly_cost"),
            cadence = item.optString("cadence", "monthly"),
            nextRenewalDate = item.optString("next_renewal_date"),
            lastChargeDate = item.optString("last_charge_date"),
            occurrenceCount = item.optInt("occurrence_count"),
            confidence = item.optString("confidence", "medium"),
            confirmed = item.optBoolean("confirmed"),
        )
    }
    return SubscriptionData(
        subscriptions = subscriptions,
        monthlyTotal = json.optDouble("monthly_total"),
        detectedCount = json.optInt("detected_count", subscriptions.size),
        generatedAt = json.optNullableString("generated_at"),
    )
}

private fun parseTransactionArray(array: JSONArray?): List<BudgetTransaction> {
    if (array == null) return emptyList()
    return buildList {
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            add(
                BudgetTransaction(
                    transactionId = item.optString("transaction_id"),
                    date = item.optString("date"),
                    amount = item.optDouble("amount"),
                    description = item.optString("description", "Transaction"),
                    institutionName = item.optString("institution_name"),
                    accountName = item.optNullableString("account_name"),
                    kind = item.optString("kind"),
                    category = item.optString("category"),
                    pending = item.optBoolean("pending"),
                    needsReview = item.optBoolean("needs_review"),
                    excludeReason = item.optNullableString("exclude_reason"),
                )
            )
        }
    }
}

private inline fun <T> JSONArray?.toObjectList(transform: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    return buildList {
        for (index in 0 until this@toObjectList.length()) add(transform(this@toObjectList.getJSONObject(index)))
    }
}

private fun JSONObject.optNullableString(name: String): String? {
    if (!has(name) || isNull(name)) return null
    return optString(name).takeIf { it.isNotBlank() }
}

private fun JSONObject.optNullableDouble(name: String): Double? {
    if (!has(name) || isNull(name)) return null
    return optDouble(name)
}


@Composable
private fun PersonalBudgetTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            primary = Evergreen,
            onPrimary = Color.White,
            secondary = Amber,
            background = Cream,
            surface = Paper,
            onSurface = Ink,
        ),
        content = content,
    )
}

@Composable
private fun PersonalBudgetApp(
    state: ScreenState,
    onTabSelected: (AppTab) -> Unit,
    onSync: () -> Unit,
    onMonthDelta: (Int) -> Unit,
    onFilterSelected: (String) -> Unit,
    onEditTransaction: (BudgetTransaction, String, String) -> Unit,
    onEditBudget: (BudgetCategory, Double) -> Unit,
    onConnect: () -> Unit,
) {
    var editingTransaction by remember { mutableStateOf<BudgetTransaction?>(null) }
    var editingBudget by remember { mutableStateOf<BudgetCategory?>(null) }
    Scaffold(
        containerColor = Cream,
        bottomBar = {
            NavigationBar(containerColor = Paper, modifier = Modifier.navigationBarsPadding()) {
                AppTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = state.selectedTab == tab,
                        onClick = { onTabSelected(tab) },
                        icon = { Text(tab.label.take(1), fontWeight = FontWeight.Bold) },
                        label = { Text(tab.label, fontSize = 11.sp) },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            AppHeader(state, onSync, onMonthDelta)
            if (state.message != null) {
                MessageBanner(state.message, state.serverOnline)
            }
            when (state.selectedTab) {
                AppTab.TODAY -> TodayScreen(state, onReview = {
                    onTabSelected(AppTab.TRANSACTIONS)
                    onFilterSelected("review")
                })
                AppTab.TRANSACTIONS -> TransactionsScreen(
                    state = state,
                    onFilterSelected = onFilterSelected,
                    onEdit = { editingTransaction = it },
                )
                AppTab.BUDGET -> BudgetScreen(state, onEdit = { editingBudget = it })
                AppTab.SUBSCRIPTIONS -> BudgetScreen(state, onEdit = { editingBudget = it })
                AppTab.ACCOUNTS -> AccountsScreen(state, onConnect)
            }
        }
    }

    editingTransaction?.let { transaction ->
        TransactionEditDialog(
            transaction = transaction,
            onDismiss = { editingTransaction = null },
            onSave = { category, kind ->
                editingTransaction = null
                onEditTransaction(transaction, category, kind)
            },
        )
    }
    editingBudget?.let { category ->
        BudgetEditDialog(
            category = category,
            onDismiss = { editingBudget = null },
            onSave = { amount ->
                editingBudget = null
                onEditBudget(category, amount)
            },
        )
    }
}

@Composable
private fun AppHeader(state: ScreenState, onSync: () -> Unit, onMonthDelta: (Int) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.linearGradient(listOf(DeepEvergreen, Evergreen, Color(0xFF245048))))
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("PERSONAL BUDGET", color = Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text(
                    LocalDate.of(state.selectedYear, state.selectedMonth, 1).format(monthFormatter),
                    color = Color.White,
                    fontSize = 23.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Button(
                onClick = onSync,
                enabled = !state.syncing,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.13f)),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                if (state.syncing) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (state.syncing) "Syncing" else "Sync", color = Color.White)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onMonthDelta(-1) }) { Text("‹ Previous", color = Mint) }
            StatusPill(state)
            TextButton(onClick = { onMonthDelta(1) }) { Text("Next ›", color = Mint) }
        }
    }
}

@Composable
private fun StatusPill(state: ScreenState) {
    val label = if (state.serverOnline) state.environment.uppercase() else "OFFLINE CACHE"
    val dot = if (state.serverOnline) Mint else Amber
    Row(
        modifier = Modifier.background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(dot, CircleShape))
        Text(label, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MessageBanner(message: String, online: Boolean) {
    Surface(color = if (online) Color(0xFFFFF0CC) else Color(0xFFFFE2C1)) {
        Text(message, color = Ink, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 9.dp))
    }
}

@Composable
private fun TodayScreen(state: ScreenState, onReview: () -> Unit) {
    val data = state.dashboard
    if (data == null) {
        LoadingOrEmpty(state.loading, "Sync your accounts to build the ${state.selectedYear} dashboard.")
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { SafeToSpendCard(data) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("Spent", money(data.spent), "of ${money(data.planned)}", Modifier.weight(1f))
                MetricCard("Income", money(data.income), "Net ${signedMoney(data.net)}", Modifier.weight(1f))
            }
        }
        if (data.reviewCount > 0) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onReview),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF0CC)),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${data.reviewCount} transactions need a quick look", fontWeight = FontWeight.Bold, color = Ink)
                        Text("Tap to categorize ambiguous merchants", color = MutedInk, fontSize = 13.sp)
                    }
                }
            }
        }
        if (data.pendingCount > 0) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFE4F0EA)),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${data.pendingCount} pending transactions", fontWeight = FontWeight.Bold, color = Evergreen)
                        Text("Purchases and refunds are already reserved in this budget; pending income waits until it posts.", color = MutedInk, fontSize = 13.sp)
                    }
                }
            }
        }
        item { SectionTitle("Category pace", "Tap Budget to adjust targets") }
        items(data.categories.filter { it.planned > 0 || it.spent != 0.0 }.take(8)) { category ->
            CategoryProgress(category)
        }
        if (data.cardPayments.isNotEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE4F0EA)), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("Card payoff confirmed", color = Evergreen, fontWeight = FontWeight.Bold)
                        data.cardPayments.take(2).forEach { payment ->
                            Text("${payment.description}: ${money(payment.amount.absoluteValue)} · not counted twice", color = MutedInk, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        item { SectionTitle("Recent activity", "Transfers and payoffs stay neutral") }
        items(data.recentTransactions.take(8)) { TransactionRow(it, onClick = null) }
        item {
            Text(
                "${data.year} so far · ${money(data.yearIncome)} in · ${money(data.yearSpent)} counted out",
                color = MutedInk,
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun SafeToSpendCard(data: DashboardData) {
    Card(colors = CardDefaults.cardColors(containerColor = Evergreen), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("TODAY'S BUDGET PACE", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Text(money(data.safeToSpendToday), color = Color.White, fontSize = 42.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (data.daysRemaining > 0) "of unspent category targets per remaining day" else "month complete",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 13.sp,
            )
            Text(
                "${signedMoney(data.remaining)} left in this month's category plan",
                color = if (data.remaining >= 0) Mint else Color(0xFFFFB0A8),
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun MetricCard(title: String, value: String, detail: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title.uppercase(), color = MutedInk, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text(value, color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = MutedInk, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CategoryProgress(category: BudgetCategory, clickable: (() -> Unit)? = null) {
    Column(
        modifier = Modifier.fillMaxWidth().then(if (clickable != null) Modifier.clickable(onClick = clickable) else Modifier),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(category.name, color = Ink, fontWeight = FontWeight.Medium)
            Text("${money(category.spent)} / ${money(category.planned)}", color = if (category.remaining >= 0) MutedInk else Danger, fontSize = 12.sp)
        }
        LinearProgressIndicator(
            progress = { category.progress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(7.dp),
            color = if (category.progress <= 1f) Evergreen else Danger,
            trackColor = Color(0xFFDDE1DC),
        )
    }
}

@Composable
private fun TransactionsScreen(
    state: ScreenState,
    onFilterSelected: (String) -> Unit,
    onEdit: (BudgetTransaction) -> Unit,
) {
    val filters = listOf("all" to "All", "review" to "Review", "spending" to "Spending", "income" to "Income", "transfers" to "Neutral")
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            filters.forEach { (key, label) ->
                FilterChip(selected = state.selectedFilter == key, onClick = { onFilterSelected(key) }, label = { Text(label) })
            }
        }
        if (state.transactions.isEmpty()) {
            LoadingOrEmpty(state.loading, if (state.selectedFilter == "review") "No posted transactions need review this month." else "No transactions in this view.")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                item { Text("Tap a transaction to correct its category or counting rule.", color = MutedInk, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp)) }
                items(state.transactions, key = { it.transactionId }) { transaction ->
                    TransactionRow(transaction) { onEdit(transaction) }
                }
            }
        }
    }
}

@Composable
private fun TransactionRow(transaction: BudgetTransaction, onClick: (() -> Unit)?) {
    val neutral = transaction.kind in setOf("transfer", "card_payment", "ignored")
    val amountColor = when {
        neutral -> MutedInk
        transaction.kind == "income" || transaction.kind == "refund" -> Success
        else -> Ink
    }
    Card(
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        colors = CardDefaults.cardColors(containerColor = Paper),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).background(if (transaction.needsReview) Amber else Evergreen.copy(alpha = 0.12f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(transaction.category.take(1).uppercase(), color = if (transaction.needsReview) Ink else Evergreen, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(transaction.description, color = Ink, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${formatDate(transaction.date)} · ${transaction.category}${if (transaction.pending) " · pending" else ""}",
                    color = MutedInk,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
                if (neutral && transaction.excludeReason != null) {
                    Text("Not in totals", color = Success, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                when (transaction.kind) {
                    "income" -> "+${money(transaction.amount.absoluteValue)}"
                    "refund" -> "−${money(transaction.amount.absoluteValue)}"
                    else -> money(transaction.amount.absoluteValue)
                },
                color = amountColor,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun BudgetScreen(state: ScreenState, onEdit: (BudgetCategory) -> Unit) {
    val data = state.dashboard
    if (data == null) {
        LoadingOrEmpty(state.loading, "No budget loaded.")
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("Planned", money(data.planned), "This month", Modifier.weight(1f))
                MetricCard("Remaining", signedMoney(data.remaining), "Posted + pending", Modifier.weight(1f))
            }
        }
        item { SectionTitle("Monthly category targets", "Tap any row to edit") }
        items(data.categories) { category ->
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onEdit(category) },
                colors = CardDefaults.cardColors(containerColor = Paper),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.padding(15.dp)) {
                    CategoryProgress(category)
                    Spacer(Modifier.height(5.dp))
                    Text("${signedMoney(category.remaining)} remaining", color = if (category.remaining >= 0) Success else Danger, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun AccountsScreen(state: ScreenState, onConnect: () -> Unit) {
    val dashboardAccounts = state.dashboard?.accounts.orEmpty()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Connected accounts", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Balances are context only; transfers and card payoffs do not inflate the budget.", color = MutedInk, fontSize = 13.sp)
        }
        items(dashboardAccounts, key = { it.accountId }) { account ->
            Card(colors = CardDefaults.cardColors(containerColor = Paper), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.fillMaxWidth().padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).background(Evergreen, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                        Text(account.institutionName.take(1), color = Mint, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(account.name, color = Ink, fontWeight = FontWeight.Bold)
                        Text("${account.institutionName} · ${account.mask?.let { "•••• $it" } ?: "Connected"}", color = MutedInk, fontSize = 11.sp)
                    }
                    account.currentBalance?.let { Text(money(it), color = Ink, fontWeight = FontWeight.Bold) }
                }
            }
        }
        item {
            Button(
                onClick = onConnect,
                enabled = state.serverOnline && !state.loading,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("Connect another institution") }
        }
        item {
            Text(
                "${state.connections.size} Plaid Items connected. Do not reconnect an existing bank unless it specifically asks for update mode.",
                color = MutedInk,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun TransactionEditDialog(
    transaction: BudgetTransaction,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var selectedCategory by remember(transaction.transactionId) { mutableStateOf(transaction.category) }
    var selectedKind by remember(transaction.transactionId) { mutableStateOf(transaction.kind) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Review transaction") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(transaction.description, fontWeight = FontWeight.Bold, color = Ink)
                Text("${formatDate(transaction.date)} · ${money(transaction.amount.absoluteValue)}", color = MutedInk)
                Text("How should it count?", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf("expense" to "Expense", "income" to "Income", "transfer" to "Transfer", "ignored" to "Ignore").forEach { (key, label) ->
                        FilterChip(selected = selectedKind == key, onClick = { selectedKind = key }, label = { Text(label) })
                    }
                }
                Text("Category", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                LazyColumn(Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(allCategories) { category ->
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            label = { Text(category) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(selectedCategory, selectedKind) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun BudgetEditDialog(category: BudgetCategory, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var value by remember(category.name) { mutableStateOf("%.2f".format(category.planned)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(category.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Set the planned amount for this month. Purchases reserve it immediately, including pending card charges.", color = MutedInk, fontSize = 13.sp)
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.filter { char -> char.isDigit() || char == '.' } },
                    label = { Text("Monthly target") },
                    prefix = { Text("$") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { value.toDoubleOrNull()?.let(onSave) }, enabled = value.toDoubleOrNull() != null) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SectionTitle(title: String, detail: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        Text(title, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(detail, color = MutedInk, fontSize = 10.sp)
    }
}

@Composable
private fun LoadingOrEmpty(loading: Boolean, message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (loading) CircularProgressIndicator(color = Evergreen) else Text(message, color = MutedInk)
    }
}

private fun money(value: Double): String = currencyFormatter.format(value)

private fun signedMoney(value: Double): String =
    if (value >= 0) "+${money(value)}" else "−${money(value.absoluteValue)}"

private fun formatDate(value: String): String = runCatching {
    LocalDate.parse(value).format(shortDateFormatter)
}.getOrDefault(value)
