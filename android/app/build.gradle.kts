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
        versionCode = 1
        versionName = "0.1.0"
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

    // Vosk model files are already compressed; storing them as-is makes the first unpack faster.
    androidResources {
        noCompress += listOf("fst", "mdl", "int", "conf", "mat", "dubm", "ie", "stats")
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
