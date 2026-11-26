package kr.centum.intranet.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kr.centum.intranet.CentumApp
import kr.centum.intranet.core.Server
import kr.centum.intranet.core.auth.AuthRepository
import kr.centum.intranet.ui.theme.Centum

@Composable
fun LoginScreen() {
    val graph = (LocalContext.current.applicationContext as CentumApp).graph
    val scope = rememberCoroutineScope()
    var id by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().imePadding().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, androidx.compose.ui.Alignment.CenterVertically),
    ) {
        Text("센텀 업무", style = MaterialTheme.typography.headlineMedium)
        Text("인트라넷 아이디로 로그인합니다. 가입은 인트라넷(웹)에서 해 주세요.", color = Centum.Muted)
        OutlinedTextField(id, { id = it }, label = { Text("아이디") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next))
        OutlinedTextField(pw, { pw = it }, label = { Text("비밀번호") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done))
        note?.let { Text(it, color = Centum.Danger) }
        Button(
            onClick = {
                busy = true; note = null
                scope.launch {
                    val r = graph.auth.signIn(id, pw)
                    if (r is AuthRepository.LoginResult.Error) note = r.message
                    busy = false
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "들어가는 중…" else "로그인") }
        if (Server.isTestServer) Text("시험 서버입니다. 실제 의뢰인 자료는 넣지 마세요.", color = Centum.Warn, style = MaterialTheme.typography.bodySmall)
    }
}
