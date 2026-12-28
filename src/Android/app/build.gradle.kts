import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
}

// A chave de assinatura nunca entra no repositório: -Pgck.signing=<arquivo .properties>. Sem ela, só o APK de teste (debug) é instalável.
val signing = providers.gradleProperty("gck.signing").orNull?.let(::file)

// O mesmo número do app de Windows. 0.9.0 vira 900, e o Android só atualiza para um número maior.
val version = providers.fileContents(rootProject.layout.projectDirectory.file("../../versao.txt")).asText.get().trim()
val versionNumber = version.split('.').map(String::toInt).let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }

val loader = findProject(":loader")

android {
    namespace = "com.gckplays.launcher"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.gckplays.launcher"
        minSdk = 26
        targetSdk = 36
        versionCode = versionNumber
        versionName = version
        buildConfigField("String", "SERVER_URL", "\"${providers.gradleProperty("gck.server").get()}\"")
        buildConfigField("String", "UPDATE_URL", "\"${providers.gradleProperty("gck.updates").get()}\"")
    }

    signingConfigs {
        if (signing != null) create("release") {
            val values = Properties().apply { signing.inputStream().use(::load) }
            storeFile = signing.resolveSibling(values.getProperty("storeFile"))
            storePassword = values.getProperty("storePassword")
            keyAlias = values.getProperty("keyAlias")
            keyPassword = values.getProperty("keyPassword")
        }
    }
    buildTypes { release { signingConfig = signingConfigs.findByName("release") } }

    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // O carregador lê as próprias bibliotecas do disco, e o .NET não pode ter os símbolos removidos.
    if (loader != null) packaging.jniLibs { useLegacyPackaging = true; keepDebugSymbols += "*/arm64-v8a/*.so" }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

/** Usa a mesma arte do app de Windows, em vez de uma cópia. Fontes, sons e música podem faltar (veja o README). */
abstract class CopySharedAssets : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val art: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val music: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val mod: ConfigurableFileCollection
    @get:OutputDirectory abstract val output: DirectoryProperty
    @get:Inject abstract val files: FileSystemOperations

    @TaskAction fun copy() {
        files.sync {
            into(output)
            from(art) { include("Menu/**", "Loading/**", "Fonts/*.ttf", "Sounds/*.wav") }
            from(music) { include("menu.mp3"); into("Music") }
            from(mod) { into("Mod") }
        }
    }
}
val sharedAssets = tasks.register<CopySharedAssets>("copySharedAssets") {
    art.from(fileTree("../../Desktop/GckLauncher.Desktop/Assets"))
    music.from(fileTree("../../../musica"))
    // Criado por scripts/gerar-mod.sh. Sem ele o app funciona, mas não põe o botão do launcher no jogo.
    mod.from(fileTree("../../Mod") { include("GckLauncher.Mod.dll") })
}
androidComponents.onVariants { it.sources.assets?.addGeneratedSourceDirectory(sharedAssets, CopySharedAssets::output) }

dependencies {
    implementation(project(":core"))
    loader?.let { implementation(it) }
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation(platform("androidx.compose:compose-bom:2025.10.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
}
