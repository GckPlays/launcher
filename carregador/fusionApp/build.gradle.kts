// Biblioteca usada pelo GCK Launcher para Android (propriedade gck.loader do build dele).
plugins {
    id("com.android.library")
    kotlin("android")
    id("com.google.protobuf")
    id("kotlin-parcelize")
}

dependencies {
    implementation("androidx.core:core:1.17.0")
    implementation("androidx.annotation:annotation:1.9.1")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.coordinatorlayout:coordinatorlayout:1.3.0")
    implementation("com.google.android.material:material:1.13.0")
    implementation("com.google.protobuf:protobuf-javalite:4.36.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("com.google.android.play:asset-delivery:2.3.0")
}

android {
    namespace = "dev.allofus.fusioncore"
    compileSdk = 36

    buildFeatures {
        prefab = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        minSdk = 24
        buildConfigField("String", "APPLICATION_ID", "\"com.gckplays.launcher\"")
        ndk {
            abiFilters.add("arm64-v8a")
            // abiFilters.add("armeabi-v7a")
        }
    }

    externalNativeBuild {
        cmake {
            path = File("./src/main/jni/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += listOf("*/armeabi-v7a/*.so", "*/arm64-v8a/*.so")
        }
    }

    // The art and the fonts come from GCK Launcher, which puts them in the app. The tests of this module read them from there.
    sourceSets["debug"].assets.srcDir(rootProject.file("../Desktop/GckLauncher.Desktop/Assets"))

    testOptions { unitTests.isIncludeAndroidResources = true }

    lint {
        abortOnError = false
    }
}


protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:4.35.1"
    }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                create("java") {
                    option("lite")
                }
            }
        }
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
