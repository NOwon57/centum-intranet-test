package kr.centum.intranet.core

import kr.centum.intranet.BuildConfig

/** 서버(Supabase) 설정과, 웹 인트라넷과 똑같이 맞춰야 하는 규칙들. */
object Server {
    val url: String = BuildConfig.SUPABASE_URL
    val anonKey: String = BuildConfig.SUPABASE_KEY
    val isTestServer: Boolean = BuildConfig.TEST_SERVER

    /** 프로젝트 ref: https://<ref>.supabase.co 의 <ref> */
    val ref: String = url.removePrefix("https://").substringBefore('.')

    /** 웹과 같은 아이디 규칙: 영문 소문자·숫자(., _, - 가능) 3~30자 */
    private val LOGIN = Regex("^[a-z0-9][a-z0-9._-]{2,29}$")

    fun isValidLogin(login: String) = LOGIN.matches(login)

    /** 웹(index.html의 emailOf)과 같은 변환: 아이디 → 로그인용 이메일 */
    fun loginEmail(login: String) = "$login@login.$ref.supabase.co"
}
