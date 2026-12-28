package com.gckplays.launcher.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.UUID

internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

internal const val OFFLINE = "Não consegui falar com o servidor do GCK Launcher. Verifique sua internet e tente de novo."

/** Arquivos guardados pelo SHA-256, na pasta privada do app. */
class BlobStore(private val dir: File) {
    init { dir.mkdirs() }

    fun fileOf(sha256: String): File {
        if (sha256.length != 64 || sha256.any { it !in "0123456789abcdef" }) throw LauncherException("O hash SHA-256 do arquivo é inválido.")
        return File(dir, sha256)
    }

    fun has(sha256: String) = fileOf(sha256).exists()

    suspend fun isIntact(file: ModFile): Boolean = withContext(Dispatchers.IO) {
        val saved = fileOf(file.sha256)
        saved.exists() && saved.inputStream().use { hash(it) } == file.sha256
    }

    /** Garante o arquivo no aparelho com o conteúdo exato que o manifesto pede. */
    suspend fun ensure(file: ModFile, progress: (Float) -> Unit) {
        if (isIntact(file)) return
        fileOf(file.sha256).delete()
        val url = file.url ?: throw LauncherException("${file.fileName} não tem link para baixar de novo. Se ele veio deste celular, toque em Editar, adicione o arquivo outra vez e salve.")
        download(url, file.sha256, MAX_FILE, progress)
    }

    internal suspend fun download(url: String, sha256: String, limit: Long, progress: (Float) -> Unit = {}) = withContext(Dispatchers.IO) {
        val target = fileOf(sha256)
        val temp = File(dir, "${UUID.randomUUID()}.part")
        try {
            val connection = open(url)
            try {
                // O HttpURLConnection não segue desvio de https para http, então ele chega aqui como 3xx.
                if (connection.responseCode != 200) throw LauncherException("O servidor recusou o download (HTTP ${connection.responseCode}).")
                if (connection.contentType?.startsWith("text/html") == true) throw LauncherException("O link do mod abre uma página, não um arquivo.")
                val length = connection.contentLengthLong
                if (length > limit) throw LauncherException("O arquivo é grande demais.")
                val received = connection.inputStream.use { input -> copy(input, temp, limit) { total -> if (length > 0) progress(total.toFloat() / length) } }
                if (received != sha256)
                    throw LauncherException("O arquivo baixado é diferente do publicado (SHA-256 não confere). Nada foi guardado.")
                if (!temp.renameTo(target)) throw IOException("Não foi possível gravar $target")
            } finally { connection.disconnect() }
        } catch (e: IOException) {
            throw LauncherException("Falha no download. Verifique sua internet e o espaço livre e tente de novo.", e)
        } finally { temp.delete() }
    }

    /**
     * Guarda uma cópia de um arquivo escolhido no aparelho, para o perfil continuar funcionando se o original for apagado.
     * Só fica o que passa na conferência.
     */
    suspend fun import(rawName: String, open: () -> InputStream): ManifestItem = withContext(Dispatchers.IO) {
        val name = Library.exportName(rawName)
        val temp = File(dir, "${UUID.randomUUID()}.part")
        try {
            val sha256 = open().use { copy(it, temp, MAX_FILE) {} }
            ModFiles.check(temp, name)
            val file = ModFile(name, temp.length(), sha256)
            val version = ModFiles.versionOf(temp, name)
            if (!temp.renameTo(fileOf(sha256))) throw IOException("Não foi possível gravar $name")
            ManifestItem(name, name.substringBeforeLast('.'), "", version, file = file)
        } catch (e: IOException) {
            throw LauncherException("Não consegui ler $name. Confira se o arquivo ainda existe e se há espaço livre.", e)
        } finally { temp.delete() }
    }

    /** Copia e devolve o SHA-256 do que foi copiado. */
    private suspend fun copy(input: InputStream, target: File, limit: Long, progress: (Long) -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        target.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > limit) throw LauncherException("O arquivo é grande demais.")
                digest.update(buffer, 0, read)
                output.write(buffer, 0, read)
                progress(total)
            }
        }
        return digest.digest().toHex()
    }

    /** Apaga o que não está em uso e restos de downloads interrompidos. */
    fun prune(used: Set<String>) {
        dir.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    private fun hash(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) { val read = input.read(buffer); if (read < 0) break; digest.update(buffer, 0, read) }
        return digest.digest().toHex()
    }

    private companion object { const val MAX_FILE = 500L * 1024 * 1024 }
}

