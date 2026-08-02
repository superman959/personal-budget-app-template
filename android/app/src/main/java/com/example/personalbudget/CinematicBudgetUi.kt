package com.example.personalbudget

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.absoluteValue


private val Night = Color(0xFF061714)
private val Forest = Color(0xFF123E34)
private val Jade = Color(0xFF287C67)
private val MintLight = Color(0xFFC9EBDD)
private val Pearl = Color(0xFFF8F6EF)
private val PaperLight = Color(0xFFFFFDF8)
private val InkLight = Color(0xFF13201D)
private val MutedLight = Color(0xFF68756F)
private val Champagne = Color(0xFFD2B66F)
private val Coral = Color(0xFFD7685E)
private val Sky = Color(0xFF5F91A8)

private val CinematicLightColors = lightColorScheme(
    primary = Forest,
    onPrimary = Color.White,
    secondary = Champagne,
    onSecondary = Night,
    background = Pearl,
    onBackground = InkLight,
    surface = PaperLight,
    onSurface = InkLight,
    surfaceVariant = Color(0xFFE7F0EA),
    onSurfaceVariant = MutedLight,
    outline = Color(0xFFCBD6CF),
    error = Coral,
)

private val CinematicDarkColors = darkColorScheme(
    primary = Color(0xFF9FE1C5),
    onPrimary = Night,
    secondary = Color(0xFFE2C77F),
    onSecondary = Night,
    background = Night,
    onBackground = Color(0xFFF4F4EB),
    surface = Color(0xFF0E2520),
    onSurface = Color(0xFFF4F4EB),
    surfaceVariant = Color(0xFF18362F),
    onSurfaceVariant = Color(0xFFB8C9C1),
    outline = Color(0xFF3E5C54),
    error = Color(0xFFFF8B80),
)

private val cinematicCurrency = NumberFormat.getCurrencyInstance()
private val cinematicMonth = DateTimeFormatter.ofPattern("MMMM yyyy")
private val cinematicShortDate = DateTimeFormatter.ofPattern("MMM d")

private val cinematicCategories = listOf(
    "Groceries", "Dining", "Housing/Utilities", "Transportation", "Health", "Personal",
    "Entertainment", "Business", "Travel", "Shopping", "Subscriptions", "Education",
    "Home", "Giving", "Savings/Investments", "Family", "Childcare", "Other",
    "Paycheck", "Interest", "Peer-to-peer", "Freelance",
)


@Composable
fun CinematicBudgetTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) CinematicDarkColors else CinematicLightColors,
        content = content,
    )
}


