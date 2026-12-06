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

    buildTypes {
        release {
            isMinifyEnabled = false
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

// The face lives in /web (so it can be opened in a desktop browser too).
// Copy it into the APK assets before every build.
val copyWeb by tasks.registering(Copy::class) {
    from(rootProject.file("../web"))
    into(layout.projectDirectory.dir("src/main/assets/web"))
}
tasks.named("preBuild") { dependsOn(copyWeb) }
