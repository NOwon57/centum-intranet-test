import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Firebase 설정 파일(google-services.json)이 있을 때만 FCM 플러그인을 켠다. 없어도 빌드는 된다(푸시만 꺼짐).
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

// 서버 주소와 공개(anon) 키. 기본값은 시험 서버이고, local.properties의 supabase.url / supabase.key로 바꿀 수 있다.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val supabaseUrl: String = localProps.getProperty("supabase.url") ?: "https://tgnzmwvfvackjldwngxn.supabase.co"
val supabaseKey: String = localProps.getProperty("supabase.key")
    ?: "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InRnbnptd3ZmdmFja2psZHduZ3huIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTI2NzY1NDEsImV4cCI6MjEwODI1MjU0MX0.YgpXVAHXFibMACKUxGV6UegoZMvTFwSFma_xkdjYHQU"

android {
    namespace = "kr.centum.intranet"
    compileSdk {
        version = release(37) { minorApiLevel = 2 } // 최신 AndroidX(Compose 1.13)가 37.1 이상을 요구
    }

    defaultConfig {
        applicationId = "kr.centum.intranet" // 출시 전에 확정할 것(Play에 올린 뒤에는 바꿀 수 없음)
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_KEY", "\"$supabaseKey\"")
        buildConfigField("boolean", "TEST_SERVER", "${supabaseUrl.contains("tgnzmwvfvackjldwngxn")}")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.biometric)
    // MainActivity가 FragmentActivity라서 직접 지정한다. biometric 1.1.0이 끌어오는 fragment 1.2.5는
    // 권한 요청 번호를 16비트로만 받아, 알림 권한을 물을 때 앱이 튕긴다(1.3.0부터 고쳐짐).
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.work.runtime)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)

    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.auth)
    implementation(libs.supabase.postgrest)
    implementation(libs.supabase.realtime)
    implementation(libs.supabase.storage)
    implementation(libs.supabase.functions)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)

    testImplementation(libs.junit)
}
