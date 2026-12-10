plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.mlsurveillance.qwnxkr"
    minSdk = 24
    targetSdk = 36
    versionCode = 16
    versionName = "2.1.4"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    ndk {
      // Keep only ABIs where all 4 native libraries (including libmintlayer_wallet_bindings.so) are present
      abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
    }
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = System.getenv("KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
      enableV1Signing = false
      enableV2Signing = true
      enableV3Signing = true
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  packaging {
    jniLibs {
      // Required for Android 15/16 16 KB page-size compatibility: store .so uncompressed & 16 KB zip-aligned
      useLegacyPackaging = false
    }
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        if (this is org.gradle.api.tasks.testing.Test) {
          maxHeapSize = "4096m"
          maxParallelForks = 1
          forkEvery = 1
          systemProperty("robolectric.trace", "false")
          jvmArgs("-XX:+UseG1GC", "--enable-native-access=ALL-UNNAMED")
        }
      }
    }
  }
  lint {
    checkReleaseBuilds = true
    abortOnError = true
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Export Room schema JSON snapshots for verified non-destructive migration testing
ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

// Enforce 16 KB page-size aligned native library versions across all transitive configurations
configurations.configureEach {
  resolutionStrategy {
    force(
      "net.java.dev.jna:jna:5.19.1",
      "androidx.graphics:graphics-path:1.1.0",
      "fr.acinq.secp256k1:secp256k1-kmp-jni-android:0.24.0"
    )
  }
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.graphics.path)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.coil.svg)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // Phase 2 Non-Custodial Wallet Core: official Mintlayer Rust SDK UniFFI bindings + 16 KB-aligned JNA + BiometricPrompt + QR
  implementation(files("libs/mintlayer-wallet-bindings-0.2.0.aar"))
  implementation("net.java.dev.jna:jna:5.19.1@aar")
  // Native Bitcoin (BTC) Dual-Chain Support (Mojito parity: BIP-84 bc1q SegWit, BIP-49 3... Nested SegWit, P2WSH HTLC)
  implementation(libs.bitcoin.kmp)
  implementation(libs.secp256k1.kmp.android)
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.fragment.ktx)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.zxing.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  testImplementation("net.java.dev.jna:jna:5.19.1")
  testImplementation(libs.secp256k1.kmp.jvm)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "kspDebug"(libs.androidx.room.compiler)
  "kspRelease"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}

// Unit and instrumentation tests define no Room @Database/@Dao/@Entity symbols.
// Skipping empty test KSP tasks avoids KSP2's <1ms StandaloneAnalysisAPISession teardown race on AWT-EventQueue-0.
tasks
  .matching {
    it.name.startsWith("ksp") && (it.name.contains("UnitTest") || it.name.contains("AndroidTest"))
  }
  .configureEach { enabled = false }



