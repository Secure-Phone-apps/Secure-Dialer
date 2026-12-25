plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
}

val robolectricDepsDir = layout.buildDirectory.dir("robolectric-deps")
val isTestBuild = gradle.startParameter.taskNames.any { it.contains("test", ignoreCase = true) }

val robolectricSdkConfigs = if (isTestBuild) {
  listOf(
    libs.robolectric.sdk28,
    libs.robolectric.sdk33,
    libs.robolectric.sdk34,
    libs.robolectric.sdk35,
    libs.robolectric.sdk36
  ).mapIndexed { idx, sdkDep ->
    configurations.create("robolectricSdk$idx") {
      isCanBeConsumed = false
      isCanBeResolved = true
      isTransitive = false
    }.also { cfg ->
      dependencies.add(cfg.name, sdkDep)
    }
  }
} else {
  emptyList()
}

val prepareRobolectricSdks = tasks.register<Sync>("prepareRobolectricSdks") {
  if (isTestBuild) {
    robolectricSdkConfigs.forEach { from(it) }
  }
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
  namespace = "io.github.securephoneapps.securedialer"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "io.github.securephoneapps.securedialer"
    minSdk = 28
    targetSdk = 36
    versionCode = 19
    versionName = "2.0.1"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  val isDebugBuild = gradle.startParameter.taskNames.any {
    it.contains("Debug", ignoreCase = true) || it.contains("test", ignoreCase = true)
  }
  val isBundleBuild = gradle.startParameter.taskNames.any {
    it.contains("bundle", ignoreCase = true)
  }

  splits {
    abi {
      isEnable = !isDebugBuild && !isBundleBuild
      reset()
      include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
      isUniversalApk = true
    }
  }

  val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
  val keystoreFile = file(keystorePath)
  val pass = System.getenv("KEYSTORE_PASSWORD")
  val alias = System.getenv("KEY_ALIAS")
  val keyPass = System.getenv("KEY_PASSWORD")
  val hasReleaseSigning =
    keystoreFile.exists() && !pass.isNullOrEmpty() && !alias.isNullOrEmpty() && !keyPass.isNullOrEmpty()
  val requireReleaseSigning =
    providers.gradleProperty("requireReleaseSigning").orNull?.toBoolean() == true
  val isReleaseTask = gradle.startParameter.taskNames.any { taskName ->
    taskName.contains("Release", ignoreCase = true) ||
      taskName.equals("build", ignoreCase = true) ||
      taskName.endsWith(":build", ignoreCase = true) ||
      taskName.equals("assemble", ignoreCase = true) ||
      taskName.endsWith(":assemble", ignoreCase = true) ||
      taskName.equals("bundle", ignoreCase = true) ||
      taskName.endsWith(":bundle", ignoreCase = true)
  }

  if (!hasReleaseSigning) {
    if (requireReleaseSigning) {
      throw org.gradle.api.GradleException(
        "Release signing credentials missing: provide KEYSTORE_PATH (or my-upload-key.jks), KEYSTORE_PASSWORD, KEY_ALIAS, and KEY_PASSWORD."
      )
    } else if (isReleaseTask) {
      logger.warn(
        "Release signing credentials missing; configuring unsigned release build. Pass -PrequireReleaseSigning=true to require signing."
      )
    }
  }

  signingConfigs {
    if (hasReleaseSigning) {
      create("release") {
        storeFile = keystoreFile
        storePassword = pass
        keyAlias = alias
        keyPassword = keyPass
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
      vcsInfo {
        include = false
      }
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = if (hasReleaseSigning) signingConfigs.getByName("release") else null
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
        it.testLogging {
          exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
          showCauses = true
          showStackTraces = true
        }
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = false
  }
  bundle {
    language {
      enableSplit = false
    }
  }
  packaging {
    jniLibs {
      useLegacyPackaging = false
    }
    resources {
      excludes += setOf(
        "/META-INF/{AL2.0,LGPL2.1}",
        "META-INF/versions/*/previous-compilation-data.bin"
      )
    }
  }
}

val isRunningInCi = providers.environmentVariable("CI").map {
  it.equals("true", ignoreCase = true) || it == "1"
}.orElse(false).get()

val copyDebugApkToBuildOutputs = tasks.register<Copy>("copyDebugApkToBuildOutputs") {
  from(layout.buildDirectory.file("outputs/apk/debug/app-debug.apk"))
  into(rootProject.layout.projectDirectory.dir(".build-outputs"))
  mustRunAfter("packageDebug")
}

if (!isRunningInCi) {
  tasks.matching { it.name == "assembleDebug" }.configureEach {
    finalizedBy(copyDebugApkToBuildOutputs)
  }
}

ksp {
  arg("room.schemaLocation", layout.projectDirectory.dir("schemas").asFile.absolutePath)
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

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.core.splashscreen)
  implementation(libs.androidx.profileinstaller)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.paging.runtime)
  implementation(libs.androidx.paging.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.paging)
  implementation(libs.sqlcipher)
  implementation(libs.coil.compose)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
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
}
