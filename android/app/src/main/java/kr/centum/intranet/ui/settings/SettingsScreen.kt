package kr.centum.intranet.ui.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.format.DateTimeFormatter
import kr.centum.intranet.BuildConfig
import kr.centum.intranet.push.ConsultReminders
import kr.centum.intranet.settings.ChatMode
import kr.centum.intranet.settings.ConvType
import kr.centum.intranet.settings.NotifyPrefs
import kr.centum.intranet.settings.OFFICE_ZONE
import kr.centum.intranet.settings.REMIND_CHOICES
import kr.centum.intranet.settings.RemindScope
import kr.centum.intranet.settings.planReminders
import kr.centum.intranet.settings.remindLabel
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.AppHeader
import kr.centum.intranet.ui.LogoutButton
import kr.centum.intranet.ui.StaffInfo
import kr.centum.intranet.ui.theme.Centum

private val ymd = DateTimeFormatter.ofPattern("yyyy년 M월 d일")
private val mdhm = DateTimeFormatter.ofPattern("M월 d일 HH:mm")

/** 설정 탭: 내 정보 · 알림 켜기/끄기 · 상담 예약 알림 · 메신저 알림 · 앱 정보 */
@Composable
fun SettingsScreen(vm: OfficeViewModel, onSignOut: () -> Unit, openChatAlerts: () -> Unit) {
    val ctx = LocalContext.current
    val p by vm.prefs.collectAsStateWithLifecycle()
    val info by vm.myStaff.collectAsStateWithLifecycle()
    val consults by vm.consults.collectAsStateWithLifecycle()
    val me = info

    // 휴대폰 설정에서 돌아오면 권한 상태를 다시 본다
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    val systemOn = remember(resumed) { NotificationManagerCompat.from(ctx).areNotificationsEnabled() }
    val exact = remember(resumed) { ConsultReminders.canExact(ctx) }

    fun set(f: (NotifyPrefs) -> NotifyPrefs) = vm.updatePrefs(f)

    Column(Modifier.fillMaxSize().background(Centum.Paper)) {
    AppHeader("설정") { LogoutButton(onSignOut) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {

        // ── 내 정보 ──
        Section("내 정보")
        if (me != null) ProfileCard(me)
        Note("이름·부서·직함·계급은 웹 인트라넷에서 대표가 바꿉니다.")

        // ── 알림 ──
        Section("알림")
        if (!systemOn) Warning("휴대폰 설정에서 이 앱의 알림이 꺼져 있습니다.", "알림 켜기") {
            ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        }
        SwitchRow("알림 받기", if (p.enabled) "아래에서 고른 알림을 받습니다" else "모든 알림이 꺼져 있습니다", p.enabled) { v -> set { it.copy(enabled = v) } }
        Group(p.enabled) {
            SwitchRow("새 상담 접수", "홈페이지·전화로 들어온 상담", p.newConsult) { v -> set { it.copy(newConsult = v) } }
            SwitchRow("업무·기한", "내 차례가 된 업무, 승인 요청, 기한", p.tasks) { v -> set { it.copy(tasks = v) } }
            SwitchRow("기일", "법원 기일·채권자집회 전날과 당일", p.docket) { v -> set { it.copy(docket = v) } }
            SwitchRow("의뢰인 서류·대화", "의뢰인이 서류를 올리거나 글을 남김", p.client) { v -> set { it.copy(client = v) } }
        }

        // ── 상담 예약 알림 ──
        Section("상담 예약 알림")
        Group(p.enabled) {
            Label("언제 알릴까요? (여러 개 고를 수 있습니다)")
            ChipRow(REMIND_CHOICES) { (min, label) ->
                val on = min in p.remindMinutes
                FilterChip(
                    selected = on,
                    onClick = { set { it.copy(remindMinutes = if (on) it.remindMinutes - min else (it.remindMinutes + min).sortedDescending()) } },
                    label = { Text(label) },
                    leadingIcon = if (on) ({ Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) }) else null,
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Centum.NavySoft, selectedLabelColor = Centum.Navy, selectedLeadingIconColor = Centum.Navy),
                )
            }
            Label("어떤 상담을 알릴까요?")
            Segmented(RemindScope.entries, p.remindScope, { it.label }) { v -> set { it.copy(remindScope = v) } }
            if (p.remindMinutes.isEmpty()) Note("고른 시간이 없어 상담 예약 알림이 꺼져 있습니다.")
            else {
                val next = remember(consults, p, me) {
                    me?.let { planReminders(consults, p, vm.myUid() ?: "", System.currentTimeMillis()).firstOrNull() }
                }
                Note(
                    if (next == null) "앞으로 8일 안에 알릴 예약 상담이 없습니다."
                    else "다음 알림: ${Instant.ofEpochMilli(next.at).atZone(OFFICE_ZONE).format(mdhm)} · ${next.name} (${remindLabel(next.minutesBefore)})",
                )
            }
            if (!exact && p.remindMinutes.isNotEmpty() && Build.VERSION.SDK_INT >= 31) {
                Warning("정확한 시각 알림이 허용되지 않아 몇 분 늦게 울릴 수 있습니다.", "허용하기") {
                    ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${ctx.packageName}".toUri()))
                }
            }
        }

        // ── 메신저 알림 ──
        Section("메신저 알림")
        Group(p.enabled) {
            Note("대화 종류마다 기본값을 정하고, 대화별로 따로 바꿀 수 있습니다.")
            ConvType.entries.forEach { t ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(t.label, fontWeight = FontWeight.SemiBold)
                    val hint = when {
                        t == ConvType.DM -> "1:1 대화라 모든 메시지가 나에게 온 글입니다."
                        t == ConvType.ROOM -> "암호화된 대화라 언급만 골라 받을 수 없습니다."
                        else -> "언급: ${t.mentionNote}"
                    }
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = Centum.Muted)
                    Spacer(Modifier.size(6.dp))
                    Segmented(modesFor(t), p.defaultFor(t), { it.label }, inset = false) { v -> set { it.copy(chatDefault = it.chatDefault + (t to v)) } }
                }
            }
            NavRow("대화별 설정", if (p.chatOverride.isEmpty()) "따로 정한 대화 없음" else "${p.chatOverride.size}개 대화를 따로 정함", openChatAlerts)
        }

        // ── 앱 ──
        Section("앱")
        InfoRow("버전", BuildConfig.VERSION_NAME)
        InfoRow("연결된 서버", if (BuildConfig.TEST_SERVER) "시험 서버" else "실서버")
        NavRow("휴대폰 알림 설정", "소리·진동을 알림 종류마다 바꿉니다") {
            ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        }
    }
    }
}

