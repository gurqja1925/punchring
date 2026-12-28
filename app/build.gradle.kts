import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keyDir = File(System.getProperty("user.home"), "keys")
val signing = Properties().apply {
    File(keyDir, "punchring-sideload.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "app.punchring"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.punchring"
        minSdk = 33
        targetSdk = 35
        versionCode = 6
        versionName = "0.4.0"
    }
    signingConfigs {
        create("sideload") {  // 직접 설치용 키. 레포 밖(~/keys)에 둔다
            storeFile = File(keyDir, "punchring-sideload.keystore")
            storePassword = signing.getProperty("storePassword")
            keyAlias = "sideload"
            keyPassword = signing.getProperty("storePassword")
        }
    }
    // 키가 없으면 서명 없이 빌드된다. 그때는 assembleDebug 를 쓴다
    buildTypes { release { if (signing.isNotEmpty()) signingConfig = signingConfigs.getByName("sideload") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.maxHeapSize = "1g" } } }   // 그림 시험이 기본 512MB 를 넘는다
}

dependencies {
    // 앱에는 라이브러리를 넣지 않는다(안드로이드 기본 API 만). 컴퓨터 없이 권한을 받는 Shizuku(MIT)만 예외다: core/ShizukuGate
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // 아래는 시험용
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
