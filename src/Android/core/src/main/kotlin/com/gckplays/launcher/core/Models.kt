package com.gckplays.launcher.core

import kotlinx.serialization.Serializable

/** Espelham os modelos de GckLauncher.Core. O que o celular não usa é ignorado na leitura. */
@Serializable enum class ModKind { Mod, Loader }
@Serializable enum class NetworkScope { Unknown, HostOnly, AllClients }

/** Tested só aparece quando o criador confirma uma partida real naquela plataforma. */
@Serializable enum class PlatformSupport { NotTested, Tested, NotSupported }

@Serializable
data class ModFile(val fileName: String, val size: Long, val sha256: String, val url: String? = null, val providesLoader: Boolean = false)

@Serializable
data class ModVersion(val version: String, val file: ModFile, val dependsOn: List<String> = emptyList(), val gameVersion: String? = null)

@Serializable
data class ModEntry(
    val id: String, val name: String, val author: String, val officialPage: String = "", val description: String = "",
    val category: String = "", val kind: ModKind = ModKind.Mod, val scope: NetworkScope = NetworkScope.Unknown,
    val windows: PlatformSupport = PlatformSupport.NotTested, val android: PlatformSupport = PlatformSupport.NotTested,
    val coverSha256: String? = null, val versions: List<ModVersion>,
    /** Este é o mod de PC; o mesmo mod, feito para Android, é esse outro item. */
    val androidModId: String? = null
) {
    val latest get() = versions.last()
}

@Serializable
data class ManifestItem(
    val modId: String, val name: String, val author: String, val version: String, val kind: ModKind = ModKind.Mod,
    val scope: NetworkScope = NetworkScope.Unknown, val file: ModFile, val dependsOn: List<String> = emptyList()
) {
    /** Um arquivo do aparelho pode não informar a versão. */
    val label get() = "$name $version".trim()
}

@Serializable
data class Manifest(
    val schemaVersion: Int, val modpackId: String, val revision: Int, val name: String, val description: String = "",
    val gameVersion: String? = null, val windows: PlatformSupport = PlatformSupport.NotTested,
    val android: PlatformSupport = PlatformSupport.NotTested, val items: List<ManifestItem>
) {
    /** O carregador (BepInEx) publicado é o do Windows, então não vai para o celular. */
    val mods get() = items.filter { it.kind == ModKind.Mod }

    /** Montado neste aparelho, em vez de publicado: os publicados começam na revisão 1. */
    val isLocal get() = revision == 0
}

/** Mods guardados neste aparelho. */
@Serializable
data class SavedPack(val id: String, val isModpack: Boolean, val manifest: Manifest, val savedAt: Long)

@Serializable
data class Settings(
    val installationId: String, val sounds: Boolean = true, val music: Boolean = true, val musicVolume: Float = 0.8f,
    val reduceMotion: Boolean = false, val gameMod: Boolean = true
)

/** Erro esperado, com mensagem pronta para mostrar. */
class LauncherException(message: String, cause: Throwable? = null) : Exception(message, cause)
