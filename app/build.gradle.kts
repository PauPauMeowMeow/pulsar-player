import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val signingPropsFile = rootProject.file("keystore.properties")
val signingProps = Properties().apply {
    if (signingPropsFile.exists()) signingPropsFile.inputStream().use { load(it) }
}
val hasDistSigning = signingPropsFile.exists() &&
    signingProps.getProperty("storeFile")?.isNotBlank() == true

android {
    namespace = "dev.pulsar.player"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.pulsar.player"
        minSdk = 29
        targetSdk = 36
        versionCode = 5
        versionName = "1.3.1"
        if (providers.gradleProperty("pulsarArm64").orNull == "true") {
            ndk { abiFilters += "arm64-v8a" }
        }
    }

    buildFeatures {
        compose = true
    }

    signingConfigs {
        if (hasDistSigning) {
            create("dist") {
                val storePath = signingProps.getProperty("storeFile")
                val storeRef = if (File(storePath).isAbsolute) file(storePath) else rootProject.file(storePath)
                storeFile = storeRef
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        create("optimized") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (hasDistSigning) signingConfigs.getByName("dist") else signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.videolan.android:libvlc-all:3.7.8")
    implementation("io.github.kyant0:taglib:1.0.5")
    testImplementation("junit:junit:4.13.2")
}
