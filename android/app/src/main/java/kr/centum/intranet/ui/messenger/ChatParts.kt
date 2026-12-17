package kr.centum.intranet.ui.messenger

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kr.centum.intranet.CentumApp
import kr.centum.intranet.data.ChatMsg
import kr.centum.intranet.data.FileRef
import kr.centum.intranet.data.RX
import kr.centum.intranet.data.RX_N
import kr.centum.intranet.ui.theme.Centum

private val zone = ZoneId.systemDefault()
private val dayThisYear: DateTimeFormatter = DateTimeFormatter.ofPattern("M월 d일 EEEE", Locale.KOREAN)
private val dayOtherYear: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy년 M월 d일 EEEE", Locale.KOREAN)
internal val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm", Locale.KOREAN)
private val schFmt = DateTimeFormatter.ofPattern("M월 d일 H:mm", Locale.KOREAN)
internal fun fmt(f: DateTimeFormatter, ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).format(f)

/** 날짜 표시(시안 「11월 26일 목요일」): 올해가 아니면 연도도 붙인다 */
internal fun dayLabel(ms: Long): String {
    val d = Instant.ofEpochMilli(ms).atZone(zone)
    return d.format(if (d.year == LocalDate.now(zone).year) dayThisYear else dayOtherYear)
}

/** 찾은 글자를 칠하는 색 */
private val Hit = Centum.Gold.copy(alpha = 0.55f)
private val HitOnNavy = Centum.Gold.copy(alpha = 0.45f)

/** 목록의 한 줄: 날짜, 「여기까지 읽었습니다」, 메시지, 입력 중 */
internal sealed interface Line { val key: String }
internal data class DayLine(val label: String) : Line { override val key get() = "d:$label" }
internal data object ReadLine : Line { override val key = "readline" }
internal data object TypingLine : Line { override val key = "typing" }

/** 보내기 상태: 도착함 / 보내는 중 / 보내지 못함 */
internal enum class Send { DONE, SENDING, FAILED }

/**
 * cont: 바로 앞 글과 같은 사람이 이어 쓴 글(얼굴·이름을 다시 그리지 않는다)
 * showTime: 같은 분에 이어 쓴 글은 마지막 글 옆에만 시각을 쓴다(카카오톡처럼)
 */
internal data class MsgLine(
    val m: ChatMsg, val mine: Boolean, val cont: Boolean, val who: String, val rd: String?,
    val send: Send = Send.DONE, val showTime: Boolean = true,
) : Line {
    override val key get() = "m:" + m.id
}

// ── 얼굴 ──

private object Photos { val mem = LruCache<String, ImageBitmap>(64) }

/** 그림 파일을 화면에 맞는 크기로 줄여 읽는다 */
internal fun decodeSampled(f: File, max: Int): ImageBitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, o)
    if (o.outWidth <= 0) return null
    var sample = 1; while (o.outWidth / sample > max || o.outHeight / sample > max) sample *= 2
    return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}

/** 시안의 두 가지 이름표 색(남색 바탕에 금색 글자, 옅은 금색 바탕에 갈색 글자). 같은 사람은 늘 같은 색. */
private fun tone(label: String): Pair<Color, Color> =
    if (Math.floorMod(label.hashCode(), 2) == 0) Centum.Navy to Centum.Gold else Centum.GoldSoft to Centum.GoldDeep

/** 동그란 얼굴: 웹에서 올린 사진이 있으면 사진, 없으면 이름 첫 글자 */
@Composable
internal fun Avatar(label: String, photo: String?, plain: Boolean = false, size: Dp = 36.dp) {
    val app = LocalContext.current.applicationContext as CentumApp
    val bmp by produceState(photo?.let { Photos.mem.get(it) }, photo) {
        if (photo == null || value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching { decodeSampled(app.graph.blobs.photo(photo), 192)?.also { Photos.mem.put(photo, it) } }.getOrNull()
        }
    }
    val (bg, fg) = if (plain) Centum.Chip to Centum.Muted else tone(label)
    Box(Modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(label.take(1), fontSize = (size.value * 0.38f).sp, fontWeight = FontWeight.Bold, color = fg)
    }
}

// ── 날짜·읽은 곳 ──

@Composable
internal fun DayChip(label: String) = Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
    Text(label, Modifier.clip(RoundedCornerShape(12.dp)).background(Centum.Chip).padding(horizontal = 12.dp, vertical = 3.dp), fontSize = 12.sp, color = Centum.Muted)
}

