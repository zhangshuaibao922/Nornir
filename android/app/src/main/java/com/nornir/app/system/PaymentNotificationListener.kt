package com.nornir.app.system

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.nornir.app.NornirApplication
import com.nornir.app.data.prefs.ConfigStore
import com.nornir.app.domain.ExpenseParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Google Play compliant zero-manual bank SMS bookkeeping listener.
 * Processes verified bank debit/credit SMS notifications strictly on-device,
 * permanently excluding chat apps (e.g. WeChat) and ignoring personal texts, OTPs, repayments, and promos.
 */
class PaymentNotificationListener : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        if (pkg in ConfigStore.BLOCKED_CHAT_PACKAGES) return

        val notification = sbn.notification ?: return
        val flags = notification.flags
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (flags and Notification.FLAG_GROUP_SUMMARY) != 0
        ) {
            return
        }

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val body = bigText.ifBlank { text }
        if (title.isBlank() && body.isBlank()) return

        serviceScope.launch {
            val app = NornirApplication.from(applicationContext)
            val config = app.configStore.currentConfig()
            if (!config.autoNotificationBookkeeping) return@launch
            if (pkg !in config.monitoredPackages) return@launch

            val parsed = ExpenseParser.parsePaymentNotification(pkg, title, body) ?: return@launch
            val outcome = ExpenseParser.saveParsedExpense(parsed, app.database.expenseDao())
            val sign = if (outcome.record.isIncome) "+" else "-"
            NornirLogStore.info(
                NornirLogCategory.APP,
                "银行通知自动记账 pkg=$pkg merchant=${outcome.record.merchant} amount=$sign${String.format(Locale.US, "%.2f", outcome.record.amount)} cat=${outcome.record.categoryRaw} dup=${outcome.isDuplicate}"
            )

            app.autoExpenseNotifier.notifyAutoLoggedExpense(
                expenseId = outcome.record.id,
                merchant = outcome.record.merchant,
                amount = outcome.record.amount,
                isIncome = outcome.record.isIncome,
                category = outcome.record.category,
                isDuplicate = outcome.isDuplicate
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        fun isNotificationAccessEnabled(context: Context): Boolean {
            val enabledListeners = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ).orEmpty()
            val expected = ComponentName(context, PaymentNotificationListener::class.java).flattenToString()
            val shortName = ComponentName(context, PaymentNotificationListener::class.java).flattenToShortString()
            return enabledListeners.split(':').any { it == expected || it == shortName }
        }
    }
}
