import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.android.build.api.instrumentation.InstrumentationScope
import com.android.build.api.instrumentation.FramesComputationMode
import com.heihun.build.OcrNativeLoadVisitorFactory

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The default app/build directory is held by a stale handle on this machine; use a dedicated output root.
layout.buildDirectory.set(layout.projectDirectory.dir(providers.gradleProperty("plp.buildDirectory").getOrElse("build-out")))

// Release signing is private and explicit. Debug builds need no release credentials.
val signingEnvironment = listOf("PLP_KEYSTORE_PATH", "PLP_STORE_PASSWORD", "PLP_KEY_ALIAS", "PLP_KEY_PASSWORD")
    .associateWith { providers.environmentVariable(it).orNull?.takeIf(String::isNotBlank) }
val signingConfigured = signingEnvironment.values.all { it != null }
val privateKeystore = signingEnvironment["PLP_KEYSTORE_PATH"]?.let { rootProject.file(it) }

gradle.taskGraph.whenReady {
    if (allTasks.any { it.project == project && it.name.contains("Release") }) {
        check(signingConfigured) {
            "Private Release signing requires: " + signingEnvironment.filterValues { it == null }.keys.joinToString()
        }
        check(privateKeystore?.isFile == true) { "Private Release keystore file does not exist" }
    }
}

// Source identity stays stable for unchanged inputs; BUILD_DATE separately records this build's time.
// Include paths and lengths so renames/deletions and assets/config changes affect the identity.
val sourceFingerprint = providers.provider {
    val sources = fileTree("src") {
        include("main/**", "debug/**", "release/**")
    }.files
    val configuration = listOf(
        file("build.gradle.kts"), file("proguard-rules.pro"),
        rootProject.file("build.gradle.kts"), rootProject.file("settings.gradle.kts"),
        rootProject.file("gradle.properties"), rootProject.file("gradle/wrapper/gradle-wrapper.properties"),
        rootProject.file("gradle/libs.versions.toml")
    ).filter { it.isFile }
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update("pixivplus-source-v1".toByteArray(Charsets.UTF_8))
    (sources + configuration + rootProject.fileTree("buildSrc/src").files + rootProject.file("buildSrc/build.gradle"))
        .distinct().sortedBy { it.relativeTo(rootProject.projectDir).invariantSeparatorsPath }
        .forEach { source ->
            val path = source.relativeTo(rootProject.projectDir).invariantSeparatorsPath.toByteArray(Charsets.UTF_8)
            val content = source.readBytes()
            digest.update(ByteBuffer.allocate(4).putInt(path.size).array())
            digest.update(path)
            digest.update(ByteBuffer.allocate(8).putLong(content.size.toLong()).array())
            digest.update(content)
        }
    "src-" + digest.digest().take(12).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

// 构建日期始终使用固定 UTC+8，不依赖构建机默认时区；保留 24 小时制 HH。
val buildDate = LocalDateTime.now(ZoneOffset.ofHours(8))
    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH:mm:ss", Locale.ROOT))

android {
    namespace = "com.heihun.pixivplus"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.heihun.pixivplus"
        minSdk = 26
        targetSdk = 34
        versionCode = 17
        versionName = "1.1.6"

        buildConfigField("String", "BUILD_FINGERPRINT", "\"${sourceFingerprint.get()}\"")
        buildConfigField("String", "BUILD_DATE", "\"$buildDate\"")
    }

    signingConfigs {
        create("release") {
            if (signingConfigured) {
                storeFile = privateKeystore
                storePassword = signingEnvironment["PLP_STORE_PASSWORD"]
                keyAlias = signingEnvironment["PLP_KEY_ALIAS"]
                keyPassword = signingEnvironment["PLP_KEY_PASSWORD"]
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    // Java interfaces remain in the APK. OCR native code is fetched only by an explicit settings action.
    packaging.jniLibs.excludes += setOf("**/libonnxruntime*.so", "**/libtesseract.so", "**/libleptonica.so",
        "**/libjpeg.so", "**/libpngx.so")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    sourceSets.getByName("test").resources.apply {
        srcDir("src/main")
        include("assets/pixivplus/i18n/*.json")
    }
}

androidComponents.onVariants { variant ->
    variant.instrumentation.transformClassesWith(OcrNativeLoadVisitorFactory::class.java, InstrumentationScope.ALL) { }
    variant.instrumentation.setAsmFramesComputationMode(FramesComputationMode.COPY_FRAMES)
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.luckypray:dexkit:2.0.6")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.24.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
