import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/**
 * The build number counts itself: it is the number of commits behind this build. Every
 * commit is a new build number, and any checkout of the same commit gets the same one.
 * Without git (a source drop) it is 1. It is what people see (Device Info, build.sh, the
 * release notes). Android's versionCode is made from it per ABI ([versionCodeFor]), so that
 * the two APKs of one build differ and arm64 is the higher (codepoet, 2026-12-15). The version name is codepoet's to change, by hand, in
 * gradle.properties at the top of the repository, which the keyboard reads too.
 */
val buildNumber: Int = runCatching {
    val git = ProcessBuilder("git", "rev-list", "--count", "HEAD").directory(rootDir).start()
    git.inputStream.bufferedReader().readText().trim().toInt()
}.getOrDefault(1)

/**
 * The build number times ten, plus 1 for arm32 and 2 for arm64 (the keyboard, one APK for
 * every ABI, is + 0). An installer that sees both APKs of a release, F-Droid above all,
 * picks the higher one the device can run, so a 64-bit device gets arm64: with one shared
 * versionCode, F-Droid gave the Surface Duo arm32 (1.3.2). Every code is above every one
 * before this scheme (build 930 and below), so updates go on as before.
 */
fun versionCodeFor(abi: Int) = buildNumber * 10 + abi