@Composable
internal fun ReadMark() = Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.weight(1f).height(1.dp).background(Centum.Gold))
    Text("  여기까지 읽었습니다  ", fontSize = 12.sp, color = Centum.GoldDeep)
    Box(Modifier.weight(1f).height(1.dp).background(Centum.Gold))
}

// ── 메시지 한 줄 ──

/**
 * 메시지 한 줄(시안): 받은 글은 흰 말풍선, 내 글은 남색 말풍선. 시각과 읽음은 말풍선 옆에 작게.
 *  - 왼쪽으로 밀면 답장(카카오톡처럼). 일정 거리를 넘으면 진동하고, 손을 떼면 답장이 시작된다.
 *  - 두 번 누르면 ❤️ 공감, 길게 누르면 공감 줄과 메뉴.
 *  - play: 방금 온(보낸) 글이면 들어오는 움직임(웹 msgSend·msgIn). flash: 찾기·답장 원문으로 갔을 때 잠깐 칠한다.
 *  - group: 여럿이 쓰는 대화면 받은 글에 얼굴과 이름을 붙인다(개인 대화는 시안처럼 말풍선만).
 */
@Composable
internal fun MsgItem(
    l: MsgLine,
    me: String,
    group: Boolean,
    photo: String?,
    play: Boolean,
    flash: Boolean,
    query: String,
    mentionNames: List<String>,
    onMenu: (Rect) -> Unit,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onFile: (FileRef) -> Unit,
    onQuote: (String) -> Unit,
    onFailed: () -> Unit,
    nameOf: (String) -> String,
    thumb: suspend (FileRef) -> File?,
) {
    val m = l.m
    val sch = m.scheduled()
    val menuOk = l.send == Send.DONE && m.id.isNotEmpty() && !m.gone && !m.bad && !sch && !m.sys
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val thr = with(LocalDensity.current) { 64.dp.toPx() }

    // 들어오는 움직임: 내 글은 아래에서 살짝 튀어 오르고, 받은 글은 왼쪽에서 미끄러져 들어온다
    val enter = remember(m.id) { Animatable(if (play) 0f else 1f) }
    LaunchedEffect(m.id) {
        if (play) enter.animateTo(1f, if (l.mine) spring(dampingRatio = 0.55f, stiffness = 420f) else tween(320))
    }
    // 밀어서 답장
    var dx by remember { mutableFloatStateOf(0f) }
    var armed by remember { mutableStateOf(false) }
    val drag = rememberDraggableState { d ->
        val k = if (dx < -thr) 0.35f else 1f // 넘어가면 뻑뻑하게
        dx = (dx + d * k).coerceIn(-thr * 1.6f, 0f)
        val a = dx <= -thr
        if (a != armed) { armed = a; if (a) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    }
    val reply by rememberUpdatedState(onReply)
    // 두 번 눌러 ❤️: 말풍선 위에 하트가 커졌다 사라진다
    val heart = remember { Animatable(0f) }
    val bg by animateColorAsState(if (flash) Centum.Gold.copy(alpha = 0.3f) else Color.Transparent, tween(if (flash) 150 else 900), label = "flash")

    Box(
        Modifier.fillMaxWidth().background(bg).then(
            if (menuOk) Modifier.draggable(
                drag, Orientation.Horizontal,
                onDragStopped = {
                    if (armed) reply()
                    armed = false
                    animate(dx, 0f, animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)) { v, _ -> dx = v }
                },
            ) else Modifier,
        ),
    ) {
        if (dx < -1f) {
            val k = (-dx / thr).coerceIn(0f, 1f)
            Icon(
                Icons.AutoMirrored.Filled.Reply, null, tint = Centum.Navy,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 18.dp)
                    .graphicsLayer { alpha = k; val s = 0.6f + 0.4f * k + if (armed) 0.15f else 0f; scaleX = s; scaleY = s }
                    .size(32.dp).background(Centum.NavySoft, CircleShape).padding(6.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth()
                .offset { IntOffset(dx.roundToInt(), 0) }
                .graphicsLayer {
                    val v = enter.value
                    if (l.mine) {
                        transformOrigin = TransformOrigin(1f, 1f)
                        translationY = (1f - v) * 22.dp.toPx(); val s = 0.82f + 0.18f * v; scaleX = s; scaleY = s
                        alpha = (0.2f + 0.8f * v).coerceIn(0f, 1f)
                    } else {
                        transformOrigin = TransformOrigin(0f, 1f)
                        translationX = (1f - v) * -10.dp.toPx(); val s = 0.96f + 0.04f * v; scaleX = s; scaleY = s
                        alpha = v.coerceIn(0f, 1f)
                    }
                }
                .padding(start = 14.dp, end = 14.dp, top = if (l.cont) 3.dp else 10.dp),
            horizontalArrangement = if (l.mine) Arrangement.End else Arrangement.Start,
        ) {
            val box = remember { arrayOf(Rect.Zero) }
            val menu by rememberUpdatedState(onMenu)
            val react by rememberUpdatedState(onReact)
            val failed by rememberUpdatedState(onFailed)
            val mineHeart by rememberUpdatedState(m.rx[me] == RX[0])
            val hollow = m.gone || m.bad
            val navy = l.mine && !hollow
            val shape: Shape = when {
                l.cont -> RoundedCornerShape(16.dp)
                l.mine -> RoundedCornerShape(topStart = 16.dp, topEnd = 4.dp, bottomEnd = 16.dp, bottomStart = 16.dp)
                else -> RoundedCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 16.dp)
            }

            val bubble: @Composable (Modifier) -> Unit = { mod ->
                Box(mod) {
                    Surface(
                        shape = shape,
                        color = when { hollow -> Color.Transparent; l.mine -> Centum.Navy; else -> Centum.Paper },
                        modifier = Modifier
                            .graphicsLayer { alpha = if (l.send == Send.SENDING) 0.6f else if (sch) 0.72f else 1f }
                            .onGloballyPositioned { box[0] = it.boundsInRoot() }
                            .then(
                                when {
                                    l.send == Send.FAILED -> Modifier.border(1.dp, Centum.Danger, shape)
                                    hollow -> Modifier.border(1.dp, Centum.Border, shape)
                                    else -> Modifier
                                },
                            )
                            .pointerInput(menuOk, l.send) {
                                detectTapGestures(
                                    onTap = { if (l.send == Send.FAILED) failed() },
                                    onDoubleTap = if (!menuOk) null else { _ ->
                                        if (!mineHeart) react(RX[0])
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        scope.launch { heart.snapTo(0.001f); heart.animateTo(1f, tween(750)); heart.snapTo(0f) }
                                    },
                                    onLongPress = if (!menuOk) null else { _ ->
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        menu(box[0])
                                    },
                                )
                            }
                            .semantics { if (menuOk) contentDescription = "메시지. 두 번 눌러 하트, 길게 눌러 메뉴" },
                    ) {
                        BubbleBody(l, navy, query, mentionNames, nameOf, onQuote, onFile, thumb, if (menuOk) { { menu(box[0]) } } else null)
                    }
                    if (heart.value > 0f) Text(
                        "❤️", fontSize = 44.sp,
                        modifier = Modifier.align(Alignment.Center).graphicsLayer {
                            val v = heart.value
                            val s = if (v < 0.3f) v / 0.3f * 1.3f else 1.3f - (v - 0.3f) / 0.7f * 0.3f
                            scaleX = s; scaleY = s; alpha = if (v < 0.6f) 1f else 1f - (v - 0.6f) / 0.4f
                        },
                    )
                }
            }
            val reactions: @Composable () -> Unit = {
                if (m.rx.isNotEmpty() && !m.gone) Row(Modifier.padding(top = 4.dp).animateContentSize(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    RX.filter { e -> m.rx.values.contains(e) }.forEach { e ->
                        RxChip(e, m.rx.values.count { it == e }, m.rx[me] == e, menuOk, nameList = m.rx.filterValues { it == e }.keys.joinToString(", ") { if (it == me) "나" else nameOf(it) }) { onReact(e) }
                    }
                }
            }

            if (l.mine) {
                Column(Modifier.weight(1f, fill = false).padding(start = 56.dp), horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
                        Meta(l, sch, end = true)
                        bubble(Modifier.weight(1f, fill = false))
                    }
                    reactions()
                }
            } else {
                if (group) {
                    if (l.cont) Spacer(Modifier.width(36.dp))
                    else Avatar(if (m.bad) "?" else if (m.uid.isEmpty()) "안내" else l.who, if (m.bad || m.uid.isEmpty()) null else photo, m.bad || m.uid.isEmpty())
                    Spacer(Modifier.width(8.dp))
                }
                Column(Modifier.weight(1f, fill = false).padding(end = 40.dp)) {
                    if (group && !l.cont) Text(l.who, Modifier.padding(bottom = 4.dp), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Centum.Ink2)
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        bubble(Modifier.weight(1f, fill = false))
                        Meta(l, sch, end = false)
                    }
                    reactions()
                }
            }
        }
    }
}

