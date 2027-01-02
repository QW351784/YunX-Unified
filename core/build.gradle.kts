/*
 * YunX (云析) - Unified shared core.
 * Copyright (C) 2026 CYQawa and YunX contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.library)
}

kotlin {
    androidTarget {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                // 纯协议/DTO 只放 commonMain；平台实现放 jvmAndAndroidMain 或各自 actual
            }
        }
        val jvmAndAndroidMain by creating {
            dependsOn(commonMain)
            dependencies {
                // 公开 API（ChunkDownloader/HlsDownloader 等）暴露 OkHttp 类型与 Flow/suspend，需 api 传递到 androidApp/windowsApp 运行时
                api(libs.okhttp)
                api(libs.kotlinx.coroutines.core)
            }
        }
        val androidMain by getting { dependsOn(jvmAndAndroidMain) }
        val jvmMain by getting {
            dependsOn(jvmAndAndroidMain)
            dependencies {
                // Android 自带 org.json；桌面 JVM 需要显式依赖
                implementation(libs.org.json)
            }
        }
        val jvmTest by getting {
            dependencies {
                implementation(libs.junit)
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.coroutines.test)
                implementation(libs.okhttp.mockwebserver)
            }
        }
    }
}

android {
    namespace = "com.yunx.core"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
