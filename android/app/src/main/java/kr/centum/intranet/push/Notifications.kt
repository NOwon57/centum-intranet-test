package kr.centum.intranet.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kr.centum.intranet.MainActivity
import kr.centum.intranet.R

/**
 * 알림 채널. 직원이 휴대폰 설정에서 채널마다 소리·진동을 따로 정할 수 있다.
 * 서버(Edge Function push)가 보내는 data.kind가 이 id 중 하나다.
 */
enum class AlertKind(val channelId: String, val title: String, val importance: Int) {
    MESSAGE("messages", "메시지", NotificationManager.IMPORTANCE_HIGH),
    CONSULT("consults", "상담 접수", NotificationManager.IMPORTANCE_HIGH),
    REMIND("consult_remind", "상담 예약 알림", NotificationManager.IMPORTANCE_HIGH), // 서버가 아니라 기기가 울린다(ConsultReminders)
    TASK("tasks", "업무·기한", NotificationManager.IMPORTANCE_DEFAULT),
    DOCKET("docket", "기일", NotificationManager.IMPORTANCE_HIGH),
    CLIENT("client", "의뢰인 서류·대화", NotificationManager.IMPORTANCE_DEFAULT);

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.channelId == id } ?: MESSAGE
    }
}

object Notifications {
    const val EXTRA_ROUTE = "route"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        AlertKind.entries.forEach { k ->
            nm.createNotificationChannel(NotificationChannel(k.channelId, k.title, k.importance).apply {
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            })
        }
    }

    /**
     * 알림 한 건. 잠금 화면에는 내용 대신 "새 알림"만 보인다(의뢰인 이름·사건 내용이 남에게 보이지 않게).
     * route: 누르면 열 화면(예: "consult/<id>", "chat/@<uid>", "task/<id>")
     */
    fun show(ctx: Context, kind: AlertKind, title: String, body: String, route: String?, tag: String? = null) {
        val open = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (route != null) putExtra(EXTRA_ROUTE, route)
        }
        val pi = PendingIntent.getActivity(ctx, (tag ?: route ?: title).hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val publicVersion = NotificationCompat.Builder(ctx, kind.channelId)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle("센텀 업무")
            .setContentText("새 알림이 있습니다")
            .build()
        val n = NotificationCompat.Builder(ctx, kind.channelId)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .build()
        // 알림 권한이 없으면(Android 13+에서 거절) 조용히 넘어간다
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(ctx).notify(tag, 0, n) }
    }
}
