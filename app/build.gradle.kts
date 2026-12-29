plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.nimit.delivery"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
        targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt().let { "1." + (it / 10) + "." + (it % 10) }   // เลขบิลด์ 261 -> 1.26.1 (ตรงกับหน้าดาวน์โหลดบนเว็บ)
        setProperty("archivesBaseName", "NimitDelivery")
    }
    flavorDimensions += "app"
    productFlavors {
        create("customer") { dimension = "app"; applicationId = "com.nimit.delivery" }
        create("admin") { dimension = "app"; applicationId = "com.nimit.delivery.admin" }
        // Play Store บังคับ target API 36 สำหรับแอปใหม่ (ตั้งเฉพาะแอปร้าน แอปอื่นยังใช้ 34 จนกว่าจะจัดการขอบจอเสร็จ)
        create("shop") { dimension = "app"; applicationId = "com.nimit.delivery.shop"; targetSdk = 36 }
        create("rider") { dimension = "app"; applicationId = "com.nimit.delivery.rider" }
        create("dev") { dimension = "app"; applicationId = "com.nimit.delivery.dev" }
    }
    signingConfigs {
        create("nimit") {
            storeFile = file("nimit.keystore")
            storePassword = "nimit1234"
            keyAlias = "nimit"
            keyPassword = "nimit1234"
        }
    }
    // คีย์อัปโหลดสำหรับ Play Store (เก็บเป็น secret ใน GitHub ไม่อยู่ในรีโป) ใช้เฉพาะตอนสร้าง AAB ที่ตั้งตัวแปร UPLOAD_KEYSTORE_PATH
    signingConfigs {
        create("upload") {
            val p: String? = System.getenv("UPLOAD_KEYSTORE_PATH")
            if (p != null) {
                storeFile = file(p)
                storePassword = System.getenv("UPLOAD_STORE_PASSWORD")
                keyAlias = System.getenv("UPLOAD_KEY_ALIAS")
                keyPassword = System.getenv("UPLOAD_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("nimit") }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (System.getenv("UPLOAD_KEYSTORE_PATH") != null) signingConfigs.getByName("upload") else signingConfigs.getByName("nimit")
        }
    }
    // หน้าร้านค้าใช้ร่วมกัน: แอปร้านค้า + แอปแอดมิน (แอดมินเข้าร้านได้ในแอปโดยไม่ต้องล็อกอิน)
    sourceSets {
        getByName("shop") { java.srcDir("src/shopcore/java"); res.srcDir("src/shopcore/res") }
        getByName("admin") { java.srcDir("src/shopcore/java"); res.srcDir("src/shopcore/res"); java.srcDir("src/ridercore/java") }
        getByName("rider") { java.srcDir("src/ridercore/java") }
    }
    lint { checkReleaseBuilds = false }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.navigation:navigation-compose:2.8.2")
    implementation(platform("com.google.firebase:firebase-bom:33.4.0"))
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-auth")
    "customerImplementation"("com.google.firebase:firebase-messaging")
    "shopImplementation"("com.google.firebase:firebase-messaging")
    "adminImplementation"("com.google.firebase:firebase-messaging")
    "riderImplementation"("com.google.firebase:firebase-messaging")
    implementation("org.osmdroid:osmdroid-android:6.1.18")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
}