/** 말풍선 옆의 작은 글자: 읽음 · 수정됨 · 시각(시안처럼 내 글은 왼쪽, 받은 글은 오른쪽) */
@Composable
private fun Meta(l: MsgLine, sch: Boolean, end: Boolean) {
    val m = l.m
    Column(Modifier.padding(bottom = 1.dp), horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
        when (l.send) {
            Send.SENDING -> Text("보내는 중", fontSize = 11.sp, color = Centum.Muted)
            Send.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(13.dp), tint = Centum.Danger)
                Text(" 보내지 못함", fontSize = 11.sp, color = Centum.Danger, fontWeight = FontWeight.Bold)
            }
            Send.DONE -> {
                l.rd?.let { Text(it, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = if (it.contains("안 읽음")) Centum.GoldMid else Centum.Navy) }
                if (m.ed > 0 && !m.gone) Text("수정됨", fontSize = 11.sp, color = Centum.Muted)
                if (m.sch) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Schedule, null, Modifier.size(11.dp), tint = Centum.GoldMid)
                    Text(" 예약 " + fmt(schFmt, m.at), fontSize = 11.sp, color = if (sch) Centum.GoldMid else Centum.Muted)
                } else if (l.showTime && m.at > 0) Text(fmt(timeFmt, m.at), fontSize = 11.sp, color = Centum.Muted)
            }
        }
    }
}

