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
        // The site's update.json names this versionCode; update it with each release.
        versionCode = 10
        versionName = "0.8.1"
        // scripts/update-survival.sh builds a second APK one versionCode higher to install over
        // the first (-Pfb.versionCodeOffset=1). Never set for a release.
        providers.gradleProperty("fb.versionCodeOffset").orNull?.let { versionCode = versionCode!! + it.toInt() }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The screenshot tour runs on its own (scripts/screenshot-tour.sh), so its files can be
        // pulled before the connected task uninstalls the app.
        testInstrumentationRunnerArguments["notAnnotation"] = "net.ethanaldrich.fruitbasket.tour.Tour"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    // The release key, only in CI: release.yml decodes the ANDROID_KEYSTORE secret into the
    // runner's temp dir (deleted after the job) and passes its path and the secrets as env vars.
    // Nothing here writes them anywhere. Without them a release build is simply unsigned.
    val releaseKeystore = providers.environmentVariable("FB_RELEASE_KEYSTORE").orNull
    val releasePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
    val releaseAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
    val releaseSigning = releaseKeystore != null && releasePassword != null && releaseAlias != null

    signingConfigs {
        if (releaseSigning) {
            create("release") {
                storeFile = file(releaseKeystore!!)
                storePassword = releasePassword
                keyAlias = releaseAlias
                // keytool made the key with the store's password.
                keyPassword = releasePassword
            }
        }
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
            // No R8 for 0.1.0: most of the APK is libfbandroid.so, and nothing yet runs a minified
            // build on a device to prove the JNI natives and Compose survive shrinking.
            isMinifyEnabled = false
            if (releaseSigning) signingConfig = signingConfigs.getByName("release")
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
                // The DS ROM carries its notices (the BlocksDS libraries inside the binary).
                include(
                    "gba/*.gba", "nes/*.nes", "gb/*.gb", "gb/*.gbc", "snes/*.sfc", "nds/*.nds", "nds/NOTICE", "nds/LICENSE-pear",
                    // Fig: the EXE and the test disc's folder, with their notices.
                    "ps1/*.exe", "ps1/fig-test-disc/*", "ps1/NOTICE", "ps1/LICENSE-fig",
                    // Coconut: the 2600 test ROM and its notices.
                    "a26/*.a26", "a26/coconut-hello.NOTICE.txt", "a26/LICENSE-coconut",
                    // Kiwi: the HuCard test ROM and its notices.
                    "pce/*.pce", "pce/kiwi-hello.NOTICE.txt", "pce/LICENSE-kiwi",
                    // Cherry: the Master System test ROM and its notices.
                    "sms/*.sms", "sms/cherry-hello.NOTICE.txt", "sms/LICENSE-cherry",
                    // Durian: the .neo, the set and its clone, and their notices.
                    "neo/*.neo", "neo/*.zip", "neo/durian-hello.NOTICE.txt", "neo/LICENSE-durian",
                    // Plum: the Genesis test ROM and its licence.
                    "md/*.md", "md/LICENSE-plum",
                    // Kumquat: the PSP test program and its notices.
                    "psp/*.pbp", "psp/kumquat-hello.NOTICE.txt", "psp/LICENSE-kumquat",
                    // Starfruit: the N64 test ROM and its licence.
                    "n64/*.z64", "n64/LICENSE-starfruit",
                )
            })
            into(outputDir.dir("test-roms"))
        }
    }
}

val copyTestRoms = tasks.register<CopyTestRoms>("copyTestRoms") {
    roms.from(
        providers.environmentVariable("FB_TEST_ROMS")
            .orElse(rootProject.layout.projectDirectory.dir("../ios/test-roms").asFile.path),
    )
}

// The :installstub APK, as the androidTest asset stub/installstub.apk (InstallerTest).
abstract class CopyInstallStub : DefaultTask() {
    @get:InputFiles
    abstract val apk: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val fs: FileSystemOperations

    @TaskAction
    fun copy() {
        fs.sync {
            from(apk)
            into(outputDir.dir("stub"))
            rename { "installstub.apk" }
        }
    }
}

val copyInstallStub = tasks.register<CopyInstallStub>("copyInstallStub") {
    dependsOn(":installstub:assembleDebug")
    apk.from(rootProject.layout.projectDirectory.file("installstub/build/outputs/apk/debug/installstub-debug.apk"))
}

// Generated sources: AGP wires the tasks into every consumer (merge, lint) itself.
androidComponents {
    onVariants { variant ->
        variant.androidTest?.sources?.assets?.addGeneratedSourceDirectory(copyTestRoms, CopyTestRoms::outputDir)
        variant.androidTest?.sources?.assets?.addGeneratedSourceDirectory(copyInstallStub, CopyInstallStub::outputDir)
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
    androidTestImplementation(libs.bouncycastle)
}
