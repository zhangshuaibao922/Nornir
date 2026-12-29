package com.nornir.app.system

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.nornir.app.NornirApplication
import com.nornir.app.domain.ExpenseParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Google Play compliant zero-manual bookkeeping listener.
 * Processes payment notifications from user-selected apps strictly on-device,
 * ignoring income, refunds, balance increases, and OTP codes.
 */
class PaymentNotificationListener : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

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

            app.autoExpenseNotifier.notifyAutoLoggedExpense(
                expenseId = outcome.record.id,
                merchant = outcome.record.merchant,
                amount = outcome.record.amount,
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