/** Abre só HTTPS. HTTP vale apenas para o próprio aparelho, usado nos testes. */
internal fun open(url: String): HttpURLConnection {
    val uri = try { URI(url) } catch (e: Exception) { throw LauncherException("O link de download é inválido.", e) }
    if (uri.scheme != "https" && !(uri.scheme == "http" && uri.host == "127.0.0.1"))
        throw LauncherException("O link de download precisa começar com https://.")
    return (uri.toURL().openConnection() as HttpURLConnection).apply {
        connectTimeout = 30_000
        readTimeout = 100_000 // o servidor gratuito dorme e leva cerca de um minuto para acordar
    }
}

/** Mods e preferências guardados no aparelho. Cada gravação troca o arquivo inteiro, para nunca sobrar pela metade. */
class Library(
    private val root: File, private val blobs: BlobStore,
    /** SHA-256 dos arquivos de um perfil ainda não salvo, que não podem ser apagados. */
    private val editing: () -> Set<String> = { emptySet() }
) {
    private val packs = File(root, "packs").apply { mkdirs() }
    private val settingsFile = File(root, "settings.json")

    fun loadSettings(): Settings =
        (if (settingsFile.exists()) read<Settings>(settingsFile) else null)
            ?: Settings(UUID.randomUUID().toString().replace("-", "")).also(::saveSettings)

    fun saveSettings(settings: Settings) = write(settingsFile, json.encodeToString(Settings.serializer(), settings))

    fun list(): List<SavedPack> = packs.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
        .mapNotNull { read<SavedPack>(it) }.sortedByDescending { it.savedAt }

    /** O registro só é gravado depois que todos os arquivos chegaram conferidos. */
    suspend fun save(manifest: Manifest, isModpack: Boolean, now: Long, progress: (String, Float) -> Unit): SavedPack {
        val mods = manifest.mods
        if (mods.isEmpty()) throw LauncherException("Esse pacote não tem nenhum mod para o celular.")
        mods.forEachIndexed { i, item ->
            blobs.ensure(item.file) { part -> progress("Baixando ${item.name} ${item.version}", (i + part) / mods.size) }
        }
        val id = if (manifest.isLocal) "local-${manifest.modpackId}" else idOf(manifest.modpackId, isModpack)
        val pack = SavedPack(id, isModpack, manifest, now)
        withContext(Dispatchers.IO) {
            write(File(packs, "${pack.id}.json"), json.encodeToString(SavedPack.serializer(), pack))
            pruneFiles()
        }
        return pack
    }

    suspend fun damaged(pack: SavedPack): List<ManifestItem> = pack.manifest.mods.filterNot { blobs.isIntact(it.file) }

    suspend fun remove(pack: SavedPack) = withContext(Dispatchers.IO) {
        File(packs, "${pack.id}.json").delete()
        pruneFiles()
    }

    /** Apaga os arquivos que nenhum perfil usa. */
    suspend fun clean() = withContext(Dispatchers.IO) { pruneFiles() }

    private fun pruneFiles() = blobs.prune(list().flatMap { it.manifest.mods }.map { it.file.sha256 }.toSet() + editing())

    private inline fun <reified T> read(file: File): T? = try { json.decodeFromString<T>(file.readText()) }
        catch (_: SerializationException) { null } catch (_: IllegalArgumentException) { null }

    private fun write(file: File, text: String) {
        val temp = File(file.path + ".tmp")
        try {
            temp.writeText(text)
            if (!temp.renameTo(file)) throw IOException("Não foi possível gravar $file")
        } catch (e: IOException) { throw LauncherException("Não consegui gravar no aparelho. Confira o espaço livre.", e) }
    }

    companion object {
        /** O prefixo separa um modpack de um mod da galeria com o mesmo nome. */
        fun idOf(id: String, isModpack: Boolean) =
            (if (isModpack) "pack-" else "mod-") + id.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("")

        /** Nome para salvar fora do app, sem pasta nem caractere que o sistema recuse. */
        fun exportName(file: ModFile) = exportName(file.fileName)

        fun exportName(fileName: String): String {
            val name = fileName.substringAfterLast('/').substringAfterLast('\\').filter { it.isLetterOrDigit() || it in " ._-()+[]" }.trim(' ', '.')
            if (!name.endsWith(".dll", true) && !name.endsWith(".zip", true)) throw LauncherException("$fileName não é um arquivo de mod. Use um .dll ou .zip.")
            return name
        }
    }
}