fun modesFor(t: ConvType): List<ChatMode> = if (t.supportsMention) ChatMode.entries else listOf(ChatMode.ALL, ChatMode.OFF)

@Composable
private fun ProfileCard(me: StaffInfo) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp), color = Centum.Navy,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).background(Centum.Gold, CircleShape), contentAlignment = Alignment.Center) {
                Text(me.name.take(1), color = Centum.Navy, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(me.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Centum.Paper)
                    Spacer(Modifier.width(8.dp))
                    Text(me.rankLabel, style = MaterialTheme.typography.labelMedium, color = Centum.Gold)
                }
                listOfNotNull(me.dept, me.title).filter { it.isNotBlank() }.joinToString(" · ").takeIf { it.isNotEmpty() }?.let {
                    Text(it, color = Centum.Paper)
                }
                Text("아이디 ${me.login}", style = MaterialTheme.typography.bodySmall, color = Centum.OnNavyMuted)
                me.approvedAt?.let {
                    Text("승인 ${Instant.ofEpochMilli(it).atZone(OFFICE_ZONE).format(ymd)}", style = MaterialTheme.typography.bodySmall, color = Centum.OnNavyMuted)
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, Modifier.padding(start = 20.dp, top = 24.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Centum.GoldDeep)
}

@Composable
private fun Label(text: String) =
    Text(text, Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 6.dp), style = MaterialTheme.typography.bodyMedium)

@Composable
private fun Note(text: String) =
    Text(text, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = Centum.Muted)

/** 전체 알림이 꺼지면 아래 항목을 흐리게 하고 못 누르게 한다 */
@Composable
private fun Group(enabled: Boolean, content: @Composable () -> Unit) {
    Box(Modifier.alpha(if (enabled) 1f else 0.4f)) {
        Column { content() }
        if (!enabled) Box(Modifier.matchParentSize().clickable(enabled = true, onClick = {}))
    }
}

@Composable
private fun SwitchRow(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = Centum.Muted)
        }
        Switch(
            checked = on, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Centum.Navy, checkedThumbColor = Centum.Paper),
        )
    }
}

@Composable
private fun NavRow(title: String, sub: String, onClick: () -> Unit) {
    HorizontalDivider(color = Centum.Line)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = Centum.Muted)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Centum.Muted)
    }
}

@Composable
private fun InfoRow(title: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(title, Modifier.weight(1f))
        Text(value, color = Centum.Muted)
    }
}

@Composable
private fun Warning(text: String, action: String, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), shape = RoundedCornerShape(12.dp), color = Centum.WarnSoft) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WarningAmber, null, tint = Centum.Warn, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Centum.Ink2)
            TextButton(onClick = onClick) { Text(action) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipRow(items: List<T>, chip: @Composable (T) -> Unit) {
    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items.forEach { chip(it) } }
}

@Composable
fun <T> Segmented(
    options: List<T>, selected: T, label: (T) -> String,
    modifier: Modifier = Modifier,
    inset: Boolean = true,
    onPick: (T) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth().then(if (inset) Modifier.padding(horizontal = 20.dp) else Modifier)) {
        options.forEachIndexed { i, o ->
            SegmentedButton(
                selected = o == selected,
                onClick = { onPick(o) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                colors = SegmentedButtonDefaults.colors(activeContainerColor = Centum.NavySoft, activeContentColor = Centum.Navy),
            ) { Text(label(o), maxLines = 1) }
        }
    }
}
