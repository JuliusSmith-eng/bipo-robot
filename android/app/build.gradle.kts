plugins {
    id("com.android.application")
}

android {
    namespace = "dev.bipo.robot"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.bipo.robot"
        minSdk = 26          // Android 8.0+
        targetSdk = 36
        // CI sets these: the code grows with every build (so updates always install),
        // the name comes from the release tag (v0.2.0 -> 0.2.0).
        versionCode = System.getenv("BIPO_VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("BIPO_VERSION_NAME") ?: "0.1.0-dev"
        // Phones only (ARM). x86/mips libraries would add ~20 MB for nothing.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // One signing key for every build, so new APKs install over old ones without
    // deleting Bipo's memory. The key comes from GitHub Secrets (see docs).
    // Without the secrets (for example in a fork) the standard debug key is used.
    val keystoreFile = System.getenv("BIPO_KEYSTORE_FILE")
    signingConfigs {
        if (keystoreFile != null) {
            create("bipo") {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("BIPO_KEYSTORE_PASSWORD")
                keyAlias = "bipo"
                keyPassword = System.getenv("BIPO_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            if (keystoreFile != null) signingConfig = signingConfigs.getByName("bipo")
        }
        release {
            isMinifyEnabled = false
            if (keystoreFile != null) signingConfig = signingConfigs.getByName("bipo")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // Lint must not block the build of a hobby robot; warnings still go to the report.
        abortOnError = false
    }
}

dependencies {
    // Offline speech recognition. minSdk 21, includes native libraries for arm and x86.
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
}

// The face lives in /web (so it can be opened in a desktop browser too).
// Copy it into the APK assets before every build.
val copyWeb by tasks.registering(Copy::class) {
    from(rootProject.file("../web"))
    into(layout.projectDirectory.dir("src/main/assets/web"))
}
tasks.named("preBuild") { dependsOn(copyWeb) }
