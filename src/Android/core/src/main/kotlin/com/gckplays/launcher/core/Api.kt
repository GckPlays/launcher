package com.gckplays.launcher.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException

/** Rotas públicas do servidor (docs/servidor.md). O celular não tem o painel do criador nem o login dele. */
class Api(server: String, private val covers: BlobStore, private val player: String = "") {
    private val base = server.trimEnd('/')

    suspend fun mods(): List<ModEntry> = parse { json.decodeFromString(ListSerializer(ModEntry.serializer()), send("GET", "/v1/mods")) }

    /** Sem a capa o cartão mostra um tripulante, então a falha não derruba a galeria. */
    suspend fun cover(sha256: String): Boolean = try {
        if (!covers.has(sha256)) covers.download("$base/v1/covers/$sha256", sha256, 1024 * 1024)
        true
    } catch (_: LauncherException) { false }

    /** Mostra o modpack sem gastar uma utilização do código. */
    suspend fun preview(code: String, installationId: String) = code("preview", code, installationId)

    /** Conta uma utilização por aparelho. */
    suspend fun redeem(code: String, installationId: String) = code("redeem", code, installationId)

    /** Sinal de uso do ranking. O tempo quem conta é o servidor. */
    suspend fun beat() { send("POST", "/v1/beat", "{}", true) }

    suspend fun ranking(period: String): Ranking = parse { json.decodeFromString(Ranking.serializer(), send("GET", "/v1/ranking?period=$period", null, true)) }
    suspend fun achievements(): List<Achievement> = parse { json.decodeFromString(ListSerializer(Achievement.serializer()), send("GET", "/v1/achievements", null, true)) }
    suspend fun matches(): List<SharedMatch> = parse { json.decodeFromString(ListSerializer(SharedMatch.serializer()), send("GET", "/v1/matches?platform=android")) }

    /** Falha com aviso se a sala já saiu da lista. */
    suspend fun match(id: String): SharedMatch {
        if (id.isEmpty() || id.length > 64 || id.any { !it.isLetterOrDigit() && it != '-' }) throw LauncherException("Essa partida não existe.")
        return parse { json.decodeFromString(SharedMatch.serializer(), send("GET", "/v1/matches/$id?platform=android")) }
    }

    private suspend fun code(action: String, input: String, installationId: String): Manifest {
        val code = CodeFormat.normalize(input) ?: throw LauncherException("Código inválido. O formato é GCK-XXXX-XXX.")
        val body = buildJsonObject { put("code", code); put("installationId", installationId); put("platform", "android") }.toString()
        val text = send("POST", "/v1/codes/$action", body)
        return parse {
            val answer = json.parseToJsonElement(text).jsonObject
            val raw = answer.getValue("manifest").jsonObject
            if (raw.getValue("schemaVersion").jsonPrimitive.content != "1")
                throw LauncherException("Esse modpack precisa de uma versão mais nova do GCK Launcher.")
            if (ManifestHash.of(raw) != answer.getValue("sha256").jsonPrimitive.content)
                throw LauncherException("O manifesto desse modpack foi alterado depois de publicado. Download cancelado.")
            json.decodeFromJsonElement<Manifest>(raw)
        }
    }

    private suspend fun send(method: String, path: String, body: String? = null, asPlayer: Boolean = false): String = withContext(Dispatchers.IO) {
        try {
            val connection = open(base + path)
            try {
                connection.requestMethod = method
                connection.setRequestProperty("Accept", "application/json")
                if (asPlayer) connection.setRequestProperty("Authorization", "Bearer $player")
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toByteArray()) }
                }
                val status = connection.responseCode
                if (status in 200..299) return@withContext connection.inputStream.use { it.readBytes() }.decodeToString()
                val text = connection.errorStream?.use { it.readBytes() }?.decodeToString().orEmpty()
                throw LauncherException(errorIn(text)
                    ?: "O servidor do GCK Launcher está com problemas (HTTP $status). Tente de novo em alguns minutos.")
            } finally { connection.disconnect() }
        } catch (e: IOException) { throw LauncherException(OFFLINE, e) }
    }

    /** Erros da própria hospedagem vêm em HTML, não no formato da API. */
    private fun errorIn(text: String): String? = try {
        (json.parseToJsonElement(text) as? JsonObject)?.get("error")?.jsonPrimitive?.content
    } catch (_: IllegalArgumentException) { null }

    private inline fun <T> parse(block: () -> T): T = try { block() } catch (e: LauncherException) { throw e }
        catch (e: Exception) {
            if (e is SerializationException || e is IllegalArgumentException || e is NoSuchElementException)
                throw LauncherException("O servidor mandou uma resposta que este launcher não entende. Veja se há uma versão mais nova.", e)
            throw e
        }
}

/** Monta um pacote avulso da galeria: o mod e tudo de que ele depende. */
fun manifestFor(mods: List<ModEntry>, id: String): Manifest {
    val chosen = LinkedHashMap<String, ModEntry>()
    fun add(id: String, neededBy: String?) {
        if (id in chosen) return
        val mod = mods.firstOrNull { it.id == id }
            ?: throw LauncherException(if (neededBy == null) "Esse mod saiu da galeria." else "$neededBy precisa de um mod que não está na galeria ($id).")
        if (mod.kind == ModKind.Loader) return
        chosen[id] = mod
        mod.latest.dependsOn.forEach { add(it, mod.name) }
    }
    add(id, null)
    val main = chosen[id] ?: throw LauncherException("Esse arquivo é só para o Windows.")
    return Manifest(1, main.id, 1, main.name, main.description, main.latest.gameVersion, main.windows, main.android,
        chosen.values.map { ManifestItem(it.id, it.name, it.author, it.latest.version, it.kind, it.scope, it.latest.file, it.latest.dependsOn) })
}
