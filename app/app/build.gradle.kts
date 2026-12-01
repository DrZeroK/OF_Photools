import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 地图 key 只在本地 local.properties 里填，仓库里永远只保留空值。
// 没填时 App 仍能编译运行，地点页自动走「无地图」降级模式。
val amapKey: String = run {
    val local = rootProject.file("local.properties")
    val fromFile = if (local.exists()) {
        Properties().apply { local.inputStream().use { load(it) } }.getProperty("AMAP_KEY")
    } else {
        null
    }
    (fromFile ?: System.getenv("AMAP_KEY") ?: "").trim()
}

android {
    namespace = "com.zerok.lighthub"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.zerok.lighthub"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
        buildConfigField("String", "AMAP_KEY", "\"$amapKey\"")
        // 高德 key 的正式位置是 manifest meta-data，包名 + 签名 SHA1 需要在控制台登记。
        manifestPlaceholders["AMAP_KEY"] = amapKey
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    implementation(libs.kotlinx.coroutines.android)
    implementation("no.nordicsemi.android:mesh:3.3.7")
    // 高德官方合包共享底层类，分别加入地图和搜索 SDK 会产生重复定义。
    implementation("com.amap.api:3dmap-location-search:10.1.200_loc6.4.9_sea9.7.4")
    testImplementation(libs.junit)
    // 本地单测里 android.jar 的 org.json 是空壳，换成真实现才能测 JSON 往返。
    testImplementation("org.json:json:20240303")
}
