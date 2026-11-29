plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/libnodebin.so"
            // 探针只把 node 当外部进程跑，不需要老的 nodejs-mobile 动态库（49MB）
            excludes += "**/libnode.so"
            excludes += "**/libhermes_node_jni.so"
            excludes += "**/libhermes_emutls.so"
            excludes += "**/libc++_shared.so"
        }
    }

    namespace = "com.hermes.probe"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.hermes.probe"
        minSdk = 30
        targetSdk = 30
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters.add("arm64-v8a") }
    }

    buildTypes { getByName("release") { isMinifyEnabled = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

// 只搬 node 可执行文件；老的 libnode.so / JNI 库一概不进探针
val copyNodeForProbe by tasks.registering(Copy::class) {
    dependsOn(":app:hermesFetchNodeExe")
    from("../app/src/main/jniLibs/arm64-v8a/libnodebin.so")
    into("src/main/jniLibs/arm64-v8a")
}
val copyDshForProbe by tasks.registering(Copy::class) {
    dependsOn(":app:hermesPackDsh")
    from("../app/src/main/assets/dsh")
    into("src/main/assets/dsh")
}
val copyNodeAssetsForProbe by tasks.registering(Copy::class) {
    dependsOn(":app:hermesFetchNodeExe")
    from("../app/src/main/assets/termux")
    into("src/main/assets/termux")
}
tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(copyNodeForProbe, copyNodeAssetsForProbe, copyDshForProbe)
}

// 每次构建前把上次残留的库清掉（否则本地会一直带着 49MB 的旧文件）
tasks.matching { it.name == "preBuild" }.configureEach {
    doFirst {
        File(projectDir, "src/main/jniLibs/arm64-v8a").listFiles()?.forEach { f ->
            if (f.name != "libnodebin.so") f.delete()
        }
    }
}
