import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("omalauncher.shared-app")
}

android {
    defaultConfig {
        applicationId = "dev.omalauncher"
        versionCode = 61
        versionName = "2.2.0"
    }

    sourceSets.getByName("main") { res.directories.add("${rootProject.file("core/src/main/res")}") }

    // Play's in-app updates library is closed source; F-Droid builds the foss flavor, without it.
    flavorDimensions += "store"
    productFlavors {
        create("foss") {
            dimension = "store"
            isDefault = true
        }
        create("play") { dimension = "store" }
    }
    sourceSets.getByName("foss") { res.directories.add("${rootProject.file("core/src/screen/res")}") }

    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }

    buildTypes {
        // en-XA and ar-XB: text that stays plain English or left-to-right there isn't in res/ yet.
        debug { isPseudoLocalesEnabled = true }
    }
}

tasks.withType<Test>().configureEach {
    inputs.dir("src/main/assets/widgets")
    inputs.dir("src/main/cpp")
    inputs.dir(rootProject.file("core/src"))
    inputs.dir("src/main/assets")
    inputs.dir(rootProject.file("owl/src"))
    inputs.dir(rootProject.file("scripts"))
    inputs.dir(rootProject.file("patches"))
    inputs.files(rootProject.file("build.gradle.kts"), rootProject.file("settings.gradle.kts"), rootProject.file("owl/build.gradle.kts"))
    inputs.dir(rootProject.file("build-logic/src"))
    inputs.files(rootProject.fileTree("store") { include("**/*.py") })
}

abstract class CheckPlayPermissions : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val allowed: RegularFileProperty

    @get:OutputFile
    abstract val checked: RegularFileProperty

    @TaskAction
    fun check() {
        val declared =
            Regex("""<uses-permission(?:-sdk-23)?\s[^>]*?android:name="([^"]+)"""")
                .findAll(manifest.get().asFile.readText()).map { it.groupValues[1] }.toSortedSet()
        val listed = allowed.get().asFile.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSortedSet()
        val added = declared - listed
        val gone = listed - declared
        check(added.isEmpty()) {
            "The play build asks for ${added.joinToString()}, which app/play-permissions.txt doesn't list. A permission Play " +
                "restricts goes in app/src/foss/AndroidManifest.xml, and the code checks context.declares(...) before using it. " +
                "Add it to play-permissions.txt only when Play allows it for this app."
        }
        check(gone.isEmpty()) { "The play build no longer asks for ${gone.joinToString()}: remove it from app/play-permissions.txt" }
        checked.get().asFile.writeText(declared.joinToString("\n", postfix = "\n"))
    }
}

androidComponents {
    onVariants(selector().withFlavor("store" to "play")) { variant ->
        val name = variant.name.replaceFirstChar(Char::uppercase)
        val checkPermissions =
            tasks.register<CheckPlayPermissions>("check${name}Permissions") {
                manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                allowed.set(layout.projectDirectory.file("play-permissions.txt"))
                checked.set(layout.buildDirectory.file("intermediates/play-permissions/${variant.name}.txt"))
            }
        tasks.matching { it.name in setOf("assemble$name", "bundle$name", "lint$name") }.configureEach { dependsOn(checkPermissions) }
    }
}

dependencies {
    implementation(libs.zxing.core)
    "playImplementation"(libs.play.app.update)
    // Play's library brings fragment 1.0.0, too old for registerForActivityResult.
    "playImplementation"(libs.androidx.fragment)
}

// ---- Shorux fork (FORK.md): its own app beside the official one, so installing it never touches the official
// launcher or its Linux. Kept at the end of the file so merges from upstream stay clean. CI passes -PforkBuild=N:
// version 1.14.0.N, after every 1.14.0 build of ours and before upstream's 1.14.1.
android {
    defaultConfig {
        applicationId = "dev.omalauncher.my"
        val forkBuild = (project.findProperty("forkBuild") as String?)?.toIntOrNull()
        if (forkBuild != null) {
            versionCode = versionCode!! * 1000 + forkBuild
            versionName = "$versionName.$forkBuild"
        }
    }
}

// The app the chats' notifications are from, in this one's APK (chat/ChatName.kt): CI builds it first.
android {
    defaultConfig {
        val claude = rootProject.file("claude/build.gradle.kts").readLines().first { "versionCode = " in it }.substringAfter("= ").trim()
        buildConfigField("int", "CLAUDE_APP", claude)
    }
}

// Fork: its look, put in place by the first screens (ui/setup/Look.kt): files/ and files.txt.
android.sourceSets.getByName("main").assets.directories.add("../look")

// Pictures of the chat's screens, to look at before a build: -Pshots, .github/workflows/shots.yml.
if (project.hasProperty("shots")) {
    android {
        testOptions { unitTests.isIncludeAndroidResources = true }
        sourceSets.getByName("test").kotlin.directories.add("src/shots/kotlin")
        sourceSets.getByName("test").kotlin.directories.add("../claude/src/main/kotlin")
    }
    dependencies {
        "testImplementation"("org.robolectric:robolectric:4.18.1")
        "testImplementation"("androidx.test:core:1.7.0")
    }
    tasks.withType<Test>().configureEach {
        // ChatShots is in four parts, each in a process of its own.
        maxHeapSize = "2g"
        maxParallelForks = 4
        setForkEvery(1)
        systemProperty("only", findProperty("only") ?: "")
        outputs.upToDateWhen { false }
    }
}
