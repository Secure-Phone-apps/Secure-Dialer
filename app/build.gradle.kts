plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
}

val robolectricDepsDir = layout.buildDirectory.dir("robolectric-deps")
val robolectricSdkConfigs = listOf(
  libs.robolectric.sdk28,
  libs.robolectric.sdk33,
  libs.robolectric.sdk34
).mapIndexed { idx, sdkDep ->
  configurations.create("robolectricSdk$idx") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
  }.also { cfg ->
    dependencies.add(cfg.name, sdkDep)
  }
}

val prepareRobolectricSdks = tasks.register<Sync>("prepareRobolectricSdks") {
  robolectricSdkConfigs.forEach { from(it) }
  into(robolectricDepsDir)
}

class RobolectricOfflineArgsProvider(
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  val sdkFiles: ConfigurableFileCollection,
  @get:Internal
  val sdkDir: DirectoryProperty
) : CommandLineArgumentProvider {
  override fun asArguments(): Iterable<String> = listOf(
    "-Drobolectric.offline=true",
    "-Drobolectric.dependency.dir=${sdkDir.get().asFile.absolutePath}"
  )
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "io.github.securephoneapps.securedialer"
    minSdk = 28
    targetSdk = 36
    versionCode = 18
    versionName = "2.0.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  val isDebugBuild = gradle.startParameter.taskNames.any {
    it.contains("Debug", ignoreCase = true) || it.contains("test", ignoreCase = true)
  }

  splits {
    abi {
      isEnable = !isDebugBuild
      reset()
      include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
      isUniversalApk = true
    }
  }

  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      val keystoreFile = file(keystorePath)
      val pass = System.getenv("KEYSTORE_PASSWORD")
      val alias = System.getenv("KEY_ALIAS")
      val keyPass = System.getenv("KEY_PASSWORD")

      if (keystoreFile.exists() && !pass.isNullOrEmpty() && !alias.isNullOrEmpty() && !keyPass.isNullOrEmpty()) {
        storeFile = keystoreFile
        storePassword = pass
        keyAlias = alias
        keyPassword = keyPass
      } else {
        storeFile = file("${rootDir}/debug.keystore")
        storePassword = "android"
        keyAlias = "androiddebugkey"
        keyPassword = "android"
      }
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
      isCrunchPngs = true
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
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
  lint {
    checkReleaseBuilds = true
    abortOnError = true
    checkDependencies = true
    htmlReport = true
    xmlReport = true
    disable += "ExtraTranslation"
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        it.maxHeapSize = "768m"
        it.forkEvery = 1
        it.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 2)
        it.jvmArgumentProviders.add(
          RobolectricOfflineArgsProvider(
            sdkFiles = objects.fileCollection().from(prepareRobolectricSdks),
            sdkDir = objects.directoryProperty().convention(robolectricDepsDir)
          )
        )
      }
    }
  }
}

configurations.all {
  resolutionStrategy {
    force("org.bouncycastle:bcprov-jdk18on:1.84")
    force("io.netty:netty-codec-http2:4.1.118.Final")
    force("io.netty:netty-codec-http:4.1.118.Final")
    force("io.netty:netty-handler:4.1.118.Final")
    force("io.netty:netty-codec:4.1.118.Final")
    force("io.netty:netty-common:4.1.118.Final")
    force("io.netty:netty-buffer:4.1.118.Final")
    force("io.netty:netty-transport:4.1.118.Final")
    force("org.apache.httpcomponents:httpclient:4.5.14")
    force("org.apache.commons:commons-lang3:3.14.0")
    force("org.jdom:jdom2:2.0.6.1")
    force("org.bitbucket.b_c:jose4j:0.9.6")
  }
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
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
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose) // Unused: App uses zero-overhead custom state navigation
  implementation(libs.androidx.paging.runtime)
  implementation(libs.androidx.paging.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.paging)
  implementation(libs.sqlcipher)
  implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  ksp(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}
