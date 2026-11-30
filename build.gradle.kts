buildscript {
    val objectboxVersion by extra("5.3.0")
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath("io.objectbox:objectbox-gradle-plugin:$objectboxVersion")
    }
}

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.kapt) apply false
    alias(libs.plugins.kotlin.parcelize) apply false
}

tasks.register("clean", Delete::class) {
    delete(rootProject.buildDir)
}

tasks.register("assembleDebugClone") {
    dependsOn(":app:assembleClone")
    description = "Build the clone (co-installable) debug APK with package name suffix .clone"
}

// ===== Hermes: 安卓打包的两处硬性修正（放在根脚本，子模块也能覆盖到）=====
// 1) terminal 子模块里 libsudo.so 是 2 字节占位文件（内容 "$@"），不是 ELF。
//    AGP 默认会用 llvm-strip 处理 lib 目录下的 .so → "not a valid object file" 直接构建失败。
//    子模块是别人的仓库（AAswordman/OperitTerminalCore），改不了，只能在这里统一关掉 strip。
// 2) libnodebin.so 其实是 Node 可执行文件，被 strip 会出问题，同样跳过。
subprojects {
    val keepLibs = listOf("**/libsudo.so", "**/libnodebin.so")
    plugins.withId("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> {
            packaging.jniLibs.keepDebugSymbols.addAll(keepLibs)
        }
    }
    plugins.withId("com.android.application") {
        extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
            packaging.jniLibs.keepDebugSymbols.addAll(keepLibs)
        }
    }
}
