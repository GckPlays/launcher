package com.gckplays.launcher.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.io.File
import java.io.IOException

@Serializable data class Build(val size: Long, val sha256: String)
@Serializable private data class Release(val version: String, val android: Build? = null)

data class LauncherUpdate(val version: String, val build: Build)

/** Procura e baixa a última versão publicada no GitHub. Quem instala é o Android, que só aceita um APK com a mesma assinatura. */
class Updater(source: String, private val current: String, dir: File) {
    private val base = source.trimEnd('/')
    private val blobs = BlobStore(dir)

    /** Nulo se este já é o mais novo, ou se a versão publicada não tem APK. */
    suspend fun check(): LauncherUpdate? = withContext(Dispatchers.IO) {
        try {
            val connection = open("$base/versao.json")
            val text = try {
                if (connection.responseCode == 404) return@withContext null // nada publicado ainda
                if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
                connection.inputStream.use { it.readBytes() }.decodeToString()
            } finally { connection.disconnect() }
            val release = json.decodeFromString(Release.serializer(), text)
            val update = release.android?.takeIf { isNewer(release.version, current) }?.let { LauncherUpdate(release.version, it) }
            blobs.prune(setOfNotNull(update?.build?.sha256)) // o APK já instalado não serve mais
            update
        } catch (e: IOException) { throw LauncherException(FAILED, e) }
            catch (e: SerializationException) { throw LauncherException(FAILED, e) }
            catch (e: IllegalArgumentException) { throw LauncherException(FAILED, e) }
    }

    /** Um APK já baixado e intacto é aproveitado, por exemplo quando a pessoa cancelou a instalação. */
    suspend fun download(update: LauncherUpdate, progress: (Float) -> Unit): File {
        blobs.ensure(ModFile(FILE, update.build.size, update.build.sha256, "$base/$FILE"), progress)
        return blobs.fileOf(update.build.sha256)
    }

    companion object {
        const val FILE = "GCK-Launcher.apk"
        private const val FAILED = "Não consegui verificar se há uma versão nova."

        internal fun isNewer(published: String, current: String): Boolean {
            val (a, b) = listOf(published, current).map { v -> v.split('.').map(String::toInt) }
            for (i in 0 until maxOf(a.size, b.size)) {
                val order = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
                if (order != 0) return order > 0
            }
            return false
        }
    }
}
