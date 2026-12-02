import java.util.Properties
import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 地图 key 只在本地 local.properties 里填，仓库里永远只保留空值。
// 没填时 App 仍能编译运行，地点页自动走「无地图」降级模式。
fun localProperty(name: String): String {
    val local = rootProject.file("local.properties")
    val fromFile = if (local.exists()) {
        Properties().apply { local.inputStream().use { load(it) } }.getProperty(name)
    } else {
        null
    }
    return (fromFile ?: System.getenv(name) ?: "").trim()
}
val amapKey = localProperty("AMAP_KEY")
// 手表应用签名指纹（Wear Engine 用）：包名_base64(公钥)，同样只在 local.properties 里填。
val watchFingerprint = localProperty("WATCH_FINGERPRINT")

android {
    namespace = "com.zerok.lighthub"
    compileSdk = 36
    // Rust 协议核心用 cargo-ndk 交叉编译，需要这个版本的 NDK（SDK Manager → NDK (Side by side)）。
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.zerok.lighthub"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "0.3.0"
        buildConfigField("String", "AMAP_KEY", "\"$amapKey\"")
        buildConfigField("String", "WATCH_FINGERPRINT", "\"$watchFingerprint\"")
        // 高德 key 的正式位置是 manifest meta-data，包名 + 签名 SHA1 需要在控制台登记。
        manifestPlaceholders["AMAP_KEY"] = amapKey
    }

    // 高德地图 so 只提供 arm64-v8a / armeabi-v7a（x86 目录只有 androidx 的 so，模拟器跑不了高德）。
    // 拆包后每个 ABI APK 只带一份地图 so；universal 保留给不分发的场景，debug 包也从 ~80MB 降下来。
    // 注：splits 对 debug/release 都生效，:app:assembleDebug 会产出多个 APK，见 README。
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            // 高德 SDK 有大量 assets/反射资源，先只开代码压缩；资源裁剪留到单独一轮验证。
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro", "proguard-uniffi.pro")
            // 本地真机验证用 debug keystore 手动 apksigner 签名，构建脚本里不写死任何签名材料。
            // 正式发布前必须换成 release signingConfig（高德 key 也要按正式签名 SHA1 重新登记）。
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// ---- Rust 协议核心（../../protocol/ffi，UniFFI） ----
// 每次构建：cargo-ndk 编出各 ABI 的 .so → jniLibs；宿主机编一份动态库 → 生成 Kotlin 绑定，并供 JVM 单测加载。
// cargo 本身是增量的，Rust 源码没变时这几步都是秒级。
val protocolDir: File = rootProject.file("../protocol")
// 高德地图 so 只有这两个 ABI，App 本就跑不了 x86，多编没有意义。
val rustAbis = listOf("arm64-v8a", "armeabi-v7a")
// Android Studio 启动的 Gradle 守护进程通常没有 ~/.cargo/bin 在 PATH 里。
val cargo: String = System.getenv("CARGO")
    ?: File(System.getProperty("user.home"), ".cargo/bin/cargo").takeIf { it.exists() }?.path
    ?: "cargo"
val rustSources = fileTree(protocolDir) {
    include("**/*.rs", "**/Cargo.toml", "Cargo.lock", "ffi/uniffi.toml")
    exclude("target/**")
}
val hostLibrary: File = protocolDir.resolve("target/release/" + System.mapLibraryName("lighthub_protocol_ffi"))

/** Runs cargo with its output in [outDir], so AGP can take the directory as generated sources. */
abstract class CargoTask : DefaultTask() {
    @get:Inject abstract val exec: ExecOperations
    @get:Internal abstract val workDir: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:Input abstract val args: ListProperty<String>
    @get:Input @get:Optional abstract val ndkHome: Property<String>
    @get:OutputDirectory abstract val outDir: DirectoryProperty

    @TaskAction
    fun run() {
        // Read the task's properties first: inside exec {} `args` would mean ExecSpec.args.
        val out = outDir.get().asFile
        val command = args.get().map { it.replace("{out}", out.path) }
        val dir = workDir.get().asFile
        val ndk = ndkHome.orNull
        exec.exec {
            workingDir(dir)
            commandLine(command)
            ndk?.let { environment("ANDROID_NDK_HOME", it) }
        }
    }
}

val cargoBuildHost = tasks.register<Exec>("cargoBuildHost") {
    description = "Builds the Rust protocol library for this machine (bindgen input and JVM unit tests)."
    workingDir(protocolDir)
    commandLine(cargo, "build", "--release", "-p", "lighthub-protocol-ffi")
    inputs.files(rustSources)
    outputs.file(hostLibrary)
}

val cargoBuildAndroid = tasks.register<CargoTask>("cargoBuildAndroid") {
    description = "Cross-compiles the Rust protocol library for the APK's ABIs with cargo-ndk."
    workDir.set(protocolDir)
    sources.from(rustSources)
    ndkHome.set(androidComponents.sdkComponents.ndkDirectory.map { it.asFile.path })
    args.set(
        listOf(cargo, "ndk") + rustAbis.flatMap { listOf("-t", it) } +
            listOf("-P", "26", "-o", "{out}", "build", "--release", "-p", "lighthub-protocol-ffi"),
    )
    outDir.set(layout.buildDirectory.dir("rust/jniLibs"))
}

val uniffiBindings = tasks.register<CargoTask>("uniffiBindings") {
    description = "Generates the Kotlin bindings of the Rust protocol library."
    dependsOn(cargoBuildHost)
    workDir.set(protocolDir)
    sources.from(rustSources)
    args.set(
        listOf(
            cargo, "run", "-q", "--release", "-p", "lighthub-protocol-ffi", "--bin", "uniffi-bindgen", "--",
            "generate", "--library", hostLibrary.path, "--language", "kotlin", "--out-dir", "{out}", "--no-format",
        ),
    )
    outDir.set(layout.buildDirectory.dir("generated/uniffi/kotlin"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(cargoBuildAndroid, CargoTask::outDir)
        variant.sources.kotlin?.addGeneratedSourceDirectory(uniffiBindings, CargoTask::outDir)
    }
}

// JVM 单测里协议帧也走 Rust：从宿主机动态库加载。
tasks.withType<Test>().configureEach {
    dependsOn(cargoBuildHost)
    systemProperty("jna.library.path", hostLibrary.parentFile.path)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.icons.lucide)
    // Liquid Glass backdrop (Kyant0/AndroidLiquidGlass, Apache-2.0); 1.0.1 is the last release on Compose 1.9.
    implementation(libs.backdrop)
    implementation(libs.kotlinx.coroutines.android)
    implementation("no.nordicsemi.android:mesh:3.3.7")
    implementation("com.huawei.hms:wearengine:5.0.3.305")
    // 高德官方合包共享底层类，分别加入地图和搜索 SDK 会产生重复定义。
    implementation("com.amap.api:3dmap-location-search:10.1.200_loc6.4.9_sea9.7.4")
    // UniFFI 生成的 Kotlin 绑定通过 JNA 调 Rust；aar 带各 ABI 的 libjnidispatch.so，单测用 jar 版的宿主机实现。
    implementation("net.java.dev.jna:jna:5.19.1@aar")
    testImplementation("net.java.dev.jna:jna:5.19.1")
    testImplementation(libs.junit)
    // 本地单测里 android.jar 的 org.json 是空壳，换成真实现才能测 JSON 往返。
    testImplementation("org.json:json:20240303")
}
