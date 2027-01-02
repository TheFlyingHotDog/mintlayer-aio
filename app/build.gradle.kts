import java.security.MessageDigest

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
    minSdk = 30
    targetSdk = 36
    versionCode = 47
    versionName = "2.2.13"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  splits {
    abi {
      isEnable = true
      reset()
      include("arm64-v8a", "armeabi-v7a")
      isUniversalApk = false
    }
  }

  signingConfigs {
    create("release") {
      // Read signing credentials from environment variables first, falling back to a local
      // outside-repo ~/.mintlayer-aio/signing.properties file (KEY=VALUE per line, literal values).
      val localSigningProps = mutableMapOf<String, String>()
      val signingPropsFile = File(System.getProperty("user.home"), ".mintlayer-aio/signing.properties")
      if (signingPropsFile.isFile) {
        signingPropsFile.readLines(Charsets.UTF_8).forEach { rawLine ->
          val line = rawLine.removePrefix("\uFEFF").trim()
          if (line.isNotEmpty() && !line.startsWith("#")) {
            val eqIdx = line.indexOf('=')
            if (eqIdx > 0) {
              val key = line.substring(0, eqIdx).trim()
              val value = line.substring(eqIdx + 1).trim()
              if (key.isNotEmpty() && value.isNotEmpty()) {
                localSigningProps[key] = value
              }
            }
          }
        }
      }
      fun resolveSigningProp(name: String): String? =
        System.getenv(name)?.takeIf { it.isNotBlank() } ?: localSigningProps[name]

      val keystorePath = resolveSigningProp("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = resolveSigningProp("STORE_PASSWORD")
      keyAlias = resolveSigningProp("KEY_ALIAS") ?: "upload"
      keyPassword = resolveSigningProp("KEY_PASSWORD")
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
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      val localDebugKeystore = file("${rootDir}/debug.keystore")
      if (localDebugKeystore.isFile) {
        signingConfig = signingConfigs.getByName("debugConfig")
      }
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
      // Exclude 32-bit x86 (not shipped in mintlayer-wallet-bindings-0.2.0.aar) for clean AAB builds
      excludes += listOf("lib/x86/**")
    }
    resources {
      excludes += listOf(
        "DebugProbesKt.bin",
        "META-INF/*.version"
      )
    }
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all { test ->
        test.maxHeapSize = "4096m"
        test.maxParallelForks = 1
        // Isolate each test class in its own worker JVM so Robolectric's multi-SDK
        // native-runtime ZipFileSystem loader (sdk 33/34/36) never collides across suites.
        test.forkEvery = 1
        test.systemProperty("robolectric.trace", "false")
        test.jvmArgs("-XX:+UseG1GC", "--enable-native-access=ALL-UNNAMED")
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

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.graphics.path)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.coil.svg)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // Non-Custodial Wallet Core: official Mintlayer Rust SDK UniFFI bindings + 16 KB-aligned JNA + BiometricPrompt + QR
  implementation(files("libs/mintlayer-wallet-bindings-0.2.0.aar"))
  implementation("net.java.dev.jna:jna:5.19.1@aar")
  // Native Bitcoin (BTC) Dual-Chain Support (Mojito parity: BIP-84 bc1q SegWit, BIP-49 3... Nested SegWit, P2WSH HTLC)
  implementation(libs.bitcoin.kmp)
  implementation(libs.secp256k1.kmp.android)
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.fragment.ktx)
  implementation(libs.androidx.work.runtime.ktx)
  implementation(libs.zxing.core)
  implementation(libs.okhttp)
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
  "kspDebug"(libs.androidx.room.compiler)
  "kspRelease"(libs.androidx.room.compiler)
}

// Build-time SHA-256 verification for vendored native Rust bindings AAR (mintlayer-wallet-bindings-0.2.0.aar)
val verifyWalletBindingsAarSha256 = tasks.register("verifyWalletBindingsAarSha256") {
  group = "verification"
  description = "Verifies SHA-256 checksum of vendored app/libs/mintlayer-wallet-bindings-0.2.0.aar before build."
  val aarFile = layout.projectDirectory.file("libs/mintlayer-wallet-bindings-0.2.0.aar")
  val expectedSha256 = "d577951eb071d179c46a3cbcdace671bec62513a0c9eb4dcd89aaa25dd276ea5"
  inputs.file(aarFile)
  doLast {
    val file = aarFile.asFile
    if (!file.isFile) {
      throw GradleException("Missing required vendored native AAR: ${file.absolutePath}")
    }
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buf = ByteArray(16_384)
      while (true) {
        val read = input.read(buf)
        if (read <= 0) break
        digest.update(buf, 0, read)
      }
    }
    val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
    if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
      throw GradleException(
        "SHA-256 mismatch for ${file.name}!\n  Expected: $expectedSha256\n  Actual:   $actualSha256"
      )
    }
  }
}

tasks.named("preBuild").configure {
  dependsOn(verifyWalletBindingsAarSha256)
}

// Unit and instrumentation tests define no Room @Database/@Dao/@Entity symbols.
// Skipping empty test KSP tasks avoids KSP2's <1ms StandaloneAnalysisAPISession teardown race on AWT-EventQueue-0.
tasks
  .matching {
    it.name.startsWith("ksp") && (it.name.contains("UnitTest") || it.name.contains("AndroidTest"))
  }
  .configureEach { enabled = false }
