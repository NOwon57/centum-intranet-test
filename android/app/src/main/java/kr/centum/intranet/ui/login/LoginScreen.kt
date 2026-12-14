package kr.centum.intranet.ui.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kr.centum.intranet.CentumApp
import kr.centum.intranet.R
import kr.centum.intranet.core.Server
import kr.centum.intranet.core.auth.AuthRepository
import kr.centum.intranet.ui.theme.Centum

/** 로그인(시안 Login): 사무소 표시 · 제목 · 아이디/비밀번호 · 로그인 · 안내 */
@Composable
fun LoginScreen() {
    val graph = (LocalContext.current.applicationContext as CentumApp).graph
    val scope = rememberCoroutineScope()
    var id by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (busy || id.isBlank() || pw.isEmpty()) return
        busy = true; note = null
        scope.launch {
            val r = graph.auth.signIn(id.trim(), pw)
            if (r is AuthRepository.LoginResult.Error) note = r.message
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(Centum.Paper).windowInsetsPadding(WindowInsets.safeDrawing).imePadding().verticalScroll(rememberScrollState()),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 72.dp, bottom = 36.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Image(painterResource(R.drawable.logo_c), "센텀 법무사 사무소 로고", Modifier.width(190.dp).height(86.dp), contentScale = ContentScale.Fit)
            Image(painterResource(R.drawable.logo_en), "CENTUM LAW OFFICE", Modifier.width(230.dp).height(11.dp), contentScale = ContentScale.Fit)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("센텀 업무", fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.52).sp, color = Centum.Ink)
                Text("인트라넷 아이디로 로그인합니다.", fontSize = 15.sp, lineHeight = 24.sp, color = Centum.Muted)
            }
            Field("아이디", id, { id = it.take(30) }, "영문 소문자·숫자 3~30자", KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next, autoCorrectEnabled = false))
            Field(
                "비밀번호", pw, { pw = it.take(72) }, "8자 이상",
                KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                password = true, onDone = ::submit,
            )
            note?.let { Text(it, fontSize = 14.sp, color = Centum.Danger) }
            Button(
                onClick = ::submit, enabled = !busy,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(54.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Centum.Navy, contentColor = Centum.Paper, disabledContainerColor = Centum.Navy.copy(alpha = 0.6f), disabledContentColor = Centum.Paper),
            ) { Text(if (busy) "들어가는 중…" else "로그인", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(24.dp))
        Column(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 32.dp, bottom = 34.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("가입과 비밀번호 초기화는 인트라넷(웹)에서 합니다.", fontSize = 13.sp, color = Centum.Muted, textAlign = TextAlign.Center)
            if (Server.isTestServer) Text(
                "시험 서버 · 실제 의뢰인 자료는 넣지 마세요",
                Modifier.clip(RoundedCornerShape(8.dp)).background(Centum.WarnSoft).padding(horizontal = 12.dp, vertical = 6.dp),
                fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Centum.WarnInk,
            )
        }
    }
}

/** 시안의 입력칸: 위에 이름표, 높이 52 · 둥근 12 · 테두리(누르면 남색) */
@Composable
private fun Field(
    label: String, value: String, onChange: (String) -> Unit, hint: String, keyboard: KeyboardOptions,
    password: Boolean = false, onDone: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Centum.Ink2)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(fontSize = 16.sp, color = Centum.Ink),
            cursorBrush = SolidColor(Centum.Navy),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = keyboard,
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label },
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp)).background(Centum.Paper)
                        .border(if (focused) 1.5.dp else 1.dp, if (focused) Centum.Navy else Centum.Border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) Text(hint, fontSize = 16.sp, color = Centum.Faint)
                    inner()
                }
            },
        )
    }
}
