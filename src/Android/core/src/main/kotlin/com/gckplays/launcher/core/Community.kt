package com.gckplays.launcher.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Espelham Community.cs. */
@Serializable data class RankingEntry(val position: Int, val name: String, val seconds: Long, val isYou: Boolean = false)
@Serializable data class Ranking(val period: String, val entries: List<RankingEntry>, val you: RankingEntry? = null)
@Serializable data class Achievement(val id: String, val name: String, val description: String, val unlockedAt: String? = null)

@Serializable
data class MatchMod(
    val name: String, val version: String, val required: Boolean, val android: PlatformSupport = PlatformSupport.NotTested, val item: ManifestItem? = null
) {
    /** Nome na lista de salas. Opcional = dá para entrar sem ele: só o host usa, ou é só visual. */
    val label get() = "$name $version".trim() + if (required) "" else " (opcional)"
}

@Serializable
data class SharedMatch(
    val id: String, val title: String, val code: String, val region: String, val players: Int, val maxPlayers: Int,
    val gameVersion: String? = null, val platform: String? = null, val mods: List<MatchMod> = emptyList()
) {
    val isFull get() = players >= maxPlayers
    val required get() = mods.filter { it.required }
    /** Mods da sala que não são exigidos e que este aparelho pode instalar, se a pessoa quiser. */
    val optional get() = mods.filter { !it.required && it.item != null && it.android != PlatformSupport.NotSupported }

    /** Por que não dá para entrar pelo celular. Nulo = dá. */
    fun blocker(): String? {
        val unknown = required.filter { it.item == null }
        val wrong = required.filter { it.android == PlatformSupport.NotSupported }
        return when {
            isFull -> "Essa sala está cheia."
            unknown.isNotEmpty() -> "Não dá para entrar: ${unknown.joinToString { it.name }} não está na galeria do GCK Launcher. Peça o mod para quem criou a sala."
            wrong.isNotEmpty() -> "Não dá para entrar: ${wrong.joinToString { it.name }} não funciona no Android."
            else -> null
        }
    }

    /** Pacote já baixado com exatamente os mods da sala. Os opcionais só contam se a pessoa pediu. */
    fun findPack(saved: List<SavedPack>, withOptional: Boolean = false): SavedPack? = saved.firstOrNull { pack ->
        val own = pack.manifest.mods.map { it.file.sha256 }.toSet()
        (if (withOptional) required + optional else required).all { it.item?.file?.sha256 in own } &&
            pack.manifest.mods.all { mod -> mod.scope == NetworkScope.HostOnly || mods.any { it.item?.file?.sha256 == mod.file.sha256 } }
    }

    /** Pacote "Partida rápida", refeito a cada sala diferente. */
    fun manifest(withOptional: Boolean = false) =
        Manifest(1, "partida-rapida-gck", 1, "Partida rápida", items = (if (withOptional) required + optional else required).map { it.item!! })
}

/** Senha do jogador, a mesma conta de Community.PlayerToken no Windows. */
fun playerToken(installationId: String) = MessageDigest.getInstance("SHA-256").digest("gck-jogador:$installationId".toByteArray()).toHex()

/** O mod do próprio launcher, que vai junto toda vez que o jogo abre com mods e não aparece na lista. */
object GameMod {
    const val FILE = "GckLauncher.zip"

    /** O carregador desempacota BepInEx/plugins de dentro do .zip. O mod lê o arquivo em LaunchInfo.Read. */
    fun pack(dll: ByteArray, server: String, player: String, mods: List<ManifestItem>, join: SharedMatch?, key: String): ByteArray {
        val info = buildJsonObject {
            put("server", server.trimEnd('/'))
            put("player", player)
            putJsonArray("mods") {
                for (mod in mods) add(buildJsonObject { put("name", mod.name); put("version", mod.version); put("sha256", mod.file.sha256); put("scope", mod.scope.name) })
            }
            if (join != null) putJsonObject("join") { put("code", join.code); put("region", join.region) }
            put("key", key)
        }.toString()
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, body) in listOf("GckLauncher.Mod.dll" to dll, "gck-launcher.json" to info.toByteArray())) {
                zip.putNextEntry(ZipEntry("BepInEx/plugins/$name"))
                zip.write(body)
            }
        }
        return bytes.toByteArray()
    }
}
