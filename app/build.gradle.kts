plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "net.ethanaldrich.fruitbasket"
    // targetSdk stays 35 (the plan); compileSdk 37.2 because current androidx (core-ktx 1.19,
    // activity 1.13) refuse to compile against less. It changes no runtime behaviour.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        applicationId = "net.ethanaldrich.fruitbasket"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The screenshot tour runs on its own (scripts/screenshot-tour.sh), so its files can be
        // pulled before the connected task uninstalls the app.
        testInstrumentationRunnerArguments["notAnnotation"] = "net.ethanaldrich.fruitbasket.tour.Tour"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    signingConfigs {
        // One fixed debug key for every machine (the standard public credentials): debug APKs
        // from CI and from the development PC then install over each other, so sideloads keep their saves.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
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

    lint {
        // targetSdk 35 is the plan's choice (docs/PLAN.md), not an oversight.
        disable += "OldTargetApi"
        // Flags local.properties, which isn't ours: AGP itself rewrites it with an unescaped
        // Windows path during the build. We have no property files that hold paths.
        disable += "PropertyEscape"
        warningsAsErrors = false
    }

    sourceSets["main"].jniLibs.directories.add(layout.buildDirectory.dir("rustJniLibs").get().asFile.path)
}

// libfbandroid.so, built by cargo-ndk for both ABIs. The Rust side is always built --release:
// the cores are far too slow unoptimised, even for a debug APK.
val ndkDir = androidComponents.sdkComponents.ndkDirectory
val cargoNdk = tasks.register<Exec>("cargoNdk") {
    val rustDir = rootProject.layout.projectDirectory.dir("rust")
    val outDir = layout.buildDirectory.dir("rustJniLibs")
    workingDir(rustDir)
    inputs.files(rustDir.file("Cargo.toml"), rustDir.file("Cargo.lock"))
    inputs.dir(rustDir.dir("fbandroid"))
    outputs.dir(outDir)
    doFirst { environment("ANDROID_NDK_HOME", ndkDir.get().asFile.path) }
    // The four core repos are private; fetch them with git and its credential helper.
    environment("CARGO_NET_GIT_FETCH_WITH_CLI", "true")
    commandLine(
        "cargo", "ndk",
        "-t", "arm64-v8a", "-t", "x86_64",
        "-P", "29",
        "-o", outDir.get().asFile.path,
        "build", "--release", "-p", "fbandroid",
    )
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }
    .configureEach { dependsOn(cargoNdk) }

// The golden ROMs for the instrumented tests, as androidTest assets under test-roms/. They come
// from fruit-basket-ios/test-roms (FB_TEST_ROMS overrides) and only ever land in build/: never
// commit ROMs to this repo.
abstract class CopyTestRoms : DefaultTask() {
    @get:InputFiles
    abstract val roms: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val fs: FileSystemOperations

    @TaskAction
    fun copy() {
        fs.sync {
            from(roms.asFileTree.matching {
                include("gba/*.gba", "nes/*.nes", "gb/*.gb", "gb/*.gbc", "snes/*.sfc")
            })
            into(outputDir.dir("test-roms"))
        }
    }
}

val copyTestRoms = tasks.register<CopyTestRoms>("copyTestRoms") {
    roms.from(
        providers.environmentVariable("FB_TEST_ROMS")
            .orElse(rootProject.layout.projectDirectory.dir("../fruit-basket-ios/test-roms").asFile.path),
    )
}

// A generated source: AGP wires the task into every consumer (merge, lint) itself.
androidComponents {
    onVariants { variant ->
        variant.androidTest?.sources?.assets?.addGeneratedSourceDirectory(copyTestRoms, CopyTestRoms::outputDir)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
