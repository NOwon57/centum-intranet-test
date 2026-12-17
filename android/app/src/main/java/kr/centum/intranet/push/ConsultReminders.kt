package kr.centum.intranet.push

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kr.centum.intranet.CentumApp
import kr.centum.intranet.core.auth.AuthState
import kr.centum.intranet.settings.OFFICE_ZONE
import kr.centum.intranet.settings.Reminder
import kr.centum.intranet.settings.planReminders
import kr.centum.intranet.settings.remindLabel

/**
 * 상담 예약 알림(예약 30분 전·10분 전 …). 서버 없이 기기가 울린다.
 *  - 앱이 켜져 있으면 상담 목록·설정이 바뀔 때마다 다시 잡는다(OfficeViewModel).
 *  - 앱이 꺼져 있어도 30분마다(ReminderSyncWorker), 그리고 휴대폰을 다시 켰을 때(BootReceiver) 다시 잡는다.
 * 웹에서 예약을 바꾸면 다음 동기화 때 반영된다. 푸시를 붙이면 예약이 바뀔 때 바로 다시 잡게 한다.
 */
object ConsultReminders {
    private const val STORE = "consult_reminders"
    private const val KEY_CODES = "codes"
    private const val WORK = "consult-remind-sync"

    const val EXTRA_ID = "id"
    const val EXTRA_MIN = "min"
    const val EXTRA_NAME = "name"
    const val EXTRA_AT = "at"
    const val EXTRA_MODE = "mode"

    /** 알림 시각을 정확히 지킬 수 있는지(Android 12+는 사용자가 허용해야 함). 아니면 몇 분 늦을 수 있다. */
    fun canExact(ctx: Context): Boolean {
        val am = ctx.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    }

    private fun pending(ctx: Context, r: Reminder?, code: Int, create: Boolean): PendingIntent? {
        val i = Intent(ctx, ReminderReceiver::class.java)
        if (r != null) i.putExtra(EXTRA_ID, r.consultId).putExtra(EXTRA_MIN, r.minutesBefore)
            .putExtra(EXTRA_NAME, r.name).putExtra(EXTRA_AT, r.apptAt).putExtra(EXTRA_MODE, r.mode)
        val flags = PendingIntent.FLAG_IMMUTABLE or (if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE)
        return PendingIntent.getBroadcast(ctx, code, i, flags)
    }

    /** 지금 잡혀 있는 알림을 reminders로 바꾼다(빠진 것은 취소). */
    fun apply(ctx: Context, reminders: List<Reminder>) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val sp = ctx.getSharedPreferences(STORE, Context.MODE_PRIVATE)
        val old = sp.getStringSet(KEY_CODES, emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()
        val now = reminders.associateBy { it.requestCode }
        (old - now.keys).forEach { code -> pending(ctx, null, code, false)?.let { am.cancel(it); it.cancel() } }
        val exact = canExact(ctx)
        now.values.forEach { r ->
            val pi = pending(ctx, r, r.requestCode, true) ?: return@forEach
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, pi)
        }
        sp.edit { putStringSet(KEY_CODES, now.keys.map { it.toString() }.toSet()) }
    }

    fun clear(ctx: Context) = apply(ctx, emptyList())

    /** 앱이 꺼져 있어도 30분마다 상담 예약을 다시 읽어 알림을 맞춘다 */
    fun schedulePeriodic(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<ReminderSyncWorker>(30, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun syncNow(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniqueWork("$WORK-now", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReminderSyncWorker>().build())
    }
}

class ReminderSyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val g = (applicationContext as CentumApp).graph
        val st = withTimeoutOrNull(20_000) { g.auth.state.first { it !is AuthState.Loading } } ?: return Result.retry()
        if (st !is AuthState.SignedIn) { ConsultReminders.clear(applicationContext); return Result.success() }
        return runCatching {
            val prefs = g.prefs.current(st.me.uid)
            ConsultReminders.apply(applicationContext, planReminders(g.consults.load(), prefs, st.me.uid, System.currentTimeMillis()))
            Result.success()
        }.getOrElse { Result.retry() }
    }
}

/** 알림 시각이 되면 울린다 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val id = i.getStringExtra(ConsultReminders.EXTRA_ID) ?: return
        val min = i.getIntExtra(ConsultReminders.EXTRA_MIN, 0)
        val at = i.getLongExtra(ConsultReminders.EXTRA_AT, 0L)
        val time = Instant.ofEpochMilli(at).atZone(OFFICE_ZONE).format(DateTimeFormatter.ofPattern("M월 d일 HH:mm"))
        val mode = when (i.getStringExtra(ConsultReminders.EXTRA_MODE)) { "phone" -> "전화 상담"; "visit" -> "방문 상담"; else -> "상담" }
        Notifications.show(
            ctx, AlertKind.REMIND,
            title = "상담 ${remindLabel(min)} · $time",
            body = "${i.getStringExtra(ConsultReminders.EXTRA_NAME).orEmpty()} · $mode",
            route = "consult/$id",
            tag = "remind:$id:$min",
        )
    }
}

/** 휴대폰을 다시 켜거나 앱을 고치거나 "정확한 알림"을 허용하면 예약 알림을 다시 잡는다 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED" -> ConsultReminders.syncNow(ctx)
        }
    }
}
