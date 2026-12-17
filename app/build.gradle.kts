import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// 배포용 서명 키. 저장소에는 올리지 않고 홈 폴더에 둔다. 파일이 없으면 release APK는 서명 없이 만들어진다.
val signingFile = File(System.getProperty("user.home"), "SlimeNews-key/keystore.properties")
val signing = Properties().apply {
    if (signingFile.exists()) signingFile.inputStream().use { load(it) }
}

android {
    namespace = "com.example.myapplication"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.myapplication"
        // ML Kit GenAI(Gemini Nano) Prompt API 요구사항
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (signingFile.exists()) {
            create("release") {
                storeFile = File(signingFile.parentFile, signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            // 켜면 WorkManager가 이름으로 찾아 만드는 클래스의 생성자가 지워져 새로고침이 실패한다.
            // 용량은 대부분 AI 모델이라 꺼도 크게 늘지 않는다.
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        // Java 17: 텍스트 블록(""" """), record, switch 식 사용
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        jniLibs {
            // Kiwi 라이브러리는 폰에서 쓰는 arm64 것만 넣는다 (x86_64 는 18MB)
            excludes += "lib/x86_64/libKiwiJava.so"
        }
    }
}

dependencies {
    // 화면 (XML 레이아웃 + Material 3 컴포넌트)
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.livedata)

    // 하이라이트·기사 저장
    implementation(libs.androidx.room.runtime)
    annotationProcessor(libs.androidx.room.compiler)

    // 온디바이스 AI (Gemini Nano via ML Kit GenAI Prompt API, Java 용 GenerativeModelFutures 사용)
    implementation(libs.mlkit.genai.prompt)

    // 문장 임베딩 (EmbeddingGemma 300M, LiteRT 런타임은 Google Play 서비스에서)
    implementation(libs.play.services.litert)
    // 한국어 형태소 분석기 Kiwi. 저장소에 올라와 있지 않아 GitHub 릴리스에서 받은 파일을 쓴다
    implementation(files("libs/kiwi-android-v0.26.0.aar"))

    // 백그라운드 작업 (세션이 열릴 때 뉴스 받기, 15분마다 속보 확인)
    implementation(libs.androidx.work.runtime)

    // RSS / HTML 파싱
    implementation(libs.jsoup)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
