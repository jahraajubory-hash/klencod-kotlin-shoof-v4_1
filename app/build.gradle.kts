plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose") }
android.buildFeatures.compose = true
android {
  namespace = "app.mashhad"; compileSdk = 35
  defaultConfig { applicationId = "app.shoof"; minSdk = 24; targetSdk = 34; versionCode = 6; versionName = "4.1" }
  compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
  kotlinOptions { jvmTarget = "17" }
}
dependencies {
  implementation(platform("androidx.compose:compose-bom:2024.12.01"))
  implementation("androidx.compose.material3:material3")
  implementation("androidx.activity:activity-compose:1.9.3")
  implementation("io.coil-kt:coil-compose:2.7.0")
  implementation("androidx.activity:activity-ktx:1.9.3")
  implementation("androidx.core:core-ktx:1.15.0")
  implementation("org.videolan.android:libvlc-all:3.6.0")
}