@Composable
private fun BubbleBody(
    l: MsgLine, navy: Boolean, query: String, mentionNames: List<String>, nameOf: (String) -> String,
    onQuote: (String) -> Unit, onFile: (FileRef) -> Unit, thumb: suspend (FileRef) -> File?, onMenu: (() -> Unit)?,
) {
    val m = l.m
    val fg = if (navy) Centum.Paper else Centum.Ink
    val sub = if (navy) Color.White.copy(alpha = 0.72f) else Centum.Muted
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            m.gone -> Text("메시지를 보내기 취소했습니다", fontSize = 14.sp, color = Centum.Muted, fontStyle = FontStyle.Italic)
            m.bad -> Text("이 메시지는 열 수 없습니다.", fontSize = 14.sp, color = Centum.Danger, fontStyle = FontStyle.Italic)
            else -> {
                m.re?.let { re ->
                    Row(
                        Modifier.height(IntrinsicSize.Min).clip(RoundedCornerShape(8.dp))
                            .background(if (navy) Color.White.copy(alpha = 0.12f) else Centum.Sand)
                            .clickable(onClickLabel = "원래 메시지로 가기") { onQuote(re.i) }.padding(end = 10.dp),
                    ) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(if (navy) Centum.Gold else Centum.Navy))
                        Column(Modifier.padding(start = 8.dp, top = 5.dp, bottom = 5.dp)) {
                            Text((if (re.u.isEmpty()) "안내" else nameOf(re.u)) + "에게 답장", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (navy) Centum.Gold else Centum.Navy)
                            Text(re.t.ifEmpty { "(내용 없음)" }, fontSize = 13.sp, color = sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (m.text.isNotEmpty()) {
                    val rich = remember(m.text, mentionNames, query, navy) {
                        richText(m.text, if (navy) Centum.Gold else Centum.Navy, mentionNames, query, if (navy) HitOnNavy else Hit)
                    }
                    Text(rich, fontSize = 15.sp, lineHeight = 23.sp, color = fg)
                }
                m.file?.takeIf { it.ok }?.let { f -> FileCard(f, navy, onFile, thumb, onMenu, query) }
                if (m.task.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Checklist, null, Modifier.size(14.dp), tint = if (navy) Centum.Gold else Centum.GoldDeep)
                    Text(" 업무 과제 · 웹에서 열기", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (navy) Centum.Gold else Centum.GoldDeep)
                }
            }
        }
    }
}

