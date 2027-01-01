plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose") }
android {
  namespace = "com.clippersendiri.app"; compileSdk = 35
  defaultConfig { applicationId = "com.klipkat.app"; minSdk = 29; targetSdk = 35; versionCode = 25; versionName = "3.4"
    ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") } }
  signingConfigs { getByName("debug") { storeFile = file("debug.p12"); storeType = "pkcs12"; storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android" } }
  buildTypes { getByName("release") { signingConfig = signingConfigs.getByName("debug") } }
  lint { checkReleaseBuilds = false }
  buildFeatures { compose = true }
  packaging { jniLibs { useLegacyPackaging = true } }
  compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
  kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.google.mlkit:face-detection:16.1.7")
  implementation(platform("androidx.compose:compose-bom:2024.12.01"))
  implementation("androidx.compose.material3:material3")
  implementation("androidx.compose.material:material-icons-extended")
  implementation("androidx.activity:activity-compose:1.9.3")
  implementation("androidx.work:work-runtime-ktx:2.10.0")
  implementation("androidx.security:security-crypto:1.0.0")
  implementation("io.coil-kt:coil-compose:2.7.0")
  implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
  implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
}