@Composable
fun CinematicBudgetApp(
    state: ScreenState,
    onTabSelected: (AppTab) -> Unit,
    onSync: () -> Unit,
    onMonthDelta: (Int) -> Unit,
    onFilterSelected: (String) -> Unit,
    onEditTransaction: (BudgetTransaction, String, String) -> Unit,
    onEditBudget: (BudgetCategory, Double) -> Unit,
    onConnect: () -> Unit,
    onToggleTheme: () -> Unit,
) {
    var editingTransaction by remember { mutableStateOf<BudgetTransaction?>(null) }
    var editingBudget by remember { mutableStateOf<BudgetCategory?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            CinematicBottomBar(
                selected = state.selectedTab,
                onSelected = onTabSelected,
            )
        },
    ) { scaffoldPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPadding)
                .background(MaterialTheme.colorScheme.background),
        ) {
            CinematicHeader(
                state = state,
                onSync = onSync,
                onMonthDelta = onMonthDelta,
                onToggleTheme = onToggleTheme,
            )
            AnimatedVisibility(
                visible = state.message != null,
                enter = fadeIn(tween(250)),
                exit = fadeOut(tween(180)),
            ) {
                state.message?.let { CinematicMessage(it, state.serverOnline) }
            }
            Crossfade(
                targetState = state.selectedTab,
                animationSpec = tween(320),
                label = "screen",
                modifier = Modifier.weight(1f),
            ) { tab ->
                when (tab) {
                    AppTab.TODAY -> CinematicTodayScreen(
                        state = state,
                        onReview = {
                            onTabSelected(AppTab.TRANSACTIONS)
                            onFilterSelected("review")
                        },
                    )
                    AppTab.TRANSACTIONS -> CinematicTransactionsScreen(
                        state = state,
                        onFilterSelected = onFilterSelected,
                        onEdit = { editingTransaction = it },
                    )
                    AppTab.BUDGET -> CinematicBudgetScreen(
                        state = state,
                        onEdit = { editingBudget = it },
                    )
                    AppTab.SUBSCRIPTIONS -> CinematicSubscriptionsScreen(state)
                    AppTab.ACCOUNTS -> CinematicAccountsScreen(state, onConnect)
                }
            }
        }
    }

    editingTransaction?.let { transaction ->
        CinematicTransactionDialog(
            transaction = transaction,
            onDismiss = { editingTransaction = null },
            onSave = { category, kind ->
                editingTransaction = null
                onEditTransaction(transaction, category, kind)
            },
        )
    }
    editingBudget?.let { category ->
        CinematicBudgetDialog(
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
private fun CinematicHeader(
    state: ScreenState,
    onSync: () -> Unit,
    onMonthDelta: (Int) -> Unit,
    onToggleTheme: () -> Unit,
) {
    val dark = state.darkTheme
    val foreground = if (dark) Color.White else Night
    val muted = foreground.copy(alpha = 0.62f)
    val rotation by animateFloatAsState(
        targetValue = if (state.syncing) 360f else 0f,
        animationSpec = tween(800),
        label = "sync rotation",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(bottomStart = 34.dp, bottomEnd = 34.dp)),
    ) {
        Image(
            painter = painterResource(
                if (dark) R.drawable.budget_ambient_v1 else R.drawable.budget_ambient_light_v1
            ),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    if (dark) {
                        Brush.verticalGradient(
                            listOf(Night.copy(alpha = 0.28f), Night.copy(alpha = 0.82f))
                        )
                    } else {
                        Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.18f), Pearl.copy(alpha = 0.72f))
                        )
                    }
                )
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CinematicMark(dark = dark)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            "PERSONAL",
                            color = foreground,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 2.sp,
                        )
                        Text("PRIVATE LEDGER", color = muted, fontSize = 9.sp, letterSpacing = 1.2.sp)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HeaderIconButton(onClick = onToggleTheme, foreground = foreground) {
                        Icon(
                            if (dark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = "Toggle theme",
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    HeaderIconButton(onClick = onSync, foreground = foreground, enabled = !state.syncing) {
                        Icon(
                            Icons.Rounded.Sync,
                            contentDescription = "Sync",
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = if (state.syncing) rotation else 0f },
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { onMonthDelta(-1) }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.ChevronLeft, "Previous month", tint = foreground)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            LocalDate.of(state.selectedYear, state.selectedMonth, 1).format(cinematicMonth),
                            color = foreground,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Light,
                            letterSpacing = (-0.5).sp,
                        )
                        Text(
                            if (state.serverOnline) "LIVE FINANCIAL PULSE" else "SAVED FINANCIAL PULSE",
                            color = muted,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.4.sp,
                        )
                    }
                    IconButton(onClick = { onMonthDelta(1) }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.ChevronRight, "Next month", tint = foreground)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Surface(
                        color = if (dark) Color.White.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.68f),
                        shape = RoundedCornerShape(50),
                        shadowElevation = if (dark) 0.dp else 2.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .background(
                                        if (state.serverOnline) Jade else Champagne,
                                        CircleShape,
                                    )
                            )
                            Text(
                                if (state.serverOnline) state.environment.uppercase() else "OFFLINE CACHE",
                                color = foreground,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun HeaderIconButton(
    onClick: () -> Unit,
    foreground: Color,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.size(42.dp).clickable(enabled = enabled, onClick = onClick),
        color = foreground.copy(alpha = 0.08f),
        shape = CircleShape,
        border = androidx.compose.foundation.BorderStroke(1.dp, foreground.copy(alpha = 0.10f)),
        contentColor = foreground,
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}


@Composable
private fun CinematicMark(dark: Boolean) {
    val background = if (dark) Color.White.copy(alpha = 0.12f) else Forest
    val line = if (dark) Color(0xFFB9EAD6) else Color(0xFFD4F0E4)
    Box(
        modifier = Modifier.size(38.dp).background(background, RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(23.dp)) {
            drawArc(
                color = line,
                startAngle = 38f,
                sweepAngle = 274f,
                useCenter = false,
                style = Stroke(width = size.width * 0.18f, cap = StrokeCap.Round),
            )
            drawCircle(
                color = Champagne,
                radius = size.width * 0.09f,
                center = Offset(size.width * 0.73f, size.height * 0.73f),
            )
        }
    }
}


@Composable
private fun CinematicBottomBar(selected: AppTab, onSelected: (AppTab) -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
            shape = RoundedCornerShape(26.dp),
            shadowElevation = 18.dp,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
            ),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(7.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                AppTab.entries.forEach { tab ->
                    val active = tab == selected
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .clickable { onSelected(tab) },
                        color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                        contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = RoundedCornerShape(19.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(tabIcon(tab), tab.label, modifier = Modifier.size(20.dp))
                            AnimatedVisibility(active) {
                                Row {
                                    Spacer(Modifier.width(7.dp))
                                    Text(navLabel(tab), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


private fun tabIcon(tab: AppTab): ImageVector = when (tab) {
    AppTab.TODAY -> Icons.Rounded.AutoAwesome
    AppTab.TRANSACTIONS -> Icons.AutoMirrored.Rounded.ReceiptLong
    AppTab.BUDGET -> Icons.Rounded.DonutLarge
    AppTab.SUBSCRIPTIONS -> Icons.Rounded.Subscriptions
    AppTab.ACCOUNTS -> Icons.Rounded.AccountBalanceWallet
}

private fun navLabel(tab: AppTab): String = when (tab) {
    AppTab.TODAY -> "Today"
    AppTab.TRANSACTIONS -> "Activity"
    AppTab.BUDGET -> "Budget"
    AppTab.SUBSCRIPTIONS -> "Subs"
    AppTab.ACCOUNTS -> "Accounts"
}


@Composable
private fun CinematicMessage(message: String, online: Boolean) {
    Surface(
        color = if (online) MaterialTheme.colorScheme.secondary.copy(alpha = 0.20f)
        else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(
                if (online) Icons.Rounded.CheckCircle else Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = if (online) Jade else Champagne,
                modifier = Modifier.size(18.dp),
            )
            Text(message, color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp)
        }
    }
}


@Composable
private fun CinematicTodayScreen(state: ScreenState, onReview: () -> Unit) {
    val data = state.dashboard
    if (data == null) {
        CinematicLoading(state.loading, "Sync your accounts to reveal your financial pulse.")
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column {
                    Text(
                        "Your month, in motion",
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Every dollar, without the double counting",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
                Text(
                    if (state.serverOnline) "SYNCED\nNOW" else "SAVED\nSNAPSHOT",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End,
                    letterSpacing = 0.7.sp,
                )
            }
        }

        item { BudgetRunwayCard(data, state.darkTheme) }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowMetric(
                    label = "SPENT",
                    value = cinematicMoney(data.spent),
                    detail = "of ${cinematicMoney(data.planned)}",
                    icon = Icons.Rounded.ArrowUpward,
                    accent = Coral,
                    modifier = Modifier.weight(1f),
                )
                FlowMetric(
                    label = "INCOME",
                    value = cinematicMoney(data.income),
                    detail = "net ${cinematicSignedMoney(data.net)}",
                    icon = Icons.Rounded.ArrowDownward,
                    accent = Jade,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (data.reviewCount > 0 || data.pendingCount > 0) {
            item { AttentionCard(data, onReview) }
        }

        item { CinematicSectionTitle("Category rhythm", "YOUR FASTEST SIGNALS") }

        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(11.dp),
                contentPadding = PaddingValues(end = 8.dp),
            ) {
                items(
                    data.categories
                        .filter { it.planned > 0 || it.spent != 0.0 }
                        .sortedByDescending { it.progress }
                        .take(7),
                    key = { it.name },
                ) { category ->
                    CategorySpotlight(category)
                }
            }
        }

        if (data.cardPayments.isNotEmpty()) {
            item { PayoffConfirmation(data.cardPayments.first()) }
        }

        item { CinematicSectionTitle("Recent movement", "PURCHASE DATE") }
        items(data.recentTransactions.take(7), key = { it.transactionId }) { transaction ->
            CinematicTransactionRow(transaction, onClick = null)
        }

        item {
            Surface(
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                shape = RoundedCornerShape(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Rounded.Timeline, null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("${data.year} in one line", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            "${cinematicMoney(data.yearIncome)} in  ·  ${cinematicMoney(data.yearSpent)} counted out",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun BudgetRunwayCard(data: DashboardData, darkTheme: Boolean) {
    val used = if (data.planned > 0) (data.spent / data.planned).toFloat().coerceIn(0f, 1f) else 0f
    val lightCard = !darkTheme
    val heroInk = if (lightCard) Night else Color.White
    val heroMuted = heroInk.copy(alpha = 0.62f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(232.dp)
            .shadow(20.dp, RoundedCornerShape(30.dp), ambientColor = Forest.copy(alpha = 0.16f))
            .clip(RoundedCornerShape(30.dp)),
    ) {
        Image(
            painter = painterResource(
                if (lightCard) R.drawable.budget_ambient_light_v1 else R.drawable.budget_ambient_v1
            ),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                if (lightCard) {
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.88f), MintLight.copy(alpha = 0.52f)),
                        start = Offset.Zero,
                        end = Offset.Infinite,
                    )
                } else {
                    Brush.linearGradient(listOf(Night.copy(alpha = 0.90f), Forest.copy(alpha = 0.62f)))
                }
            )
        )
        Box(
            Modifier
                .size(150.dp)
                .align(Alignment.TopEnd)
                .background(
                    (if (lightCard) Jade else MintLight).copy(alpha = if (lightCard) 0.11f else 0.08f),
                    CircleShape,
                )
        )
        Column(
            modifier = Modifier.fillMaxSize().padding(22.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = Champagne, modifier = Modifier.size(16.dp))
                        Text(
                            "PLAN RUNWAY",
                            color = heroMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.5.sp,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        cinematicMoney(data.safeToSpendToday),
                        color = heroInk,
                        fontSize = 43.sp,
                        lineHeight = 47.sp,
                        fontWeight = FontWeight.Light,
                        letterSpacing = (-1.3).sp,
                    )
                    Text("unspent targets per remaining day", color = heroMuted, fontSize = 12.sp)
                }
                ProgressHalo(progress = used, dark = !lightCard)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column {
                    Text("MONTH REMAINING", color = heroMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                    Text(cinematicSignedMoney(data.remaining), color = heroInk, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    "${data.daysRemaining} days left",
                    color = heroMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}


@Composable
private fun ProgressHalo(progress: Float, dark: Boolean, modifier: Modifier = Modifier) {
    val animated by animateFloatAsState(progress, tween(900), label = "progress")
    Box(modifier.size(66.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = size.minDimension * 0.09f
            drawArc(
                color = (if (dark) Color.White else Forest).copy(alpha = 0.12f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width, cap = StrokeCap.Round),
            )
            drawArc(
                color = if (dark) MintLight else Jade,
                startAngle = -90f,
                sweepAngle = 360f * animated,
                useCenter = false,
                style = Stroke(width, cap = StrokeCap.Round),
            )
        }
        Text(
            "${(animated * 100).toInt()}%",
            color = if (dark) Color.White else Forest,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}


@Composable
private fun FlowMetric(
    label: String,
    value: String,
    detail: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(23.dp),
        shadowElevation = 6.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(27.dp).background(accent.copy(alpha = 0.13f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = accent, modifier = Modifier.size(15.dp))
                }
                Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            }
            Text(value, color = MaterialTheme.colorScheme.onSurface, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}


@Composable
private fun AttentionCard(data: DashboardData, onReview: () -> Unit) {
    val canReview = data.reviewCount > 0
    Surface(
        modifier = Modifier.fillMaxWidth().then(if (canReview) Modifier.clickable(onClick = onReview) else Modifier),
        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f),
        shape = RoundedCornerShape(23.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Champagne.copy(alpha = 0.32f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Box(
                Modifier.size(44.dp).background(Champagne.copy(alpha = 0.22f), RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (canReview) Icons.Rounded.RateReview else Icons.Rounded.Schedule,
                    null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (canReview) "${data.reviewCount} moments need your eye" else "${data.pendingCount} movements in flight",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (canReview) "Tap once to teach the budget your intent"
                    else "Already reserved; pending income waits to land",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                )
            }
            if (canReview) Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}


@Composable
private fun CategorySpotlight(category: BudgetCategory) {
    val accent = categoryColor(category.name)
    val animated by animateFloatAsState(category.progress.coerceIn(0f, 1f), tween(850), label = "category")
    Surface(
        modifier = Modifier.width(178.dp).height(146.dp),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(23.dp),
        shadowElevation = 5.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.20f)),
    ) {
        Column(
            modifier = Modifier.padding(15.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.size(37.dp).background(accent.copy(alpha = 0.13f), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                    Icon(categoryIcon(category.name), null, tint = accent, modifier = Modifier.size(19.dp))
                }
                Text("${(animated * 100).toInt()}%", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(category.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LinearProgressIndicator(
                    progress = { animated },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                    color = if (category.progress > 1f) MaterialTheme.colorScheme.error else accent,
                    trackColor = accent.copy(alpha = 0.12f),
                )
                Text(
                    "${cinematicMoney(category.remaining)} left",
                    color = if (category.remaining >= 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    fontSize = 11.sp,
                )
            }
        }
    }
}


@Composable
private fun PayoffConfirmation(payment: BudgetTransaction) {
    Surface(
        color = Jade.copy(alpha = 0.11f),
        shape = RoundedCornerShape(20.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Jade.copy(alpha = 0.20f)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(40.dp).background(Jade, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Verified, null, tint = Color.White, modifier = Modifier.size(21.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("Card payoff matched", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                Text("${payment.description} · never counted twice", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(cinematicMoney(payment.amount.absoluteValue), color = Jade, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}


@Composable
private fun CinematicTransactionsScreen(
    state: ScreenState,
    onFilterSelected: (String) -> Unit,
    onEdit: (BudgetTransaction) -> Unit,
) {
    val filters = listOf(
        "all" to "All",
        "review" to "Review",
        "spending" to "Outflow",
        "income" to "Income",
        "transfers" to "Neutral",
    )
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
            Text("Money, frame by frame", color = MaterialTheme.colorScheme.onBackground, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
            Text("Tap any movement to change how it counts", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filters.forEach { (key, label) ->
                    CinematicFilterPill(
                        label = label,
                        selected = state.selectedFilter == key,
                        onClick = { onFilterSelected(key) },
                        attention = key == "review" && (state.dashboard?.reviewCount ?: 0) > 0,
                    )
                }
            }
        }

        if (state.transactions.isEmpty()) {
            CinematicLoading(state.loading, if (state.selectedFilter == "review") "No posted transactions need review this month." else "No movement in this view.")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.transactions, key = { it.transactionId }) { transaction ->
                    CinematicTransactionRow(transaction) { onEdit(transaction) }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}


@Composable
private fun CinematicFilterPill(label: String, selected: Boolean, attention: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        color = when {
            selected -> MaterialTheme.colorScheme.primary
            attention -> Champagne.copy(alpha = 0.18f)
            else -> MaterialTheme.colorScheme.surface
        },
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (attention && !selected) Champagne else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
        ),
        shadowElevation = if (selected) 4.dp else 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (attention) Box(Modifier.size(6.dp).background(Champagne, CircleShape))
            Text(label, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        }
    }
}


@Composable
private fun CinematicTransactionRow(transaction: BudgetTransaction, onClick: (() -> Unit)?) {
    val neutral = transaction.kind in setOf("transfer", "card_payment", "ignored")
    val accent = when {
        neutral -> MaterialTheme.colorScheme.onSurfaceVariant
        transaction.kind in setOf("income", "refund") -> Jade
        else -> categoryColor(transaction.category)
    }
    val amount = when (transaction.kind) {
        "income", "refund" -> "+${cinematicMoney(transaction.amount.absoluteValue)}"
        "expense" -> "−${cinematicMoney(transaction.amount.absoluteValue)}"
        else -> cinematicMoney(transaction.amount.absoluteValue)
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(21.dp),
        shadowElevation = 4.dp,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (transaction.needsReview) Champagne.copy(alpha = 0.72f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.18f),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(45.dp).background(accent.copy(alpha = 0.13f), RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    when {
                        neutral -> if (transaction.kind == "card_payment") Icons.Rounded.CreditCard else Icons.Rounded.SwapHoriz
                        else -> categoryIcon(transaction.category)
                    },
                    null,
                    tint = accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        transaction.description,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (transaction.needsReview) {
                        Box(Modifier.size(7.dp).background(Champagne, CircleShape))
                    }
                }
                Text(
                    "${cinematicFormatDate(transaction.date)} · ${transaction.category}${if (transaction.pending) " · in flight" else ""}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (neutral) Text("NEUTRAL · NOT IN TOTALS", color = Jade, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(amount, color = accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                if (transaction.pending) Text("PENDING", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 8.sp, letterSpacing = 0.6.sp)
            }
        }
    }
}


@Composable
private fun CinematicBudgetScreen(state: ScreenState, onEdit: (BudgetCategory) -> Unit) {
    val data = state.dashboard
    if (data == null) {
        CinematicLoading(state.loading, "Your category plan is waiting for its first sync.")
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        item {
            Text("Shape the month", color = MaterialTheme.colorScheme.onBackground, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
            Text("Your monthly plan, now alive", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
        item { BudgetOverviewCard(data, state.darkTheme) }
        item { CinematicSectionTitle("Category envelopes", "TAP TO EDIT") }
        items(data.categories, key = { it.name }) { category ->
            CinematicBudgetCategory(category) { onEdit(category) }
        }
    }
}


@Composable
private fun BudgetOverviewCard(data: DashboardData, darkTheme: Boolean) {
    val used = if (data.planned > 0) (data.spent / data.planned).toFloat().coerceIn(0f, 1f) else 0f
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (darkTheme) MaterialTheme.colorScheme.surfaceVariant else Color(0xFFE4F2EB),
        shape = RoundedCornerShape(28.dp),
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column {
                    Text("MONTHLY PLAN", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                    Text(cinematicMoney(data.planned), color = MaterialTheme.colorScheme.onSurface, fontSize = 27.sp, fontWeight = FontWeight.Light)
                }
                Column {
                    Text("STILL AVAILABLE", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                    Text(cinematicSignedMoney(data.remaining), color = if (data.remaining >= 0) Jade else MaterialTheme.colorScheme.error, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                }
            }
            ProgressHalo(progress = used, dark = darkTheme, modifier = Modifier.size(92.dp))
        }
    }
}


@Composable
private fun CinematicBudgetCategory(category: BudgetCategory, onClick: () -> Unit) {
    val accent = categoryColor(category.name)
    val animated by animateFloatAsState(category.progress.coerceIn(0f, 1f), tween(850), label = "budget progress")
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(21.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)),
        shadowElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(43.dp).background(accent.copy(alpha = 0.12f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                Icon(categoryIcon(category.name), null, tint = accent, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(category.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${cinematicMoney(category.spent)} / ${cinematicMoney(category.planned)}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp,
                    )
                }
                LinearProgressIndicator(
                    progress = { animated },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = if (category.progress > 1f) MaterialTheme.colorScheme.error else accent,
                    trackColor = accent.copy(alpha = 0.11f),
                )
                Text(
                    "${cinematicSignedMoney(category.remaining)} remaining",
                    color = if (category.remaining >= 0) Jade else MaterialTheme.colorScheme.error,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.width(7.dp))
            Icon(Icons.Rounded.Edit, "Edit", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(17.dp))
        }
    }
}


@Composable
private fun CinematicSubscriptionsScreen(state: ScreenState) {
    val data = state.subscriptionData
    if (data == null) {
        CinematicLoading(state.loading, "Learning your recurring charges from posted transactions.")
        return
    }
    val next = data.subscriptions.minByOrNull { it.nextRenewalDate }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        item {
            Text("Your recurring rhythm", color = MaterialTheme.colorScheme.onBackground, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
            Text("Only cadences supported by repeated posted charges", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
        item { SubscriptionOverviewCard(data, next, state.darkTheme) }
        if (data.subscriptions.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(24.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.Verified, null, tint = Jade, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("No reliable renewals yet", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                        Text(
                            "One-off charges and same-day duplicates stay out. A renewal appears after the pattern repeats.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            item { CinematicSectionTitle("Upcoming renewals", "${data.detectedCount} VERIFIED PATTERNS") }
            items(data.subscriptions, key = { it.key }) { subscription ->
                CinematicSubscriptionCard(subscription)
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Icon(Icons.Rounded.Shield, null, tint = Jade, modifier = Modifier.size(17.dp))
                    Text(
                        "Forecasts use posted charges, stable amount clusters, and recurring intervals. Irregular charges remain hidden.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 10.sp,
                    )
                }
            }
        }
    }
}


@Composable
private fun SubscriptionOverviewCard(
    data: SubscriptionData,
    next: SubscriptionRenewal?,
    darkTheme: Boolean,
) {
    val background = if (darkTheme) {
        Brush.linearGradient(listOf(Color(0xFF173A32), Night))
    } else {
        Brush.linearGradient(listOf(Color(0xFFDDF1E7), Color(0xFFF7F1DD)))
    }
    val foreground = if (darkTheme) Color.White else InkLight
    val muted = foreground.copy(alpha = 0.62f)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color.Transparent,
        shape = RoundedCornerShape(28.dp),
        shadowElevation = 9.dp,
    ) {
        Box(Modifier.fillMaxWidth().background(background).padding(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("ESTIMATED MONTHLY", color = muted, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                        Text(cinematicMoney(data.monthlyTotal), color = foreground, fontSize = 31.sp, fontWeight = FontWeight.Light)
                    }
                    Box(
                        Modifier.size(52.dp).background(foreground.copy(alpha = 0.10f), RoundedCornerShape(18.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Autorenew, null, tint = Champagne, modifier = Modifier.size(27.dp))
                    }
                }
                if (next != null) {
                    val date = runCatching { LocalDate.parse(next.nextRenewalDate) }.getOrNull()
                    val days = date?.let { ChronoUnit.DAYS.between(LocalDate.now(), it) }
                    Surface(color = foreground.copy(alpha = 0.08f), shape = RoundedCornerShape(18.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text("NEXT UP", color = muted, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                                Text(next.name, color = foreground, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(cinematicMoney(next.amount), color = foreground, fontWeight = FontWeight.Bold)
                                Text(
                                    when (days) {
                                        0L -> "today"
                                        1L -> "tomorrow"
                                        null -> cinematicFormatDate(next.nextRenewalDate)
                                        else -> "in $days days"
                                    },
                                    color = muted,
                                    fontSize = 10.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun CinematicSubscriptionCard(subscription: SubscriptionRenewal) {
    val renewal = runCatching { LocalDate.parse(subscription.nextRenewalDate) }.getOrNull()
    val days = renewal?.let { ChronoUnit.DAYS.between(LocalDate.now(), it) }
    val confidenceColor = if (subscription.confidence == "high") Jade else Champagne
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.18f)),
        shadowElevation = 3.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(45.dp).background(Jade.copy(alpha = 0.12f), RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Subscriptions, null, tint = Jade, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(subscription.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${subscription.cadence.replaceFirstChar { it.uppercase() }} · next ${cinematicFormatDate(subscription.nextRenewalDate)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(6.dp).background(confidenceColor, CircleShape))
                    Text(
                        "${subscription.confidence.uppercase()} CONFIDENCE · ${subscription.occurrenceCount} MATCHES",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.6.sp,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(cinematicMoney(subscription.amount), color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                Text(
                    when (days) {
                        0L -> "TODAY"
                        1L -> "TOMORROW"
                        null -> "UPCOMING"
                        else -> "$days DAYS"
                    },
                    color = if (days != null && days <= 3) Champagne else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.7.sp,
                )
            }
        }
    }
}


@Composable
private fun CinematicAccountsScreen(state: ScreenState, onConnect: () -> Unit) {
    val accounts = state.dashboard?.accounts.orEmpty()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        item {
            Text("Your money map", color = MaterialTheme.colorScheme.onBackground, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "${accounts.size} accounts · ${state.connections.size} secure connections",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
        items(accounts, key = { it.accountId }) { account ->
            CinematicAccountCard(account, state.darkTheme)
        }
        item {
            Button(
                onClick = onConnect,
                enabled = state.serverOnline && !state.loading,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(19.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text("Connect another institution", fontWeight = FontWeight.Bold)
            }
        }
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                shape = RoundedCornerShape(20.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Rounded.Lock, null, tint = Jade)
                    Column {
                        Text("Private by design", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                        Text("Transfers and card payoffs stay visible, but never inflate spending.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}


@Composable
private fun CinematicAccountCard(account: AccountBalance, darkTheme: Boolean) {
    val credit = account.type.equals("credit", ignoreCase = true)
    val cardBackground = when {
        credit -> Brush.linearGradient(listOf(Night, Forest))
        darkTheme -> Brush.linearGradient(listOf(MaterialTheme.colorScheme.surfaceVariant, Color(0xFF20463D)))
        else -> Brush.linearGradient(listOf(Color(0xFFF0F7F2), Color(0xFFDDEFE7)))
    }
    val ink = if (credit || darkTheme) Color.White else InkLight
    val muted = ink.copy(alpha = 0.62f)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(25.dp),
        shadowElevation = 8.dp,
        color = Color.Transparent,
    ) {
        Box(Modifier.fillMaxWidth().background(cardBackground).padding(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.size(42.dp).background(ink.copy(alpha = 0.11f), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (credit) Icons.Rounded.CreditCard else Icons.Rounded.AccountBalance,
                                null,
                                tint = if (credit) Color(0xFFE4C97E) else Jade,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column {
                            Text(account.institutionName.uppercase(), color = muted, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.1.sp)
                            Text(account.name, color = ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Icon(Icons.Rounded.MoreHoriz, null, tint = muted)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    Column {
                        Text(if (credit) "CURRENT BALANCE" else "CONNECTED BALANCE", color = muted, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                        Text(account.currentBalance?.let(::cinematicMoney) ?: "—", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Light)
                    }
                    Text("•••• ${account.mask ?: "LINK"}", color = muted, fontSize = 11.sp, letterSpacing = 1.4.sp)
                }
            }
        }
    }
}


@Composable
private fun CinematicTransactionDialog(
    transaction: BudgetTransaction,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var selectedCategory by remember(transaction.transactionId) { mutableStateOf(transaction.category) }
    var selectedKind by remember(transaction.transactionId) { mutableStateOf(transaction.kind) }
    val kinds = listOf(
        Triple("expense", "Outflow", Icons.Rounded.ArrowUpward),
        Triple("income", "Income", Icons.Rounded.ArrowDownward),
        Triple("transfer", "Transfer", Icons.Rounded.SwapHoriz),
        Triple("ignored", "Ignore", Icons.Rounded.VisibilityOff),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(30.dp),
        title = {
            Column {
                Text("Give this movement meaning", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                Text(transaction.description, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
                Text("${cinematicFormatDate(transaction.date)}  ·  ${cinematicMoney(transaction.amount.absoluteValue)}", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text("HOW IT COUNTS", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.1.sp)
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    kinds.chunked(2).forEach { rowKinds ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            rowKinds.forEach { (key, label, icon) ->
                                KindPill(
                                    label = label,
                                    icon = icon,
                                    selected = selectedKind == key,
                                    modifier = Modifier.weight(1f),
                                ) { selectedKind = key }
                            }
                        }
                    }
                }
                Text("CATEGORY", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.1.sp)
                LazyColumn(Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(cinematicCategories) { category ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable { selectedCategory = category },
                            color = if (selectedCategory == category) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
                            shape = RoundedCornerShape(15.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (selectedCategory == category) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
                            ),
                        ) {
                            Row(Modifier.padding(11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(categoryIcon(category), null, tint = categoryColor(category), modifier = Modifier.size(18.dp))
                                Text(category, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = if (selectedCategory == category) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(selectedCategory, selectedKind) }, shape = RoundedCornerShape(14.dp)) { Text("Save meaning") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}


@Composable
private fun KindPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        shape = RoundedCornerShape(15.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}


@Composable
private fun CinematicBudgetDialog(category: BudgetCategory, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var value by remember(category.name) { mutableStateOf("%.2f".format(category.planned)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(30.dp),
        icon = {
            Box(Modifier.size(48.dp).background(categoryColor(category.name).copy(alpha = 0.13f), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                Icon(categoryIcon(category.name), null, tint = categoryColor(category.name))
            }
        },
        title = { Text("Shape ${category.name}", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Set this month's target. Pending purchases reserve it immediately.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.filter { char -> char.isDigit() || char == '.' } },
                    label = { Text("Monthly target") },
                    prefix = { Text("$") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { value.toDoubleOrNull()?.let(onSave) },
                enabled = value.toDoubleOrNull() != null,
                shape = RoundedCornerShape(14.dp),
            ) { Text("Set target") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}


@Composable
private fun CinematicSectionTitle(title: String, detail: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(title, color = MaterialTheme.colorScheme.onBackground, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
    }
}


@Composable
private fun CinematicLoading(loading: Boolean, message: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (loading) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp)
                    Icon(Icons.Rounded.AutoAwesome, null, tint = Champagne, modifier = Modifier.size(20.dp))
                }
            } else {
                Icon(Icons.Rounded.AutoAwesome, null, tint = Champagne, modifier = Modifier.size(30.dp))
            }
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 40.dp))
        }
    }
}


private fun categoryIcon(category: String): ImageVector = when (category) {
    "Groceries" -> Icons.Rounded.ShoppingCart
    "Giving" -> Icons.Rounded.VolunteerActivism
    "Health" -> Icons.Rounded.LocalHospital
    "Entertainment" -> Icons.Rounded.Celebration
    "Transportation" -> Icons.Rounded.DirectionsCar
    "Personal" -> Icons.Rounded.Spa
    "Business", "Freelance" -> Icons.Rounded.BusinessCenter
    "Housing/Utilities" -> Icons.Rounded.Home
    "Travel" -> Icons.Rounded.Flight
    "Savings/Investments", "Interest" -> Icons.AutoMirrored.Rounded.TrendingUp
    "Subscriptions" -> Icons.Rounded.Subscriptions
    "Dining" -> Icons.Rounded.Restaurant
    "Education" -> Icons.Rounded.School
    "Shopping" -> Icons.Rounded.ShoppingBag
    "Home" -> Icons.Rounded.HomeWork
    "Family" -> Icons.Rounded.FamilyRestroom
    "Childcare" -> Icons.Rounded.ChildCare
    "Paycheck" -> Icons.Rounded.Payments
    "Peer-to-peer" -> Icons.AutoMirrored.Rounded.Send
    "Transfer" -> Icons.Rounded.SwapHoriz
    "Card payment" -> Icons.Rounded.CreditCard
    else -> Icons.Rounded.Category
}


private fun categoryColor(category: String): Color = when (category) {
    "Groceries", "Dining" -> Color(0xFFB46C3D)
    "Giving" -> Color(0xFF9B6A9E)
    "Health", "Childcare" -> Color(0xFFC86872)
    "Entertainment", "Travel" -> Color(0xFF6F79B8)
    "Transportation", "Family" -> Sky
    "Personal", "Shopping" -> Color(0xFFB8788C)
    "Business", "Education" -> Color(0xFF7B6F58)
    "Housing/Utilities", "Home" -> Color(0xFF568770)
    "Savings/Investments", "Paycheck", "Interest" -> Jade
    "Subscriptions" -> Color(0xFF7867A8)
    else -> Champagne
}


private fun cinematicMoney(value: Double): String = cinematicCurrency.format(value)

private fun cinematicSignedMoney(value: Double): String =
    if (value >= 0) "+${cinematicMoney(value)}" else "−${cinematicMoney(value.absoluteValue)}"

private fun cinematicFormatDate(value: String): String = runCatching {
    LocalDate.parse(value).format(cinematicShortDate)
}.getOrDefault(value)