android {
    namespace = "org.webosarchive.lunacy"
    compileSdk = 35
    defaultConfig {
        applicationId = "org.webosarchive.lunacy"
        minSdk = 21
        // targetSdk is the flavours' (below), one per ABI.
        // The flavours' versionCode (below); this is the build number, for BuildConfig.
        versionCode = versionCodeFor(0)
        versionName = property("versionName") as String
        buildConfigField("int", "BUILD_NUMBER", buildNumber.toString())
        manifestPlaceholders["appLabel"] = "Lunacy"
        // A build that installs beside the real one, for chrome://inspect on a device whose
        // Lunacy is a release (codepoet, 2026-12-10): ./gradlew assembleArm64Debug -PtestId.
        // Its own package id, data and launcher label; nothing else differs. The novacom
        // relay's socket goes to whichever of the two starts first.
        if (project.hasProperty("testId")) {
            applicationIdSuffix = ".test"
            manifestPlaceholders["appLabel"] = "Lunacy Test"
        }
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // One lint policy for both modules (../lint.xml): NewApi is fatal because minSdk 21 has
    // to hold, and the expired-targetSdk warning is deliberate - Lunacy is sideloaded.
    lint { lintConfig = rootProject.file("lint.xml") }
    // Everything in the APK is deflated except what is read through a file descriptor: the
    // sounds (Sounds.kt's openFd). Storing text and fonts uncompressed, as an earlier build
    // did, cost 21 MB of APK; AssetManager.open inflates a file as it is read, which the app
    // server streams anyway. (aapt leaves jpg, png and the audio formats stored by itself.)
    androidResources { noCompress += listOf("wav", "mp3") }
    buildTypes {
        // The release APK, signed with the webOS Archive key, is the one codepoet hands out.
        // R8 shrinks both: without it the whole Kotlin stdlib ships (2.3 MB of dex for 0.9 MB
        // of Lunacy). Obfuscation is off (proguard-rules.pro) so stack traces stay readable,
        // and chrome://inspect in a debug build.
        debug { isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") }
        release { isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") }
    }
    // Assets that can't be committed (the frameworks, Palm's other apps, the rootfs) are
    // populated by fetch-assets.sh into local-assets/, which is gitignored. The fonts and
    // wallpapers are committed under src/main/assets/luna with their NOTICE.
    sourceSets["main"].assets.srcDirs("src/main/assets", "local-assets")
    // The bundled apps live in ../CoreApps, outside the shell, so they can be compared with
    // and shared with LuneOS (codepoet); bundleCoreApps puts them in the APK at assets/apps/.
    // Test apps users shouldn't get go in only when asked for: ./gradlew assembleDebug
    // -PtestApps. Releases leave them out (codepoet). test-apps/ is Lunacy's own (Notify
    // Test); local-test-apps/ is fetch-assets.sh's (Glimpse, the Enyo samples).
    if (project.hasProperty("testApps")) sourceSets["main"].assets.srcDirs("test-apps", "local-test-apps")
    // Node and busybox for JS services and package scripts (fetch-assets.sh): 32-bit ARM for
    // the Android 5 test devices, 64-bit ARM for the SoCs that can't run 32-bit code.
    sourceSets["main"].jniLibs.srcDirs("local-jni")
    packaging { jniLibs.useLegacyPackaging = true }  // installed as files, so Node can run
    // One APK per ABI, each with its own target (codepoet). arm32 (AndroidLuna-arm32-debug.apk)
    // is for 32-bit devices, which is every Android 5 one, and keeps target 24: the proven
    // configuration. arm64 (AndroidLuna-arm64-debug.apk) is for 64-bit devices, which run
    // Android 8 or later in practice, and targets 28: Android 17 shows "built for an older
    // version of Android" at launch below that, and 28 is the last target with legacy
    // external storage. What 26 to 28 change is in Docs/architecture.md, "Platform target".
    // A single APK with both ABIs would be 60 MB instead of 47. A 64-bit device that can still
    // run 32-bit code takes either; one that can't refuses the 32-bit APK.
    flavorDimensions += "abi"
    productFlavors {
        // 28 for both: Android 14 and later warn at first launch ("built for an older version
        // of Android") below 28, and 29 would forbid running binaries from the app's own files,
        // which the PDK runtime and Node do. What 26 to 28 change only applies on Android 8 and
        // later, so the Android 5 devices run as they did at 24.
        create("arm32") { dimension = "abi"; ndk { abiFilters += "armeabi-v7a" }; targetSdk = 28; versionCode = versionCodeFor(1) }
        create("arm64") { dimension = "abi"; ndk { abiFilters += "arm64-v8a" }; targetSdk = 28; versionCode = versionCodeFor(2) }
    }
}

/** Copies ../CoreApps into a generated asset root as apps/, following its symlinks. */
abstract class BundleCoreApps : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val apps: DirectoryProperty
    @get:OutputDirectory abstract val output: DirectoryProperty
    @get:Inject abstract val fs: FileSystemOperations

    @TaskAction fun run() {
        // The folder's own README is for people, not an app.
        fs.sync { from(apps) { exclude { it.relativePath.segments.size == 1 && it.name == "README.md" } }; into(output.dir("apps")) }
    }
}

val bundleCoreApps = tasks.register<BundleCoreApps>("bundleCoreApps") {
    apps.set(rootProject.layout.projectDirectory.dir("CoreApps"))
}

androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(bundleCoreApps, BundleCoreApps::output)
}

/**
 * OAuth client secrets for mail sign-in (Docs/oauth.md), from oauth.properties at the top of the
 * repo, which is git-ignored and stays on the machines that build: `google.clientSecret=…`. Google
 * gives a desktop client a secret it doesn't treat as one, but it watches public repositories
 * for them and may revoke one found there. Written as assets/oauth/clients.json, which
 * card/OAuth.kt lays over providers.json; without the file the build has none.
 */
abstract class OAuthClients : DefaultTask() {
    @get:Input abstract val values: MapProperty<String, String>
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction fun run() {
        val byProvider = sortedMapOf<String, MutableMap<String, String>>()
        for ((k, v) in values.get()) {
            val provider = k.substringBefore('.', ""); val field = k.substringAfter('.', "")
            if (provider.isNotEmpty() && field.isNotEmpty()) byProvider.getOrPut(provider) { sortedMapOf() }[field] = v
        }
        fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        val json = byProvider.entries.joinToString(",", "{\"providers\":{", "}}") { (p, f) ->
            q(p) + ":" + f.entries.joinToString(",", "{", "}") { (k, v) -> q(k) + ":" + q(v) }
        }
        val file = output.file("oauth/clients.json").get().asFile
        file.parentFile.mkdirs(); file.writeText(json)
    }
}

val oauthValues: Map<String, String> = rootProject.file("oauth.properties").takeIf { it.isFile }?.let { f ->
    val p = Properties().apply { f.inputStream().use { load(it) } }
    p.stringPropertyNames().associateWith { k -> p.getProperty(k).trim() }
} ?: emptyMap()

val oauthClients = tasks.register<OAuthClients>("oauthClients") {
    values.set(oauthValues)
}

androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(oauthClients, OAuthClients::output)
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

// Plain-JVM tests of the pure functions (src/test): ./gradlew :AndroidLuna:testArm32DebugUnitTest.
// android.jar's org.json is a stub off the device, so the tests get the real one.
dependencies {
    // Lunacy's platform-neutral core, shared with Luna DE (Docs/luna-de.md).
    implementation(project(":LunaCore"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
    // Android's own classes off the device, for the tests that need SQLite (Db8Test): test-only,
    // nothing of it ships in the APK.
    testImplementation("org.robolectric:robolectric:4.14.1")
    // Shizuku's API, which Android cards reach Shizuku-Next through (card/ShizukuCards.kt), MIT
    // (NOTICE). Its minSdk is 24; the manifest overrides that, and it is only called on Android
    // 14 and later.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}

// LunaCore's API 21 gate runs with every Android build, not only `gradle check`: a class that
// would crash Android 5 stops the APK (LunaCore/build.gradle.kts).
tasks.named("preBuild") { dependsOn(":LunaCore:animalsnifferMain") }

// The suites LunaCore runs on SQLite over JDBC run here on Android's SQLite too (Db8Test, SqlTest).
android.sourceSets["test"].java.srcDir("../LunaCore/src/sharedTest/kotlin")
