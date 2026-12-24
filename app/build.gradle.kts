import java.util.Properties

plugins {
    id("com.android.application")
}

// Release signing is read from keystore.properties (not committed). See docs/BUILD.md.
val signingProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "net.suhock.ktvolte"
    compileSdk = 37

    defaultConfig {
        applicationId = "net.suhock.ktvolte"
        minSdk = 35 // Android 15+; the target device runs Android 16/17
        targetSdk = 36
        versionCode = 11
        versionName = "1.0.10"
    }

    signingConfigs {
        if (signingProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // Single-language utility; the six status labels live in the layout.
        disable += "HardcodedText"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources.excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/{AL2.0,LGPL2.1}")
        // BouncyCastle jars each carry the same license texts.
        resources.pickFirsts +=
            setOf("META-INF/LICENSE.md", "META-INF/NOTICE.md", "META-INF/LICENSE.txt", "META-INF/NOTICE.txt")
    }

    dependenciesInfo {
        // No dependency metadata blob in the APK (no Google Play upload intended).
        includeInApk = false
        includeInBundle = false
    }
}

configurations.all {
    resolutionStrategy.dependencySubstitution {
        substitute(module("com.github.Flyfish233:spake2-java")).using(project(":spake2"))
    }
}

dependencies {
    implementation("com.flyfishxu:kadb:2.1.5")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0") // Kadb.pair is a suspend function
    testImplementation("junit:junit:4.13.2")
}
