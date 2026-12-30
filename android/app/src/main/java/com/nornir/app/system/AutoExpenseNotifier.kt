package com.nornir.app.system

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nornir.app.MainActivity
import com.nornir.app.NornirApplication
import com.nornir.app.R
import com.nornir.app.data.local.ExpenseCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale

class AutoExpenseNotifier(private val context: Context) {

    fun ensureChannel() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "自动记账结果通知",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "自动识别支付通知或截屏记账后弹出确认与一键撤销按钮"
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun notifyAutoLoggedExpense(
        expenseId: String,
        merchant: String,
        amount: Double,
        isIncome: Boolean = false,
        category: ExpenseCategory,
        isDuplicate: Boolean
    ) {
        if (!hasNotificationPermission()) return
        ensureChannel()

        val notificationId = expenseId.hashCode()
        val sign = if (isIncome) "+" else "-"
        val formattedAmount = String.format(Locale.US, "%.2f", amount)

        val openSpendIntent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_SPEND
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openSpendIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_receipt)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        if (isDuplicate) {
            builder
                .setContentTitle("检测到重复账单，已跳过")
                .setContentText("$merchant ${sign}¥$formattedAmount")
        } else {
            val flipIntent = Intent(context, UndoExpenseReceiver::class.java).apply {
                action = ACTION_FLIP_EXPENSE_SIGN
                putExtra(EXTRA_EXPENSE_ID, expenseId)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            }
            val flipPendingIntent = PendingIntent.getBroadcast(
                context,
                notificationId xor 0x5A5A,
                flipIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val undoIntent = Intent(context, UndoExpenseReceiver::class.java).apply {
                action = ACTION_UNDO_EXPENSE
                putExtra(EXTRA_EXPENSE_ID, expenseId)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            }
            val undoPendingIntent = PendingIntent.getBroadcast(
                context,
                notificationId,
                undoIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            builder
                .setContentTitle("已自动记账 · ${category.title}")
                .setContentText("$merchant  ${sign}¥$formattedAmount")
                .addAction(0, if (isIncome) "改为支出" else "改为收入", flipPendingIntent)
                .addAction(0, "撤销", undoPendingIntent)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Ignored when notification permission is revoked at runtime
        }
    }

    companion object {
        const val CHANNEL_ID = "nornir_auto_expense"
        const val ACTION_UNDO_EXPENSE = "com.nornir.app.ACTION_UNDO_EXPENSE"
        const val ACTION_FLIP_EXPENSE_SIGN = "com.nornir.app.ACTION_FLIP_EXPENSE_SIGN"
        const val EXTRA_EXPENSE_ID = "extra_expense_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }
}

class UndoExpenseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != AutoExpenseNotifier.ACTION_UNDO_EXPENSE &&
            action != AutoExpenseNotifier.ACTION_FLIP_EXPENSE_SIGN
        ) return
        val expenseId = intent.getStringExtra(AutoExpenseNotifier.EXTRA_EXPENSE_ID) ?: return
        val notificationId = intent.getIntExtra(AutoExpenseNotifier.EXTRA_NOTIFICATION_ID, -1)

        val pendingResult = goAsync()
        val app = NornirApplication.from(context)
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (action == AutoExpenseNotifier.ACTION_UNDO_EXPENSE) {
                    app.database.expenseDao().deleteById(expenseId)
                } else {
                    val existing = app.database.expenseDao().getById(expenseId)
                    if (existing != null) {
                        val flippedIncome = !existing.isIncome
                        val updatedCat = if (flippedIncome) {
                            ExpenseCategory.INCOME
                        } else {
                            com.nornir.app.domain.ExpenseParser.inferCategory(existing.merchant, existing.rawSnippet)
                        }
                        app.database.expenseDao().upsertExpense(
                            existing.copy(
                                isIncome = flippedIncome,
                                categoryRaw = updatedCat.rawValue
                            )
                        )
                    }
                }
                if (notificationId != -1) {
                    NotificationManagerCompat.from(context).cancel(notificationId)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
