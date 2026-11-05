plugins { id("com.android.application") version "9.5.0" }

android {
    namespace = "com.squirrelly.vbrowser.geckolab"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.squirrelly.vbrowser.geckolab"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1-lab"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    packaging { jniLibs.useLegacyPackaging = true }
}

dependencies {
    implementation("org.mozilla.geckoview:geckoview:159.0.20261102144711")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test:rules:1.5.0")
    androidTestImplementation("androidx.test:runner:1.5.2")
}
