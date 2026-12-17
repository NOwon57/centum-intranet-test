package kr.centum.intranet.ui.messenger

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.Collator
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kr.centum.intranet.data.ChatKind
import kr.centum.intranet.data.MessengerState
import kr.centum.intranet.data.Staff
import kr.centum.intranet.data.casePart
import kr.centum.intranet.ui.theme.Centum

/** 자주 쓰는 이모지(웹 EMOJIS) */
private val EMOJIS = listOf("😀", "😂", "😊", "😍", "🙏", "👍", "👏", "🎉", "❤️", "🔥", "😢", "😮", "🤔", "👌", "✅", "📎")

private val ko = Collator.getInstance(Locale.KOREAN)

/** 날짜와 시각 고르기(휴대폰 기본 달력·시계). 지난 날짜는 고를 수 없다. */
internal fun pickDateTime(ctx: Context, start: Long, done: (Long) -> Unit) {
    val z = ZoneId.systemDefault(); val d = Instant.ofEpochMilli(start).atZone(z)
    DatePickerDialog(ctx, { _, y, mo, day ->
        TimePickerDialog(ctx, { _, h, mi -> done(LocalDateTime.of(y, mo + 1, day, h, mi).atZone(z).toInstant().toEpochMilli()) }, d.hour, d.minute, false).show()
    }, d.year, d.monthValue - 1, d.dayOfMonth).apply { datePicker.minDate = System.currentTimeMillis() - 1000 }.show()
}

