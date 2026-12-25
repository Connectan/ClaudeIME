plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.claudeime"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.connectan.claudeime"
        minSdk = 26
        targetSdk = 34
        versionCode = 6
        versionName = "2.1.1"
        // on-device AI ships native code for 64-bit ARM phones only (keeps the APK small)
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with the debug key so the APK can be sideloaded directly.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // The dictionary and connection matrix are memory-mapped straight out of the APK.
    androidResources { noCompress += listOf("dic", "bin") }
    testOptions { unitTests.isReturnDefaultValues = true; unitTests.isIncludeAndroidResources = true }

    packaging {
        // llama.cpp picks the CPU library that fits the phone from the extracted native directory
        jniLibs { useLegacyPackaging = true }
        resources {
            excludes += listOf(
                "META-INF/versions/**", "META-INF/*.kotlin_module", "META-INF/LICENSE*",
                "META-INF/NOTICE*", "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/*.SF",
                "META-INF/FastDoubleParser-*", "META-INF/*.md"
            )
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.google.android.material:material:1.12.0")
    // Official Anthropic SDK for the optional Claude assistant panel (plain HTTPS, no Google services).
    implementation("com.anthropic:anthropic-java:3.3.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "1400m"
    testLogging { showStandardStreams = true; events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
