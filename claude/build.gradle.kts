import java.util.Properties

// Fork: the little app «Чат Claude» chat notifications come from, by its name and icon (app/…/chat/ChatName.kt). Its APK is
// in the launcher's, which installs it; signed with the same key, as it listens to nobody else.
plugins { alias(libs.plugins.android.application) }

val uploadKey = rootProject.file("keystore.properties").takeIf { it.exists() }
    ?.let { f -> Properties().apply { f.inputStream().use(::load) } }

android {
    namespace = "dev.omalauncher.claude"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.omalauncher.my.claude"
        minSdk = 29
        targetSdk = 37
        // One more with each change here: the launcher then puts the new one in place of the old.
        versionCode = 1
        versionName = "1"
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        create("release") {
            uploadKey?.let {
                storeFile = rootProject.file(it.getProperty("storeFile"))
                storePassword = it.getProperty("storePassword")
                keyAlias = it.getProperty("keyAlias")
                keyPassword = it.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName(if (uploadKey != null) "release" else "debug")
        }
    }
}
