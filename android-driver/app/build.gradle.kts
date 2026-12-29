plugins {
    id("com.android.application") version "8.10.1"
    kotlin("android") version "2.1.20"
    kotlin("plugin.compose") version "2.1.20"
    kotlin("plugin.serialization") version "2.1.20"
}
android {
    namespace = "com.movitour.driver"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.movitour.driver"
        minSdk = 26
        testInstrumentationRunner = "com.movitour.driver.MapProbe"
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 244) + 100
        versionName = "0.3.129-piloto"
        val ownerRouter = System.getenv("VIPER_ANDROID_ROUTE_ENDPOINT").orEmpty().trimEnd('/')
        require(ownerRouter.isBlank() || ownerRouter.matches(Regex("https://viper\\.moviturs\\.com/[A-Za-z0-9/_-]+")))
        buildConfigField("String", "VIPER_ROUTE_ENDPOINT", "\"$ownerRouter\"")
        manifestPlaceholders["mapsAndroidKey"] = System.getenv("GOOGLE_MAPS_ANDROID_KEY").orEmpty().ifBlank { "unconfigured" }
        val key = providers.gradleProperty("movitourPublishableKey").orElse("").get()
        require(key.isEmpty() || key.matches(Regex("sb_publishable_[A-Za-z0-9_-]+"))) {
            "Configura únicamente una clave publicable de Supabase."
        }
        buildConfigField("String", "MOVITOUR_KEY", "\"$key\"")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }

dependencies {
    implementation("androidx.biometric:biometric:1.1.0")
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.compose.material3:material3")
    implementation("com.google.android.gms:play-services-maps:19.2.0")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation(platform("io.github.jan-tennert.supabase:bom:3.1.4"))
    implementation("io.github.jan-tennert.supabase:auth-kt")
    implementation("io.github.jan-tennert.supabase:storage-kt")
    implementation("io.github.jan-tennert.supabase:postgrest-kt")
    implementation("io.ktor:ktor-client-okhttp:3.1.2")
}