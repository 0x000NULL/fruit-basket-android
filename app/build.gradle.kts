import java.util.zip.ZipInputStream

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
        versionCode = 11
        versionName = "0.8.2"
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

// The Licences screen's notices (assets/licenses/notices.json) are written by
// scripts/gen-licences.py (shared with fruit-basket-ios) from `cargo metadata`, licences/*.json
// and this task's list of the Maven modules in the release APK: each with the licence its POM (or
// a parent POM) declares, the LICENSE and NOTICE files inside its AAR/JAR, and its POM's
// developers. notices.json is committed, so a build never resolves POMs; CI's checkLicences
// fails when it no longer matches.
val mavenLicences = tasks.register("mavenLicences") {
    val out = layout.buildDirectory.file("licences/maven.json")
    outputs.file(out)
    outputs.upToDateWhen { false }
    notCompatibleWithConfigurationCache("resolves POMs through project.dependencies")
    doLast {
        // A module's POM, through a detached configuration (non-transitive, POM only).
        fun pom(coords: String): org.w3c.dom.Element = javax.xml.parsers.DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(
                configurations.detachedConfiguration(project.dependencies.create("$coords@pom"))
                    .apply { isTransitive = false }.singleFile,
            ).documentElement
        fun children(e: org.w3c.dom.Element, name: String) =
            (0 until e.childNodes.length).map { e.childNodes.item(it) }
                .filterIsInstance<org.w3c.dom.Element>().filter { it.tagName == name }
        fun text(e: org.w3c.dom.Element, name: String) = children(e, name).firstOrNull()?.textContent?.trim().orEmpty()
        // The SPDX id of a POM <license>; any other licence stops the build until it is added here.
        fun spdx(name: String, url: String) = when {
            name in setOf("Apache-2.0", "The Apache Software License, Version 2.0", "The Apache License, Version 2.0",
                "Apache License, Version 2.0") || url.contains("apache.org/licenses/LICENSE-2.0") -> "Apache-2.0"
            name == "MIT" || name == "The MIT License" -> "MIT"
            else -> error("mavenLicences: no SPDX id for the POM licence '$name' ($url)")
        }
        // A POM's licences, or its nearest parent's.
        fun licences(doc: org.w3c.dom.Element, depth: Int = 0): List<String> {
            val own = children(doc, "licenses").flatMap { children(it, "license") }.map { spdx(text(it, "name"), text(it, "url")) }
            if (own.isNotEmpty() || depth > 5) return own.distinct()
            val parent = children(doc, "parent").firstOrNull() ?: return own
            return licences(pom("${text(parent, "groupId")}:${text(parent, "artifactId")}:${text(parent, "version")}"), depth + 1)
        }
        // LICENSE and NOTICE files inside an archive (and inside an AAR's classes.jar).
        fun scan(zip: ZipInputStream, licenceFiles: MutableList<String>, noticeFiles: MutableList<String>) {
            while (true) {
                val e = zip.nextEntry ?: break
                val base = e.name.substringAfterLast('/')
                when {
                    e.isDirectory -> {}
                    base.startsWith("NOTICE", ignoreCase = true) -> noticeFiles += zip.readBytes().toString(Charsets.UTF_8)
                    base.startsWith("LICENSE", ignoreCase = true) -> licenceFiles += zip.readBytes().toString(Charsets.UTF_8)
                    e.name.endsWith(".jar") -> scan(ZipInputStream(zip.readBytes().inputStream()), licenceFiles, noticeFiles)
                }
            }
        }
        // The modules' AARs and JARs (resolving them downloads any that are not cached yet).
        val files = configurations.getByName("releaseRuntimeClasspath").incoming.artifacts.artifacts
            .groupBy({ it.id.componentIdentifier }, { it.file })
        fun archives(id: ModuleComponentIdentifier) = files[id].orEmpty()
        val ids = configurations.getByName("releaseRuntimeClasspath").incoming.resolutionResult.allComponents
            .mapNotNull { it.id as? ModuleComponentIdentifier }
            .sortedBy { "${it.group}:${it.module}" }
        fun j(v: Any?) = groovy.json.JsonOutput.toJson(v)
        val entries = ids.map { id ->
            val doc = pom("${id.group}:${id.module}:${id.version}")
            val ls = licences(doc)
            if (ls.isEmpty()) error("mavenLicences: ${id.displayName} declares no licence")
            val licenceFiles = mutableListOf<String>()
            val noticeFiles = mutableListOf<String>()
            for (f in archives(id)) ZipInputStream(f.inputStream()).use { scan(it, licenceFiles, noticeFiles) }
            // Without a licence file inside, the canonical text (only Apache-2.0 so far).
            val texts = licenceFiles.distinct().map { mapOf("text" to it) }.ifEmpty {
                ls.map { mapOf("file" to "../../../licences/spdx/$it.txt") }
            }
            val developers = children(doc, "developers").flatMap { children(it, "developer") }
                .map { text(it, "name").ifEmpty { text(it, "organization") } }.filter { it.isNotEmpty() }.distinct()
            mapOf<String, Any>(
                "name" to "${id.group}:${id.module}",
                "versions" to listOf(id.version),
                "licence" to ls.joinToString(" OR "),
                "chosen" to ls.first(),
                "copyright" to (if (developers.isEmpty()) emptyList() else listOf("Authors: " + developers.joinToString(", "))),
                "texts" to texts,
                "notices" to noticeFiles.distinct().map { mapOf("text" to it) },
                "kind" to "maven",
            )
        }
        out.get().asFile.apply { parentFile.mkdirs() }
            .writeText(groovy.json.JsonOutput.prettyPrint(j(mapOf("entries" to entries))) + "\n")
    }
}

fun licencesTask(name: String, vararg args: String) = tasks.register<Exec>(name) {
    dependsOn(mavenLicences)
    workingDir(rootProject.layout.projectDirectory)
    environment("CARGO_NET_GIT_FETCH_WITH_CLI", "true")
    val python = if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
    commandLine(
        python, "scripts/gen-licences.py",
        "--root", "fbandroid", "--target", "aarch64-linux-android", "--target", "x86_64-linux-android",
        "--extra", "licences/std.json", "--extra", "licences/fonts.json", "--extra", "app/build/licences/maven.json",
        "--out", "app/src/main/assets/licenses/notices.json", *args,
    )
}
// Rewrites assets/licenses/notices.json after a dependency, a core pin or licences/ changes.
licencesTask("generateLicences")
// CI: fails when notices.json is not what generateLicences would write.
licencesTask("checkLicences", "--check")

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