/** 아래 입력 줄(시안): 왼쪽 파일 단추, 가운데 둥근 입력칸, 오른쪽 남색 보내기 단추 */
@Composable
internal fun Composer(vm: ChatViewModel, s: MessengerState?, now: Long, onAttach: () -> Unit, onPickTime: () -> Unit) {
    val ro = vm.readOnlyReason(s)
    val focus = remember { FocusRequester() }
    val kb = LocalSoftwareKeyboardController.current
    LaunchedEffect(vm) { vm.focus.collect { runCatching { focus.requestFocus() }; kb?.show() } }
    var emoji by remember { mutableStateOf(false) }
    var schedMenu by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val ed = vm.editing; val re = vm.reply

    Column(Modifier.fillMaxWidth().background(Centum.Paper)) {
        HorizontalDivider(color = Centum.Line)
        // 답장·고치기 막대
        AnimatedVisibility(ed != null || re != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 3.dp, height = 32.dp).background(if (ed != null) Centum.Gold else Centum.Navy, RoundedCornerShape(2.dp)))
                Column(Modifier.weight(1f).padding(start = 10.dp, top = 6.dp, bottom = 6.dp)) {
                    if (ed != null) {
                        Text("메시지 고치는 중", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Centum.GoldDeep)
                        Text("저장하면 「수정됨」이 붙습니다", fontSize = 13.sp, color = Centum.Muted)
                    } else if (re != null) {
                        Text(
                            (if (re.u.isEmpty()) "안내" else if (re.u == vm.me) "나" else (s?.chatName(re.u) ?: "직원") + " 님") + "에게 답장",
                            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Centum.Navy,
                        )
                        Text(re.t.ifEmpty { "(내용 없음)" }, fontSize = 13.sp, color = Centum.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton(onClick = { if (vm.editing != null) vm.cancelEdit() else vm.reply = null }) {
                    Icon(Icons.Outlined.Close, if (ed != null) "고치기 그만두기" else "답장 그만두기", tint = Centum.Ink2)
                }
            }
        }
        if (ro != null) {
            Text(ro, Modifier.fillMaxWidth().background(Centum.Sand).padding(horizontal = 20.dp, vertical = 16.dp), color = Centum.Muted, fontSize = 14.sp)
            return@Column
        }
        // 업무방: @를 치면 부를 수 있는 직원(웹 menCheck). 불린 사람은 참여자가 된다.
        if (vm.ref.kind == ChatKind.CASE && s != null) {
            val cid = vm.ref.id
            val at = mentionAt(vm.field.text, vm.field.selection.start)
            val cands = if (at == null) emptyList() else s.staff
                .filter { it.uid != vm.me && s.canMention(cid, it.uid) && (at.second.isEmpty() || fFind(it.name, at.second).isNotEmpty()) }
                .sortedWith(compareByDescending<Staff> { casePart(s.cases[cid], s.caseSums[cid], it.uid) }.thenComparator { a, b -> ko.compare(a.name, b.name) })
                .take(6)
            if (at != null && cands.isNotEmpty()) Column(Modifier.fillMaxWidth()) {
                cands.forEach { st ->
                    val part = casePart(s.cases[cid], s.caseSums[cid], st.uid)
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.insert("@" + st.name + " ", replaceFrom = at.first) }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(st.name, s.photos[st.uid], size = 32.dp)
                        Text(st.name, Modifier.padding(start = 10.dp), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Centum.Ink)
                        Text("  " + st.title.ifBlank { st.rankLabel } + if (part) " · 참여 중" else "", fontSize = 13.sp, color = Centum.Muted)
                    }
                }
                HorizontalDivider(color = Centum.Line)
            }
        }
        // 근무 시간 밖 안내(막지 않고 한 줄로, 웹 offHint)
        if (ed == null && vm.text.isNotBlank() && offHours(now)) {
            val at = nextWorkday9(now)
            Row(Modifier.fillMaxWidth().background(Centum.Cream).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Schedule, null, Modifier.size(14.dp), tint = Centum.GoldMid)
                Text(" 근무 시간 밖입니다.", fontSize = 12.sp, color = Centum.Muted)
                TextButton(onClick = { vm.schedule(at) }) {
                    Text("다음 근무일 오전 9시(${whenText(at).substringBefore(" 오")})에 보내기", fontSize = 12.sp, color = Centum.Navy, fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = onAttach, enabled = ed == null && !vm.busy, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Outlined.AttachFile, "파일·사진 보내기", tint = Centum.Ink2)
            }
            val border by animateColorAsState(if (focused) Centum.Navy else Centum.Border, label = "field")
            BasicTextField(
                value = vm.field,
                onValueChange = vm::onField,
                modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged { focused = it.isFocused },
                textStyle = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, color = Centum.Ink),
                cursorBrush = SolidColor(Centum.Navy),
                maxLines = 5,
                decorationBox = { inner ->
                    Row(
                        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(Centum.Paper)
                            .border(1.dp, border, RoundedCornerShape(22.dp)).padding(start = 16.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f).padding(vertical = 11.dp)) {
                            if (vm.field.text.isEmpty()) Text(
                                if (vm.ref.kind == ChatKind.CASE) "메시지 · @로 직원 부르기" else "메시지 입력",
                                fontSize = 15.sp, color = Centum.Faint, maxLines = 1,
                            )
                            inner()
                        }
                        IconButton(onClick = { emoji = !emoji; if (!emoji) runCatching { focus.requestFocus() } else kb?.hide() }, modifier = Modifier.size(40.dp)) {
                            Icon(if (emoji) Icons.Outlined.Keyboard else Icons.Outlined.EmojiEmotions, if (emoji) "자판 보기" else "이모지", tint = Centum.Muted)
                        }
                    }
                },
            )
            // 보내기: 누르면 보내고, 길게 누르면 예약(웹 보내기 ▾)
            val can = vm.text.isNotBlank() && !vm.busy
            val sc by animateFloatAsState(if (can) 1f else 0.9f, spring(dampingRatio = 0.5f), label = "send")
            val sendBg by animateColorAsState(if (can) Centum.Navy else Centum.Border, label = "sendBg")
            Box {
                Box(
                    Modifier.size(44.dp).graphicsLayer { scaleX = sc; scaleY = sc }.clip(CircleShape).background(sendBg)
                        .combinedClickable(
                            enabled = can,
                            onClickLabel = if (ed != null) "고친 내용 저장" else "보내기",
                            onLongClickLabel = "예약 보내기",
                            onLongClick = if (ed == null) ({ schedMenu = true }) else null,
                            onClick = vm::send,
                        )
                        .semantics { contentDescription = if (ed != null) "고친 내용 저장" else "보내기 (길게 누르면 예약)" },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Outlined.Send, null, tint = Centum.Paper, modifier = Modifier.size(20.dp)) }
                DropdownMenu(schedMenu, onDismissRequest = { schedMenu = false }, containerColor = Centum.Paper) {
                    Text("예약 보내기", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Centum.Muted)
                    schedPicks(now).forEach { (label, at) ->
                        DropdownMenuItem(
                            text = { Text("$label · ${whenText(at)}", fontSize = 15.sp) },
                            leadingIcon = { Icon(Icons.Outlined.Schedule, null, tint = Centum.GoldMid) },
                            onClick = { schedMenu = false; vm.schedule(at) },
                        )
                    }
                    DropdownMenuItem(text = { Text("직접 고르기…", fontSize = 15.sp) }, onClick = { schedMenu = false; onPickTime() })
                }
            }
        }
        // 이모지 고르기
        AnimatedVisibility(emoji, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.fillMaxWidth().background(Centum.Sand).padding(horizontal = 8.dp, vertical = 6.dp)) {
                EMOJIS.chunked(8).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { e ->
                            Box(
                                Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "$e 넣기") { vm.insert(e) },
                                contentAlignment = Alignment.Center,
                            ) { Text(e, fontSize = 24.sp) }
                        }
                    }
                }
            }
        }
    }
}
