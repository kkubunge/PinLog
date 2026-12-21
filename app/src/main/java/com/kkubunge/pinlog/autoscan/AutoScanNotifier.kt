package com.kkubunge.pinlog.autoscan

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
import com.kkubunge.pinlog.R
import com.kkubunge.pinlog.model.AutoScanRunSummary
import com.kkubunge.pinlog.ui.MainActivity

/**
 * 백그라운드 갤러리 자동 스캔으로 새 기록이 등록/갱신되었을 때 시스템 알림을 표시한다.
 */
object AutoScanNotifier {

    const val CHANNEL_ID = "pinlog_auto_scan"
    const val NOTIFICATION_ID = 4102

    fun showImportNotification(context: Context, summary: AutoScanRunSummary) {
        if (summary.createdLogCount + summary.updatedLogCount <= 0) return

        // Android 13 이상에서는 알림 권한이 없으면 조용히 건너뛴다.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val pendingIntent = PendingIntent.getActivity(context, 0, openIntent, pendingFlags)

        val regionsPreview = when {
            summary.regionNames.isEmpty() -> ""
            summary.regionNames.size <= 2 -> "${summary.regionNames.joinToString(", ")} "
            else -> "${summary.regionNames.take(2).joinToString(", ")} 등 "
        }
        val countParts = buildList {
            if (summary.createdLogCount > 0) add("새 기록 ${summary.createdLogCount}건")
            if (summary.updatedLogCount > 0) add("업데이트 ${summary.updatedLogCount}건")
        }.joinToString(" · ")
        val body = "${regionsPreview}${countParts} (미디어 ${summary.importedMediaCount}개)"

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_pinlog)
            .setContentTitle("PinLog 자동 기록 완료")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "갤러리 자동 스캔 알림",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "정해진 시간에 갤러리 사진이 자동으로 여행 기록에 등록되면 알려줍니다."
        }
        manager.createNotificationChannel(channel)
    }
}
