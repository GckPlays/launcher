package com.gckplays.launcher.core

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.ZipFile

/** Confere um arquivo de mod escolhido no aparelho antes de ele entrar em um perfil. */
internal object ModFiles {
    private const val MAX_VERSION_SCAN = 64L * 1024 * 1024
    private val productVersion = "ProductVersion\u0000".toByteArray(Charsets.UTF_16LE)

    /** Recusa o que o carregador do Android não teria como abrir. O conteúdo decide, não só o nome. */
    fun check(file: File, name: String) {
        if (name.endsWith(".zip", true)) checkZip(file, name) else checkDll(file, name)
    }

    /** Todo mod do BepInEx é uma DLL do .NET. Uma DLL comum do Windows, como o winhttp.dll, não roda no Android. */
    private fun checkDll(file: File, name: String) {
        val isNet = try {
            RandomAccessFile(file, "r").use { dll ->
                fun u16(at: Long): Int { dll.seek(at); return dll.read() or (dll.read() shl 8) }
                fun u32(at: Long) = u16(at).toLong() or (u16(at + 2).toLong() shl 16)
                val pe = if (u16(0) == 0x5A4D) u32(0x3C) else -1
                if (pe < 0 || u32(pe) != 0x4550L) throw LauncherException("$name não é uma DLL válida.")
                val optional = pe + 24
                val directories = optional + if (u16(optional) == 0x20B) 112 else 96
                u32(directories - 4) > 14 && u32(directories + 14 * 8) != 0L // cabeçalho do .NET
            }
        } catch (e: IOException) { throw LauncherException("$name não é uma DLL válida.", e) }
        if (!isNet) throw LauncherException("$name não é um mod: é uma DLL do Windows, que não funciona no celular.")
    }

    /** As mesmas regras de ModInbox, no carregador: vai BepInEx/plugins ou, sem essa pasta, as DLLs soltas. */
    private fun checkZip(file: File, name: String) {
        val paths = try {
            ZipFile(file).use { zip -> zip.entries().asSequence().filterNot { it.isDirectory }.map { "/" + it.name.replace('\\', '/') }.toList() }
        } catch (e: IOException) { throw LauncherException("$name não é um .zip válido.", e) }
        catch (e: IllegalArgumentException) { throw LauncherException("$name não é um .zip válido.", e) }
        if (paths.any { "/../" in it }) throw LauncherException("$name contém um caminho inseguro. Ele não foi adicionado.")
        val dlls = paths.map { it.lowercase() }.filter { it.endsWith(".dll") }
        val hasMod = dlls.any { "/bepinex/plugins/" in it } ||
            dlls.any { "/bepinex/" !in it && "/dotnet/" !in it && !it.endsWith("/winhttp.dll") }
        if (!hasMod) throw LauncherException(
            if (dlls.isEmpty()) "$name não tem nenhum mod dentro." else "$name só tem o BepInEx, que o celular não precisa. Escolha o arquivo do mod.")
    }

    /** Versão que o autor gravou na DLL, ou vazio. */
    fun versionOf(file: File, name: String): String {
        if (!name.endsWith(".dll", true) || file.length() > MAX_VERSION_SCAN) return ""
        val bytes = file.readBytes()
        // A última é a do próprio mod: DLLs embutidas nele ficam antes.
        var at = (bytes.size - productVersion.size downTo 0).firstOrNull { start -> productVersion.indices.all { bytes[start + it] == productVersion[it] } } ?: return ""
        at += productVersion.size
        while (at + 1 < bytes.size && bytes[at].toInt() == 0 && bytes[at + 1].toInt() == 0) at += 2
        val text = String(bytes, at, minOf(160, bytes.size - at), Charsets.UTF_16LE).substringBefore('\u0000')
        // O compilador do C# acrescenta "+commit" à versão.
        return text.substringBefore('+').trim().takeIf { it.length <= 40 && it.firstOrNull()?.isDigit() == true }.orEmpty()
    }
}