/** 공감 한 가지(이모지와 사람 수). 누르면 나도 같은 공감(이미 했으면 취소). 수가 바뀌면 톡 튄다. */
@Composable
private fun RxChip(e: String, n: Int, mine: Boolean, enabled: Boolean, nameList: String, onClick: () -> Unit) {
    val pop = remember { Animatable(1f) }
    val last = remember { intArrayOf(n) }
    LaunchedEffect(n) {
        if (last[0] != n) { last[0] = n; pop.snapTo(1.3f); pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 600f)) }
    }
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }
            .clip(shape).background(if (mine) Centum.NavySoft else Centum.Paper)
            .border(1.dp, if (mine) Centum.Navy.copy(alpha = 0.35f) else Centum.Line, shape)
            .clickable(enabled = enabled, onClickLabel = (RX_N[e] ?: e) + if (mine) " 취소" else "") { onClick() }
            .semantics { contentDescription = "${RX_N[e] ?: e} ${n}명: $nameList" }
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) { Text("$e $n", fontSize = 13.sp, color = if (mine) Centum.Navy else Centum.Ink2, fontWeight = if (mine) FontWeight.Bold else FontWeight.Normal) }
}

private fun sizeText(n: Long) = when {
    n >= 1048576 -> String.format(Locale.KOREA, "%.1fMB", n / 1048576.0)
    n >= 1024 -> "${n / 1024}KB"
    else -> "${n}B"
}

/** 파일(시안): 왼쪽에 네모난 종류 표시, 오른쪽에 이름과 크기. 그림이면 위에 미리보기. */
@Composable
private fun FileCard(f: FileRef, navy: Boolean, onFile: (FileRef) -> Unit, thumb: suspend (FileRef) -> File?, onMenu: (() -> Unit)?, query: String) {
    val ext = f.name.substringAfterLast('.', "").lowercase()
    val image = ext in setOf("png", "jpg", "jpeg", "gif", "webp")
    // 누르면 열고, 길게 누르면 메시지 메뉴(파일만 보낸 메시지도 답장·보내기 취소를 할 수 있게)
    Column(
        Modifier.clip(RoundedCornerShape(10.dp)).combinedClickable(onClick = { onFile(f) }, onLongClick = onMenu, onLongClickLabel = "메시지 메뉴"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (image) {
            val bmp by produceState<ImageBitmap?>(null, f.asset) {
                value = withContext(Dispatchers.IO) { runCatching { thumb(f)?.let { decodeSampled(it, 900) } }.getOrNull() }
            }
            bmp?.let { Image(it, f.name, Modifier.widthIn(max = 240.dp).heightIn(max = 240.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Fit) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(if (navy) Color.White.copy(alpha = 0.14f) else Centum.NavySoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    when { image -> Icons.Outlined.Image; ext == "mp4" || ext == "webm" -> Icons.Outlined.Movie; else -> Icons.Outlined.Description },
                    null, tint = if (navy) Centum.Gold else Centum.Navy, modifier = Modifier.size(20.dp),
                )
            }
            Column {
                val name = f.name.ifBlank { "파일" }
                Text(
                    remember(name, query, navy) { richText(name, if (navy) Centum.Paper else Centum.Ink, emptyList(), query, if (navy) HitOnNavy else Hit) },
                    fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (navy) Centum.Paper else Centum.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(sizeText(f.size) + " · 눌러서 보기", fontSize = 12.sp, color = if (navy) Color.White.copy(alpha = 0.72f) else Centum.Muted)
            }
        }
    }
}

// ── 입력 중(웹 drawTyping: 말풍선 안에서 점 세 개가 차례로 튄다) ──

@Composable
internal fun TypingBubble(names: String, first: String, photo: String?, group: Boolean) {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(250)) }
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 6.dp)
            .graphicsLayer { alpha = p.value; translationX = (1f - p.value) * -10.dp.toPx() }
            .semantics(mergeDescendants = true) { contentDescription = "$names 입력 중" },
    ) {
        if (group) { Avatar(first, photo); Spacer(Modifier.width(8.dp)) }
        Column {
            if (group) Text("$names 입력 중", Modifier.padding(bottom = 4.dp), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Centum.Ink2)
            Surface(shape = RoundedCornerShape(topStart = 4.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 16.dp), color = Centum.Paper) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 15.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) { repeat(3) { Dot(it) } }
            }
        }
    }
}

