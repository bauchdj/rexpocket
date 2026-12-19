import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Every release is signed with one key, so a build made on any computer installs over the last one.
// The key is not in the repository: point these at the keystore (Gradle properties, environment or
// local.properties; a relative path is from the project root).
//   REXPOCKET_KEYSTORE, REXPOCKET_KEYSTORE_PASSWORD, REXPOCKET_KEY_ALIAS, REXPOCKET_KEY_PASSWORD
// A release build stops when the key is not set, instead of falling back to the debug key.
// local.properties is not tracked, so the key's location and passwords can live there on a build machine.
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.reader()?.use { load(it) }
}
fun signingSetting(name: String): String? =
    providers.gradleProperty(name).orNull ?: System.getenv(name) ?: localProperties.getProperty(name)
fun requiredSigningSetting(name: String): String =
    signingSetting(name)?.takeIf { it.isNotBlank() }
        ?: throw GradleException("$name must be set with -Prexpocket.debugKeystore")

// The version of the next finished release. CI builds previews of it (`<base>-preview.<run>`) and,
// for a `v<base>` tag, the release itself; it passes -Prexpocket.versionName and
// -Prexpocket.versionCode. A local build uses the base as it is.
// The versionCode only ever grows: CI uses 1000 + the workflow's run number, above upstream's own
// codes. After tagging a release, raise the base name, or later previews would rank below it.
// See docs/design/signing.md, "How updates flow".
val baseVersionName = "0.1.4"
val baseVersionCode = 28
val releaseVersionName = (findProperty("rexpocket.versionName") as String?) ?: baseVersionName
val releaseVersionCode = (findProperty("rexpocket.versionCode") as String?)?.toInt() ?: baseVersionCode

// Whether this is the build with Netbird embedded, -Prexpocket.netbird=true (see buildTailnet below).
val withNetbird = (findProperty("rexpocket.netbird") as String?).toBoolean()

