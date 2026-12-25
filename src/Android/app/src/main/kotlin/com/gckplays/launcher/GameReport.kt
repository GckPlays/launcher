package com.gckplays.launcher

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.gckplays.launcher.ui.AMONG_US
import java.io.File
import java.io.IOException
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Um .zip com o que explica por que o jogo não abriu. Só sai do aparelho quando a pessoa escolhe para quem enviar. */
class GameReport(private val context: Context) {
    fun write(): File {
        val folder = File(context.cacheDir, "registro").apply { deleteRecursively(); mkdirs() }
        val file = File(folder, "registro-gck-launcher.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            fun add(name: String, content: () -> ByteArray) {
                val bytes = try { content() } catch (e: IOException) { "Não consegui ler: $e".toByteArray() }
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
            add("aparelho.txt") { summary().toByteArray() }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) add("saidas.txt") {
                // O motivo que o Android deu para cada processo do app ter fechado, inclusive falta de memória.
                context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 20)
                    .joinToString("\n") { "${Date(it.timestamp)} $it" }.toByteArray()
            }
            add("sistema.txt") {
                // O Android só entrega a cada app as linhas dele mesmo.
                ProcessBuilder("logcat", "-d", "-b", "main,crash", "-v", "threadtime", "-t", "6000").redirectErrorStream(true).start().inputStream.use { it.readBytes() }
            }
            logs().forEach { log -> add(log.name) { log.inputStream().use { input -> tail(input.readBytes()) } } }
        }
        return file
    }

    /** Sem isso o jogo abre, o mod não funciona e a pessoa não tem como saber por quê. */
    fun failedMods(since: Long): List<String> {
        val log = File(root, "$AMONG_US/BepInEx/LogOutput.log")
        if (log.lastModified() < since) return emptyList()
        return try {
            log.useLines { lines -> lines.mapNotNull { FAILED.find(it)?.groupValues?.get(1) }.distinct().toList() }
        } catch (_: IOException) { emptyList() }
    }

    private val root get() = File(Environment.getExternalStorageDirectory(), "FusionCore")

    private fun logs(): List<File> {
        val top = root.listFiles { f -> f.isFile && (f.name.startsWith("registro") || f.name.endsWith(".txt")) }.orEmpty()
            .sortedByDescending { it.lastModified() }.take(6)
        return top + File(root, "$AMONG_US/BepInEx").listFiles { f -> f.isFile && f.extension == "log" }.orEmpty()
    }

    private fun tail(bytes: ByteArray) = if (bytes.size <= MAX) bytes else bytes.copyOfRange(bytes.size - MAX, bytes.size)

    private fun summary() = buildString {
        appendLine("GCK Launcher ${BuildConfig.VERSION_NAME}")
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        appendLine("Memória: ${memory.totalMem shr 20} MB, ${memory.availMem shr 20} MB livres")
        appendLine("Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}, ${Build.SUPPORTED_ABIS.joinToString()}")
        try {
            val game = context.packageManager.getPackageInfo(AMONG_US, 0)
            val info = game.applicationInfo!!
            appendLine("Among Us ${game.versionName}, instalado por ${installer()}")
            appendLine("Bibliotecas em ${info.nativeLibraryDir}: ${File(info.nativeLibraryDir).list()?.joinToString() ?: "nenhuma"}")
            (listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()).forEach { apk ->
                val libraries = try { ZipFile(apk).use { zip -> zip.entries().asSequence().map { it.name }.filter { it.startsWith("lib/") }.toList() } } catch (e: IOException) { listOf("$e") }
                appendLine("${File(apk).name}: ${libraries.joinToString()}")
            }
        } catch (_: PackageManager.NameNotFoundException) { appendLine("Among Us não instalado") }
    }

    private fun installer() = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.packageManager.getInstallSourceInfo(AMONG_US).installingPackageName
        else @Suppress("DEPRECATION") context.packageManager.getInstallerPackageName(AMONG_US)
    } catch (_: PackageManager.NameNotFoundException) { null }

    private companion object {
        const val MAX = 4 * 1024 * 1024
        // [Error  :   BepInEx] Error loading [Nome 1.0.0]: motivo
        val FAILED = Regex("""^\[Error\s*:\s*BepInEx] (?:Error loading|Could not load) \[(.+?)]""")
    }
}
