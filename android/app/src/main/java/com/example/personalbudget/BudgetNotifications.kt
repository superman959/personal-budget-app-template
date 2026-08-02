package com.example.personalbudget

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.text.NumberFormat
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt


private const val CATEGORY_CHANNEL = "budget-category-progress"
private const val WEEKLY_CHANNEL = "budget-weekly-summary"
private const val RENEWAL_CHANNEL = "budget-subscription-renewals"
private const val PERIODIC_WORK = "personal-budget-background-sync"
private const val IMMEDIATE_WORK = "personal-budget-immediate-sync"


object BudgetNotificationScheduler {
    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(
                    CATEGORY_CHANNEL,
                    "Budget progress",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = "Alerts when a category reaches 75%, 90%, or 100% of its monthly plan" },
                NotificationChannel(
                    WEEKLY_CHANNEL,
                    "Weekly budget summary",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = "A once-a-week view of spending and what remains" },
                NotificationChannel(
                    RENEWAL_CHANNEL,
                    "Subscription renewals",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = "Reminders for reliably detected renewals due within three days" },
            )
        )
    }

    fun schedule(context: Context) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val work = PeriodicWorkRequestBuilder<BudgetSyncWorker>(6, TimeUnit.HOURS, 1, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            work,
        )
    }

    fun runNow(context: Context) {
        val work = OneTimeWorkRequestBuilder<BudgetSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(IMMEDIATE_WORK, ExistingWorkPolicy.KEEP, work)
    }
}


class BudgetSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (BuildConfig.API_AUTH_TOKEN.isBlank()) return Result.failure()
        return try {
            val api = BudgetApi(BuildConfig.API_BASE_URL, BuildConfig.API_AUTH_TOKEN)
            api.sync()
            val today = LocalDate.now()
            val dashboard = api.getDashboard(today.year, today.monthValue)
            val subscriptions = api.getSubscriptions()
            val weekly = api.getWeeklySummary()
            applicationContext.getSharedPreferences("personal-budget-cache", Context.MODE_PRIVATE)
                .edit()
                .putString("dashboard", dashboard.toString())
                .putString("subscriptions", subscriptions.toString())
                .apply()
            if (canNotify()) {
                notifyCategoryThresholds(dashboard, today)
                notifyWeeklySummary(weekly)
                notifyUpcomingRenewals(subscriptions, today)
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun canNotify(): Boolean {
        if (!NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    private fun notifyCategoryThresholds(dashboard: JSONObject, today: LocalDate) {
        val preferences = applicationContext.getSharedPreferences("personal-budget-notifications", Context.MODE_PRIVATE)
        val categories = dashboard.optJSONArray("categories") ?: return
        for (index in 0 until categories.length()) {
            val category = categories.getJSONObject(index)
            val planned = category.optDouble("planned")
            val spent = category.optDouble("spent")
            if (planned <= 0) continue
            val percent = (spent / planned * 100).roundToInt()
            val threshold = listOf(100, 90, 75).firstOrNull { percent >= it } ?: continue
            val name = category.optString("category", "Category")
            val key = "threshold_${today.year}_${today.monthValue}_${name}"
            if (preferences.getInt(key, 0) >= threshold) continue
            preferences.edit().putInt(key, threshold).apply()
            val remaining = category.optDouble("remaining")
            val title = if (threshold >= 100) "$name has reached its monthly limit" else "$name is at $percent%"
            val detail = if (remaining >= 0) {
                "${money(remaining)} remains from your ${money(planned)} plan."
            } else {
                "You are ${money(-remaining)} over the ${money(planned)} plan."
            }
            post(
                channel = CATEGORY_CHANNEL,
                id = ("category-$key").hashCode(),
                title = title,
                detail = detail,
                priority = NotificationCompat.PRIORITY_DEFAULT,
            )
        }
    }

    private fun notifyWeeklySummary(summary: JSONObject) {
        val now = ZonedDateTime.now()
        val latestSunday = now.toLocalDate().minusDays((now.dayOfWeek.value % 7).toLong())
        if (now.toLocalDate() == latestSunday && now.hour < 17) return
        val preferences = applicationContext.getSharedPreferences("personal-budget-notifications", Context.MODE_PRIVATE)
        val key = latestSunday.toString()
        if (preferences.getString("last_weekly_summary", null) == key) return
        preferences.edit().putString("last_weekly_summary", key).apply()
        val spent = summary.optDouble("spent")
        val remaining = summary.optDouble("monthly_remaining")
        val top = summary.optJSONObject("top_category")
        val topDetail = top?.let { " Top: ${it.optString("category")} at ${money(it.optDouble("spent"))}." }.orEmpty()
        val detail = "You spent ${money(spent)} over the last 7 days. ${money(remaining)} remains this month.$topDetail"
        post(
            channel = WEEKLY_CHANNEL,
            id = 20_260_701,
            title = "Your weekly budget pulse",
            detail = detail,
            priority = NotificationCompat.PRIORITY_DEFAULT,
        )
    }

    private fun notifyUpcomingRenewals(payload: JSONObject, today: LocalDate) {
        val preferences = applicationContext.getSharedPreferences("personal-budget-notifications", Context.MODE_PRIVATE)
        val subscriptions = payload.optJSONArray("subscriptions") ?: return
        for (index in 0 until subscriptions.length()) {
            val subscription = subscriptions.getJSONObject(index)
            val renewal = runCatching { LocalDate.parse(subscription.optString("next_renewal_date")) }.getOrNull() ?: continue
            val days = Duration.between(today.atStartOfDay(), renewal.atStartOfDay()).toDays()
            if (days !in 0..3) continue
            val key = "${subscription.optString("key")}_${renewal}"
            if (preferences.getString("renewal_$key", null) == key) continue
            preferences.edit().putString("renewal_$key", key).apply()
            val whenText = when (days) {
                0L -> "today"
                1L -> "tomorrow"
                else -> "in $days days"
            }
            post(
                channel = RENEWAL_CHANNEL,
                id = ("renewal-$key").hashCode(),
                title = "${subscription.optString("name", "Subscription")} renews $whenText",
                detail = "Expected charge: ${money(subscription.optDouble("amount"))}.",
                priority = NotificationCompat.PRIORITY_DEFAULT,
            )
        }
    }

    private fun post(channel: String, id: Int, title: String, detail: String, priority: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(applicationContext, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(priority)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        try {
            NotificationManagerCompat.from(applicationContext).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission can be revoked between the explicit check and posting.
        }
    }

    private fun money(value: Double): String = NumberFormat.getCurrencyInstance().format(value)
}