android {
    namespace = "me.leaver.rexpocket"
    compileSdk = 36
    buildToolsVersion = "36.1.0"

    defaultConfig {
        applicationId = "me.leaver.rexpocket"
        minSdk = 28
        targetSdk = 35
        versionCode = releaseVersionCode
        versionName = releaseVersionName
        buildConfigField("boolean", "SELF_UPDATE", "true")
        // The update installed is rexpocket.apk; the build with Netbird embedded installs
        // rexpocket-netbird.apk instead (ForkRelease.apkName).
        buildConfigField("boolean", "EMBEDDED_NETBIRD", withNetbird.toString())

        // The tailnet and Ghostty libraries are built for arm64 only, so the APK must not claim the other ABIs either.
        // The device tests on an x86_64 emulator build both libraries for x86_64 and pass
        // -Prexpocket.abi=x86_64 (see .github/workflows/device-test.yml); nothing else sets it.
        ndk.abiFilters += (findProperty("rexpocket.abi") as String?) ?: "arm64-v8a"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            signingSetting("REXPOCKET_KEYSTORE")?.let { storeFile = rootProject.file(it) }
            storePassword = signingSetting("REXPOCKET_KEYSTORE_PASSWORD")
            keyAlias = signingSetting("REXPOCKET_KEY_ALIAS")
            keyPassword = signingSetting("REXPOCKET_KEY_PASSWORD")
        }
    }

    // CI's phone builds share the permanent fork key, including debug and optimized APKs.
    // Supplying a key path requires all credentials; it must never fall back to another signer.
    // Ordinary local debug builds without this property still use the machine's debug key.
    val ciDebugKeystore = findProperty("rexpocket.debugKeystore") as String?
    if (ciDebugKeystore != null) {
        signingConfigs.create("ciDebug") {
            storeFile = rootProject.file(ciDebugKeystore).also {
                require(it.isFile) { "Signing keystore does not exist: $ciDebugKeystore" }
            }
            storePassword = requiredSigningSetting("REXPOCKET_KEYSTORE_PASSWORD")
            keyAlias = requiredSigningSetting("REXPOCKET_KEY_ALIAS")
            keyPassword = requiredSigningSetting("REXPOCKET_KEY_PASSWORD")
        }
    }

    buildTypes {
        create("dev") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".dev"
            buildConfigField("boolean", "SELF_UPDATE", "false")
            matchingFallbacks += "debug"
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        // CI publishes this minified, non-debuggable build as rexpocket.apk, signed with the same
        // permanent fork key as its debug APK. Without -Prexpocket.debugKeystore a local optimized
        // build uses the machine's debug key. See docs/design/signing.md before installing a build
        // from another signer: Android cannot update an app signed with a different certificate.
        create("optimized") {
            initWith(getByName("release"))
            // R8 in full mode (AGP's default), with the rules in proguard-rules.pro: what JSch and
            // libghostty's JNI_OnLoad find by name. See docs/design/r8.md.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("ciDebug") ?: signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
        // The optimized build with every class the instrumented tests call kept (renamed still):
        // device-test.yml runs a set of the tests against it to catch a missing keep rule. Only
        // what -Prexpocket.testBuildType=minified asks for; see docs/design/r8.md.
        create("minified") {
            initWith(getByName("optimized"))
            proguardFile("proguard-test-keep.pro")
            testProguardFiles("proguard-test.pro")
        }
        // The debug APK CI publishes beside it carries the same key.
        signingConfigs.findByName("ciDebug")?.let { getByName("debug").signingConfig = it }
    }

    (findProperty("rexpocket.testBuildType") as String?)?.let { testBuildType = it }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        // The unit tests run the real libghostty-vt on this computer; the Android classes the
        // session touches (a Handler for its debounce) only need to exist.
        unitTests.isReturnDefaultValues = true
        // The Compose screen tests on the JVM (Robolectric, Roborazzi) read the app's resources.
        unitTests.isIncludeAndroidResources = true
    }

    // The screen tests in src/sharedTest run twice from one source: on the JVM (Robolectric) with
    // the debug unit tests, quick to run on any computer, and on a device with the instrumented
    // ones. Debug only, and the minified build the device tests run against: the activity they put a
    // screen in is declared in src/debug.
    sourceSets {
        getByName("testDebug").java.srcDir("src/sharedTest/java")
        getByName("androidTest").java.srcDir("src/sharedTest/java")
        // The test host activity the Compose tests need, for the tests run against the minified build.
        getByName("minified").manifest.srcFile("src/debug/AndroidManifest.xml")
    }

    packaging {
        // The native libraries stay uncompressed and 16 KB page-aligned in the APK, and are mapped
        // straight from it. That is what Android 15 checks on a device with 16 KB pages: a
        // compressed library cannot be checked at all, and a debuggable build says so at launch.
        // The APK is larger to download (about 31 MB instead of 16 MB), smaller once installed,
        // since nothing is unpacked beside it.
        jniLibs.useLegacyPackaging = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// libghostty-vt, the official Ghostty terminal library, built from the revision pinned in
// native/ghostty/source.json together with the JNI layer beside it: see tools/build-ghostty.py.
// The library lands in src/main/jniLibs, which is not tracked.
val buildGhostty by tasks.registering(Exec::class) {
    group = "build"
    description = "Builds libghostty_jni.so from the pinned official Ghostty source."
    commandLine("python3", rootProject.file("tools/build-ghostty.py").absolutePath)
    inputs.dir(rootProject.file("native/ghostty"))
    inputs.file(rootProject.file("tools/build-ghostty.py"))
    outputs.file(layout.projectDirectory.file("src/main/jniLibs/arm64-v8a/libghostty_jni.so"))
}
tasks.named("preBuild") { dependsOn(buildGhostty) }

// The tsnet library behind the tailnet/ Go module, built from the versions its go.mod pins by
// tools/build-tailnet.sh. The AAR lands in libs, which is not tracked.
//
// The Netbird client adds about 30 MB to the APK, so it is a build choice: -Prexpocket.netbird=true
// builds libs/tailnet-netbird.aar, which also holds Netbird's node, and compiles the app's Netbird
// node (src/netbird). The default build has no Netbird in it: it offers the Netbird add-on instead
// (src/addon), a separate app, :netbirdaddon, that the app binds. See docs/design/netbird-addon.md.
val tailnetLibrary = if (withNetbird) "libs/tailnet-netbird.aar" else "libs/tailnet.aar"
val withAddon = !withNetbird
android.sourceSets {
    getByName("main").java.srcDir(if (withNetbird) "src/netbird/java" else "src/addon/java")
    // The add-on client's own tests: on the JVM, and on a device beside the add-on.
    if (withAddon) {
        getByName("test").java.srcDir("src/testAddon/java")
        getByName("androidTest").java.srcDir("src/androidTestAddon/java")
    }
}

val buildTailnet by tasks.registering(Exec::class) {
    group = "build"
    description = "Builds $tailnetLibrary from the tailnet/ Go module."
    commandLine("sh", rootProject.file("tools/build-tailnet.sh").absolutePath)
    // Always set, so a REXPOCKET_NETBIRD in Gradle's own environment cannot build the other library.
    environment("REXPOCKET_NETBIRD", if (withNetbird) "1" else "0")
    // ANDROID_HOME may be set only in local.properties, which the script cannot read.
    if (System.getenv("ANDROID_HOME") == null) {
        localProperties.getProperty("sdk.dir")?.let { environment("ANDROID_HOME", it) }
    }
    environment("JAVA_HOME", System.getProperty("java.home"))
    inputs.files(fileTree(rootProject.file("tailnet")) { exclude("**/*_test.go") })
    inputs.files(rootProject.file("tools/build-tailnet.sh"), rootProject.file("tools/check-16kb.sh"))
    outputs.file(layout.projectDirectory.file(tailnetLibrary))
}
tasks.named("preBuild") { dependsOn(buildTailnet) }

// The same sources built for this computer: the JVM unit tests load it to run the real libghostty-vt.
val hostLibraryDir = rootProject.file("native/.build/host")
val buildGhosttyHost by tasks.registering(Exec::class) {
    group = "build"
    description = "Builds libghostty_jni for this computer, for the JVM unit tests."
    commandLine(
        "python3", rootProject.file("tools/build-ghostty.py").absolutePath,
        "--host", "--jdk", System.getProperty("java.home"),
    )
    inputs.dir(rootProject.file("native/ghostty"))
    inputs.file(rootProject.file("tools/build-ghostty.py"))
    outputs.dir(hostLibraryDir)
}
tasks.withType<Test>().configureEach {
    dependsOn(buildGhosttyHost)
    // A new libghostty is a reason to run them again, not just a changed test.
    inputs.dir(hostLibraryDir)
    systemProperty("java.library.path", hostLibraryDir.absolutePath)
}

// Robolectric's Android for the JVM screen tests comes through Gradle's own repositories, cached
// like any other dependency, instead of Robolectric fetching it from Maven Central as the tests
// run. One Android version: the one src/test/resources/robolectric.properties names. Only the
// debug unit tests run screens (see src/sharedTest), so a release build needs no Java 21.
val robolectricAndroid: Configuration by configurations.creating { isTransitive = false }
val robolectricJars by tasks.registering(Sync::class) {
    from(robolectricAndroid)
    into(layout.buildDirectory.dir("robolectric"))
}
tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
    dependsOn(robolectricJars)
    // Android 15 for Robolectric needs Java 21 or newer, and Gradle itself runs on 17.
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", layout.buildDirectory.dir("robolectric").get().asFile.absolutePath)
    // Roborazzi writes each screenshot the tests take to build/outputs/roborazzi, for review.
    systemProperty("roborazzi.test.record", "true")
    // Real rendering, so screenshots show the screen and layout is measured as on a phone.
    systemProperty("robolectric.graphicsMode", "NATIVE")
    systemProperty("robolectric.pixelCopyRenderMode", "hardware")
}

