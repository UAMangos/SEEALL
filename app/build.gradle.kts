import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// модель лица скачивается при сборке и проверяется по SHA-256 (как в mediapipe-samples)
val faceModel = file("src/main/assets/face_landmarker.task")
val downloadFaceModel = tasks.register("downloadFaceModel") {
    outputs.file(faceModel)
    onlyIf { !faceModel.exists() }
    doLast {
        faceModel.parentFile.mkdirs()
        val tmp = File(faceModel.path + ".tmp")
        URI("https://huggingface.co/litert-community/MediaPipe-FaceLandmarker/resolve/cfb66f449dc5cb9f8dada3d52174d4cdae1c9ef1/face_landmarker.task")
            .toURL().openStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        val hash = MessageDigest.getInstance("SHA-256").digest(tmp.readBytes()).joinToString("") { "%02x".format(it) }
        if (hash != "64184e229b263107bc2b804c6625db1341ff2bb731874b0bcc2fe6544e0bc9ff") {
            tmp.delete()
            throw GradleException("face_landmarker.task: checksum mismatch")
        }
        tmp.renameTo(faceModel)
    }
}
tasks.named("preBuild") { dependsOn(downloadFaceModel) }

android {
    namespace = "com.invisible.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.invisible.app"
        minSdk = 33
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        // Filament тянет нативные библиотеки; оставляем только arm64 (Samsung S24), чтобы APK не раздувался
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
        }
    }

    // Sceneview публикует Java 21 байткод с inline-функциями, поэтому target 21 (JDK 21 в workflow уже стоит)
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1,LICENSE}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.navigation.compose)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.play.services.location)
    implementation("com.google.mlkit:face-detection:16.1.7")
    // 478 точек лица (Apache 2.0), версия как в официальном примере Google
    implementation("com.google.mediapipe:tasks-vision:1.4.0")
    // распознавание речи без интернета (версии из официального vosk-android-demo)
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("jp.co.cyberagent.android:gpuimage:2.1.0")
    implementation(libs.sceneview)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
}
