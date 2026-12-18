plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.down.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.down.app"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    sourceSets.getByName("main") {
        jniLibs.srcDir(layout.buildDirectory.dir("rustJniLibs"))
    }
}

val ndkDir = System.getenv("ANDROID_NDK_HOME")
    ?: "${System.getenv("ANDROID_HOME")}/ndk/27.0.12077973"

val cargoBuild = tasks.register<Exec>("cargoBuild") {
    workingDir = rootProject.file("rust")
    val outDir = layout.buildDirectory.dir("rustJniLibs").get().asFile
    doFirst { outDir.mkdirs() }
    commandLine(
        "cargo", "ndk",
        "-t", "arm64-v8a",
        "-t", "armeabi-v7a",
        "-o", outDir.absolutePath,
        "build", "--release"
    )
    environment("ANDROID_NDK_HOME", ndkDir)
}

tasks.named("preBuild") { dependsOn(cargoBuild) }

dependencies {
    implementation(files("libs/rustls-platform-verifier-0.2.0.aar"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
