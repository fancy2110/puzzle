import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinxSerialization)
}

kotlin {
    androidTarget {
        @OptIn(ExperimentalKotlinGradlePluginApi::class)
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xexpect-actual-classes")
        }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            binaryOption("bundleId", "com.fancy2110.game.puzzle.composeapp")
            isStatic = true
        }
        iosTarget.compilations.all {
            compileTaskProvider.configure {
                compilerOptions {
                    freeCompilerArgs.add("-Xexpect-actual-classes")
                }
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(compose.components.uiToolingPreview)

            implementation(libs.androidx.lifecycle.viewmodel)
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.androidx.lifecycle.runtime.compose)

            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)

            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)

            implementation(libs.uuid)

            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor)

            implementation(project(":logger"))
        }

        androidMain.dependencies {
            implementation(compose.preview)
            implementation(libs.androidx.activity.compose)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.umeng.common)
            implementation(libs.umeng.asms)
        }

        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }

        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

android {
    namespace = "com.puzzle.game"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.puzzle.game"
        minSdk = 26
        targetSdk = 36
        // 允许通过 -PVERSION_CODE / -PVERSION_NAME 覆盖，便于发布流水线逐版本递增
        versionCode = providers.gradleProperty("VERSION_CODE").orElse("1").get().toInt()
        versionName = providers.gradleProperty("VERSION_NAME").orElse("1.0.0").get()
        manifestPlaceholders["UMENG_APP_KEY"] = providers.gradleProperty("UMENG_ANDROID_APP_KEY").orElse("").get()
        manifestPlaceholders["UMENG_CHANNEL"] = providers.gradleProperty("UMENG_CHANNEL").orElse("official").get()
        manifestPlaceholders["UMENG_ANALYTICS_ENABLED"] = providers.gradleProperty("UMENG_ANALYTICS_ENABLED").orElse("false").get()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    signingConfigs {
        create("release") {
            // 正式签名尚未确定：CI 通过 -PKEYSTORE_FILE 等传入固定的 debug keystore，
            // 保证每个版本签名一致、可覆盖升级。本地未传时回退到 debug keystore。
            val keystorePath = providers.gradleProperty("KEYSTORE_FILE").orNull
            if (keystorePath != null) {
                storeFile = file(keystorePath)
                storePassword = providers.gradleProperty("KEYSTORE_PASSWORD").orNull
                keyAlias = providers.gradleProperty("KEY_ALIAS").orNull
                keyPassword = providers.gradleProperty("KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        release {
            // 注意：将来换成正式 keystore 后，已安装的 debug 签名版本无法覆盖升级。
            signingConfig = if (providers.gradleProperty("KEYSTORE_FILE").isPresent) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }
}

// Copy demo resources into iOS framework bundle
tasks.register<Copy>("copyIosResources") {
    from("src/commonMain/composeResources/files")
    into("${buildDir}/ios-framework-resources")
}
tasks.matching { it.name.startsWith("link") && it.name.contains("FrameworkIos") }.configureEach {
    dependsOn("copyIosResources")
}

// ── iOS Simulator Run ────────────────────────────────────

tasks.register("iosSimulatorArm64Run") {
    group = "ios"
    description = "Build framework and launch iOS simulator"
    dependsOn("linkDebugFrameworkIosSimulatorArm64")
    doLast {
        val xcrun = "/usr/bin/xcrun"
        val deviceName = "iPad (A16)"
        val iosDirectory = file("${rootProject.projectDir}/iosApp")
        val derivedData = file("${iosDirectory}/build")

        // Boot simulator if not running
        providers.exec {
            commandLine(xcrun, "simctl", "boot", deviceName)
            isIgnoreExitValue = true
        }.result.get()
        // Open simulator
        providers.exec {
            commandLine("open", "-a", "Simulator")
        }.result.get()
        // Build through the workspace so CocoaPods integrations are preserved.
        providers.exec {
            workingDir = iosDirectory
            commandLine(
                xcrun, "xcodebuild",
                "-workspace", "iosApp.xcworkspace",
                "-scheme", "iosApp",
                "-configuration", "Debug",
                "-destination", "platform=iOS Simulator,name=$deviceName",
                "-derivedDataPath", derivedData.absolutePath,
                "build"
            )
        }.result.get()
        // Install and launch
        providers.exec {
            commandLine(xcrun, "simctl", "install", "booted",
                "${derivedData}/Build/Products/Debug-iphonesimulator/iosApp.app"
            )
        }.result.get()
        providers.exec {
            commandLine(xcrun, "simctl", "launch", "booted", "com.puzzle.game")
        }.result.get()
    }
}
