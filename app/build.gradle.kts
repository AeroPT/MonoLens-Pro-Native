plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.monolens.nativepro"
    compileSdk = 34
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.monolens.nativepro"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"

        vectorDrawables {
            useSupportLibrary = true
        }

        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++20", "-O3")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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

    buildFeatures {
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("io.coil-kt:coil-compose:2.6.0")

    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    debugImplementation("androidx.compose.ui:ui-tooling")
}

tasks.register("packageDebug16k") {
    dependsOn("assembleDebug")
    doLast {
        val buildTools = file("C:/Android/build-tools/36.0.0")
        val zipalign = file("${buildTools.absolutePath}/zipalign.exe")
        val apksigner = file("${buildTools.absolutePath}/apksigner.bat")
        val apkIn = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk").get().asFile
        val apkOut = layout.buildDirectory.file("outputs/apk/debug/app-debug-16k.apk").get().asFile
        val keystore = file("${System.getProperty("user.home")}/.android/debug.keystore")

        exec {
            commandLine(zipalign.absolutePath, "-p", "-f", "-v", "16", apkIn.absolutePath, apkOut.absolutePath)
        }
        exec {
            commandLine(
                apksigner.absolutePath, "sign",
                "--ks", keystore.absolutePath,
                "--ks-pass", "pass:android",
                "--key-pass", "pass:android",
                apkOut.absolutePath
            )
        }
    }
}

afterEvaluate {
    tasks.findByName("assembleDebug")?.finalizedBy("packageDebug16k")
}