// A release build is only made with the release key: with no key set it stops before anything is
// signed, instead of producing an APK that cannot update the installed app.
gradle.taskGraph.whenReady {
    if (allTasks.none { it.project == project && Regex("(package|bundle)Release").matches(it.name) }) return@whenReady
    val release = android.signingConfigs.getByName("release")
    if (release.storeFile == null || release.storePassword == null || release.keyAlias == null || release.keyPassword == null) {
        throw GradleException("Release builds need REXPOCKET_KEYSTORE, REXPOCKET_KEYSTORE_PASSWORD, REXPOCKET_KEY_ALIAS and REXPOCKET_KEY_PASSWORD (Gradle properties, environment or local.properties); see the README.")
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // Screens driven and captured on the JVM: see src/sharedTest.
    testImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    robolectricAndroid("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.40.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.40.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    // The fake Rex the scenarios in :core run on, for the screen tests that connect to one.
    testImplementation(testFixtures(project(":core")))
    androidTestImplementation(testFixtures(project(":core")))
    // :core is a JVM module and brings org.json:json for its own tests and JVM use. Android has
    // org.json built in, and that copy is the one that runs: packing the Maven one as well let R8
    // optimize against it (its JSONException is a RuntimeException, Android's is not), and the
    // optimized APK failed verification at launch. Only the JVM unit tests take the Maven copy.
    implementation(project(":core")) { exclude(group = "org.json", module = "json") }
    testImplementation("org.json:json:20240303")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    // What the window is wide enough for: one column, or a list beside its pane.
    implementation("androidx.compose.material3.adaptive:adaptive")
    implementation("androidx.activity:activity-compose:1.9.3")
    // ExploreByTouchHelper: the terminal's lines as virtual views for TalkBack.
    implementation("androidx.customview:customview:1.1.0")
    // The home screen widget: what needs the person, what is done and what works, per host.
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // The camera behind Pair via QR Code; the code itself is read by zxing in :core.
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    // The official tailscale.com tsnet library behind the tailnet/ Go module, see tools/build-tailnet.sh.
    implementation(files(tailnetLibrary))
    // The contract of the Netbird add-on the default build binds, and the AIDL it is bound by.
    if (withAddon) implementation(project(":netbirdaddon-api"))
}

// The instrumented tests run on Android's org.json too (see the :core dependency above).
configurations.configureEach {
    if (name.contains("AndroidTest")) exclude(group = "org.json", module = "json")
}
