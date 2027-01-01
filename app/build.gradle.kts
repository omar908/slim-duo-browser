import org.gradle.api.tasks.testing.Test
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val appVersion = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}

android {
    namespace = "com.squirrelly.slimbrowser"
    if (providers.gradleProperty("incognitoCookieProbe").orNull == "true") {
        sourceSets.getByName("androidTest").manifest.srcFile("src/androidTest/incognito-probe-manifest.xml")
    }
    compileSdk = 34
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.4" }

    defaultConfig {
        applicationId = "com.squirrelly.slimbrowser"
        minSdk = 24
        targetSdk = 34
        versionCode = appVersion.getProperty("versionCode").toInt()
        versionName = appVersion.getProperty("versionName")
        
        // optimize for speed
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
    // AGP 8.2 cannot guarantee 16 KiB ZIP alignment for uncompressed JNI entries.
    // Extract compressed libraries at install time; ELF LOAD segments are 16 KiB aligned.
    packaging { jniLibs.useLegacyPackaging = true }
}

dependencies {
    implementation("androidx.compose.ui:ui:1.5.4")
    implementation("androidx.compose.material3:material3:1.1.2")
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.webkit:webkit:1.13.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    
    // Unit test dependencies (JVM-only, no device needed)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito.kotlin:mockito-kotlin:5.2.1")
    testImplementation("org.robolectric:robolectric:4.12.1")
    testImplementation("androidx.test:core:1.5.0")

    // Instrumented integration test dependencies (run on device/emulator)
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test:runner:1.5.2")
    androidTestImplementation("androidx.test:rules:1.5.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")

    // Networking (OkHttp) - For network interceptors and DNS
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    // Verify the APK signature before handing an update to Android's installer.
    implementation("com.android.tools.build:apksig:8.2.0")
    
    // JSON (Gson)
    implementation("com.google.code.gson:gson:2.10.1")
    
    // Coroutines for background tasks
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    
    // Swipe Refresh
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")

    // ViewModel + LiveData
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-livedata-ktx:2.7.0")

    // by viewModels() delegate
    implementation("androidx.activity:activity-ktx:1.8.2")

    // Jetpack WindowManager — foldable / dual-screen detection
    implementation("androidx.window:window:1.2.0")
    implementation("androidx.window:window-java:1.2.0")

    // JVM test helpers
    testImplementation("androidx.arch.core:core-testing:2.2.0")

    // Instrumented test helpers
    androidTestImplementation("androidx.window:window-testing:1.2.0")
}



val nativeRoot = rootProject.file("native/filtering")
val nativeTarget = layout.buildDirectory.dir("native-filtering").get().asFile
val windows = System.getProperty("os.name").startsWith("Windows")
// Toolchains are dependencies, not build outputs: Gradle clean must not delete them.
val portableCargoHome = rootProject.file(".tools/rust/cargo")
val portableRustupHome = rootProject.file(".tools/rust/rustup")
val portableCargo = portableCargoHome.resolve("bin/cargo.exe")
val cargoOverride = providers.gradleProperty("filterCargo").orNull
val userCargo = file(System.getenv("CARGO_HOME") ?: "${System.getProperty("user.home")}/.cargo")
    .resolve("bin/${if (windows) "cargo.exe" else "cargo"}")
val localToolchain = cargoOverride == null && windows && portableCargo.exists()
val cargo = cargoOverride ?: if (localToolchain) portableCargo.absolutePath
    else if (userCargo.exists()) userCargo.absolutePath else "cargo"

val checkFilteringToolchain = tasks.register("checkFilteringToolchain") {
    doLast {
        val available = if (cargo != "cargo") file(cargo).isFile else System.getenv("PATH").orEmpty()
            .split(File.pathSeparator).any { File(it, if (windows) "cargo.exe" else "cargo").isFile }
        check(available) {
            "Rust Cargo was not found. On Windows run powershell -ExecutionPolicy Bypass -File scripts/setup-filtering.ps1 " +
                "from the project root, then Sync Gradle. The project toolchain is kept in .tools/rust and survives clean. " +
                "Alternatively install Rust or pass -PfilterCargo=<absolute-cargo-path>."
        }
    }
}

fun Exec.rustEnvironment() {
    dependsOn(checkFilteringToolchain)
    workingDir(nativeRoot)
    if (localToolchain) {
        environment("CARGO_HOME", portableCargoHome.absolutePath)
        environment("RUSTUP_HOME", portableRustupHome.absolutePath)
        environment("RUSTUP_TOOLCHAIN", "1.99.1-x86_64-pc-windows-gnu")
    }
    inputs.files(fileTree(nativeRoot) { include("src/**", "Cargo.toml", "Cargo.lock", "rust-toolchain.toml") })
}
val hostName = if (windows) "vbrowser_filtering.dll" else if (System.getProperty("os.name").startsWith("Mac")) "libvbrowser_filtering.dylib" else "libvbrowser_filtering.so"
val hostLibrary = nativeTarget.resolve("release/$hostName")
val hostBuild = tasks.register<Exec>("buildFilteringHost") {
    rustEnvironment()
    outputs.file(hostLibrary)
    commandLine(cargo, "build", "--locked", "--release", "--manifest-path", nativeRoot.resolve("Cargo.toml"), "--target-dir", nativeTarget)
}
tasks.withType<Test>().configureEach {
    // Android/Compose sandboxes accumulate across the large Robolectric suite.
    // Bound both worker memory and lifetime; share this policy with tagged release tests.
    maxHeapSize = "1024m"
    maxParallelForks = 1
    forkEvery = 40
    dependsOn(hostBuild)
    systemProperty("vbrowser.filtering.library", hostLibrary.absolutePath)
    // Robolectric resolves Android runtimes itself, outside Gradle repositories.
    // Use Maven Central's canonical host instead of the rate-limited repo1 alias.
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
}
tasks.register<JavaExec>("auditFilteringSource") {
    dependsOn(hostBuild, "compileDebugUnitTestKotlin")
    classpath = tasks.named<Test>("testDebugUnitTest").get().classpath
    mainClass.set("com.squirrelly.slimbrowser.privacy.FilterSourceAudit")
    systemProperty("vbrowser.filtering.library", hostLibrary.absolutePath)
    doFirst {
        val path = providers.gradleProperty("filterSource").orNull
            ?: error("Pass -PfilterSource=<downloaded-list-path>")
        args(rootProject.file(path).absolutePath)
    }
}

val android = extensions.getByType<com.android.build.gradle.AppExtension>()
val ndk = android.sdkDirectory.resolve("ndk/29.0.14206865")
val hostTag = if (windows) "windows-x86_64" else if (System.getProperty("os.name").startsWith("Mac")) "darwin-x86_64" else "linux-x86_64"
val toolchain = ndk.resolve("toolchains/llvm/prebuilt/$hostTag/bin")
val abis = mapOf("arm64-v8a" to "aarch64-linux-android", "armeabi-v7a" to "armv7-linux-androideabi",
    "x86" to "i686-linux-android", "x86_64" to "x86_64-linux-android")
val jni = layout.buildDirectory.dir("filter-jni").get().asFile
val androidBuilds = abis.map { (abi, target) ->
    val build = tasks.register<Exec>("buildFiltering${abi.replace("-", "").replace("_", "")}") {
        rustEnvironment()
        val clangTarget = if (abi == "armeabi-v7a") "armv7a-linux-androideabi" else target
        val linker = toolchain.resolve("${clangTarget}24-clang${if (windows) ".cmd" else ""}")
        environment("CARGO_TARGET_${target.uppercase().replace('-', '_')}_LINKER", linker.absolutePath)
        environment("CARGO_TARGET_${target.uppercase().replace('-', '_')}_RUSTFLAGS", "-C link-arg=-Wl,-z,max-page-size=16384")
        doFirst { check(linker.exists()) { "Install Android NDK 29.0.14206865 before building native filtering" } }
        outputs.file(nativeTarget.resolve("$target/release/libvbrowser_filtering.so"))
        commandLine(cargo, "build", "--locked", "--release", "--target", target, "--manifest-path", nativeRoot.resolve("Cargo.toml"), "--target-dir", nativeTarget)
    }
    tasks.register<Copy>("copyFiltering${abi.replace("-", "").replace("_", "")}") {
        dependsOn(build)
        from(nativeTarget.resolve("$target/release/libvbrowser_filtering.so"))
        into(jni.resolve(abi))
    }
}
android.sourceSets.getByName("main").jniLibs.srcDir(jni)
android.sourceSets.getByName("main").assets.srcDir(nativeRoot.resolve("licenses"))
android.sourceSets.getByName("main").assets.srcDir(rootProject.file("licenses"))

abstract class PackageProjectLicense : DefaultTask() {
    @get:InputFile abstract val licenseFile: RegularFileProperty
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun copyLicense() {
        licenseFile.get().asFile.copyTo(outputDirectory.file("GPL-3.0.txt").get().asFile, overwrite = true)
    }
}

androidComponents.onVariants { variant ->
    val packageLicense = tasks.register<PackageProjectLicense>(
        "package${variant.name.replaceFirstChar { it.uppercaseChar() }}ProjectLicense"
    ) {
        licenseFile.set(rootProject.layout.projectDirectory.file("LICENSE"))
    }
    variant.sources.assets?.addGeneratedSourceDirectory(packageLicense, PackageProjectLicense::outputDirectory)
}
tasks.matching { it.name in setOf("mergeDebugNativeLibs", "mergeReleaseNativeLibs",
    "mergeDebugJniLibFolders", "mergeReleaseJniLibFolders") }.configureEach { dependsOn(androidBuilds) }
