// A tiny, code-free app with its own package, for the app's instrumented InstallerTest: it
// installs this through a real PackageInstaller session (an update of the app under test would
// end the test's own process). Never shipped; the androidTest APK carries it as an asset.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "net.ethanaldrich.fruitbasket.installstub"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "net.ethanaldrich.fruitbasket.installstub"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("app/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug { signingConfig = signingConfigs.getByName("debug") }
    }

    lint {
        disable += "OldTargetApi"
        disable += "PropertyEscape"
        disable += "MissingApplicationIcon"
        // Never backed up or shipped; it lives only for the length of a test.
        disable += "DataExtractionRules"
    }
}
