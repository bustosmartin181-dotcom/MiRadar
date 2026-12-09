import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// La firma fija va en firma/miradar.keystore.b64 (texto), así cada APK nuevo
// se instala encima del anterior sin desinstalar.
val firmaB64 = rootProject.file("firma/miradar.keystore.b64")
val firmaJks = layout.buildDirectory.file("firma/miradar.jks").get().asFile
if (firmaB64.exists() && !firmaJks.exists()) {
    firmaJks.parentFile.mkdirs()
    firmaJks.writeBytes(Base64.getMimeDecoder().decode(firmaB64.readText().trim()))
}

android {
    namespace = "com.miradar.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.miradar.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 15
        versionName = "2.2"
        // Cuenta OpenSky de Martín: llega desde los Secrets de GitHub al compilar (nunca está en el código)
        buildConfigField("String", "OPENSKY_ID", "\"" + (System.getenv("OPENSKY_ID") ?: "") + "\"")
        buildConfigField("String", "OPENSKY_SECRETO", "\"" + (System.getenv("OPENSKY_SECRETO") ?: "") + "\"")
        buildConfigField("String", "OPENAIP_KEY", "\"" + (System.getenv("OPENAIP_KEY") ?: "") + "\"")
        buildConfigField("String", "AERODATABOX_KEY", "\"" + (System.getenv("AERODATABOX_KEY") ?: "") + "\"")
    }

    signingConfigs {
        create("fija") {
            storeFile = firmaJks
            storePassword = "miradar2026"
            keyAlias = "miradar"
            keyPassword = "miradar2026"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fija")
        }
        debug {
            signingConfig = signingConfigs.getByName("fija")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.04.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("androidx.webkit:webkit:1.12.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