@Composable
private fun Dot(i: Int) {
    val t = rememberInfiniteTransition(label = "typing")
    val v = t.animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing), initialStartOffset = StartOffset(i * 160)), label = "dot")
    Box(
        Modifier.size(7.dp).graphicsLayer {
            val x = v.value
            val k = when { x < 0.3f -> x / 0.3f; x < 0.6f -> 1f - (x - 0.3f) / 0.3f; else -> 0f }
            translationY = -5.dp.toPx() * k; alpha = 0.45f + 0.55f * k
        }.background(Centum.Faint, CircleShape),
    )
}

// ── 길게 누른 메시지: 바로 위에 공감 줄, 아래에 메뉴(카카오톡·인스타그램 DM처럼) ──

internal data class ActItem(val label: String, val icon: ImageVector, val danger: Boolean = false, val run: () -> Unit)

@Composable
internal fun MsgActions(anchor: Rect, mine: Boolean, current: String?, items: List<ActItem>, onReact: (String) -> Unit, onDismiss: () -> Unit) {
    BackHandler(onBack = onDismiss)
    var origin by remember { mutableStateOf<Offset?>(null) }
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 520f)) }
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .background(Centum.Navy.copy(alpha = 0.22f))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        val o = origin ?: return@Box
        val grow = Modifier.graphicsLayer {
            val v = p.value; scaleX = 0.85f + 0.15f * v; scaleY = 0.85f + 0.15f * v; alpha = v.coerceIn(0f, 1f)
            transformOrigin = TransformOrigin(if (mine) 1f else 0f, 0.5f)
        }
        Layout(
            content = {
                Surface(shape = RoundedCornerShape(28.dp), color = Centum.Paper, shadowElevation = 8.dp, modifier = grow) {
                    Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                        RX.forEachIndexed { i, e -> EmojiButton(e, current == e, i) { onReact(e) } }
                    }
                }
                Surface(shape = RoundedCornerShape(16.dp), color = Centum.Paper, shadowElevation = 8.dp, modifier = grow.width(232.dp)) {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        items.forEachIndexed { i, it ->
                            if (i > 0 && it.danger) HorizontalDivider(color = Centum.Line)
                            Row(
                                Modifier.fillMaxWidth().clickable { it.run() }.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(it.label, Modifier.weight(1f), color = if (it.danger) Centum.Danger else Centum.Ink, fontSize = 15.sp)
                                Icon(it.icon, null, tint = if (it.danger) Centum.Danger else Centum.Ink2, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            },
        ) { ms, c ->
            val loose = c.copy(minWidth = 0, minHeight = 0)
            val bar = ms[0].measure(loose); val card = ms[1].measure(loose)
            layout(c.maxWidth, c.maxHeight) {
                val pad = 8.dp.roundToPx(); val gap = 6.dp.roundToPx()
                val top = (anchor.top - o.y).roundToInt(); val bottom = (anchor.bottom - o.y).roundToInt()
                val left = (anchor.left - o.x).roundToInt(); val right = (anchor.right - o.x).roundToInt()
                val maxH = c.maxHeight
                // 공감 줄은 말풍선 바로 위, 위에 자리가 없으면 맨 위에
                val by = (top - bar.height - gap).coerceIn(pad, maxOf(pad, maxH - bar.height - card.height - gap - pad))
                // 메뉴는 말풍선 바로 아래, 아래에 자리가 없으면 공감 줄 바로 아래(말풍선 위를 덮는다)
                var cy = bottom + gap
                if (cy + card.height > maxH - pad) cy = maxOf(by + bar.height + gap, maxH - pad - card.height)
                val bx = (if (mine) right - bar.width else left).coerceIn(pad, maxOf(pad, c.maxWidth - bar.width - pad))
                val cx = (if (mine) right - card.width else left).coerceIn(pad, maxOf(pad, c.maxWidth - card.width - pad))
                bar.place(bx, by); card.place(cx, cy)
            }
        }
    }
}

@Composable
private fun EmojiButton(e: String, on: Boolean, i: Int, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(i * 28L); pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 500f)) }
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(if (on) Centum.NavySoft else Color.Transparent)
            .clickable(interactionSource = src, indication = null, onClickLabel = (RX_N[e] ?: e) + if (on) " 취소" else "") { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(e, fontSize = 26.sp, modifier = Modifier.graphicsLayer { val s = pop.value * if (pressed) 1.35f else 1f; scaleX = s; scaleY = s })
    }
}
