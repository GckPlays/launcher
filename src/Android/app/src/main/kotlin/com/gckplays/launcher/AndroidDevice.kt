package com.gckplays.launcher

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.FileProvider
import com.gckplays.launcher.core.Updater
import com.gckplays.launcher.ui.Device
import com.gckplays.launcher.ui.Look
import com.gckplays.launcher.ui.ModToPlay
import com.gckplays.launcher.ui.Sound
import java.io.File
import java.io.IOException
import java.io.InputStream

private const val PLAY_ACTIVITY = "dev.allofus.fusioncore.PlayActivity"

class AndroidDevice(private val context: Context) : Device {
    private val audio = Audio(context)

    override val appVersion = BuildConfig.VERSION_NAME
    override val canExport = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    override fun versionOf(packageName: String): String? = try {
        context.packageManager.getPackageInfo(packageName, 0).versionName ?: "desconhecida"
    } catch (_: PackageManager.NameNotFoundException) { null }

    override fun launch(packageName: String): Boolean =
        context.packageManager.getLaunchIntentForPackage(packageName)?.let(::start) ?: false

    override fun openUrl(url: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) { false }

    override fun export(file: File, name: String): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw IOException("Precisa do Android 10")
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/GCK Launcher")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Downloads indisponível")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("Downloads indisponível")).use { output -> file.inputStream().use { it.copyTo(output) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: IOException) { resolver.delete(uri, null, null); throw e }
        // O Android muda o nome se já houver um arquivo igual.
        return resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
    }

    override fun pickedName(uri: String): String {
        val name = try {
            context.contentResolver.query(Uri.parse(uri), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (_: RuntimeException) { null } // cada app de arquivos falha de um jeito; o endereço ainda serve
        return name ?: Uri.parse(uri).lastPathSegment.orEmpty()
    }

    override fun openPicked(uri: String): InputStream = try {
        context.contentResolver.openInputStream(Uri.parse(uri)) ?: throw IOException("Arquivo indisponível")
    } catch (e: RuntimeException) { throw IOException("O Android negou a leitura", e) }

    override val canPlay = "arm64-v8a" in Build.SUPPORTED_ABIS &&
        try { Class.forName(PLAY_ACTIVITY, false, javaClass.classLoader); true } catch (_: ClassNotFoundException) { false }

    override fun playWithMods(mods: List<ModToPlay>, calm: Boolean) = context.startActivity(Intent().setClassName(context, PLAY_ACTIVITY)
        .putExtra("files", mods.map { it.file.path }.toTypedArray())
        .putExtra("names", mods.map { it.name }.toTypedArray())
        .putExtra("sha256", mods.map { it.sha256 }.toTypedArray())
        .putExtra("calm", calm)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    override fun launcherMod(): ByteArray? = try { context.assets.open("Mod/GckLauncher.Mod.dll").use { it.readBytes() } } catch (_: IOException) { null }

    override fun failedMods(since: Long) = GameReport(context).failedMods(since)

    override fun shareLog() {
        val file = GameReport(context).write()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.registro", file)
        val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri("registro", uri) }
        context.startActivity(Intent.createChooser(send, "Enviar registro").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun installUpdate(apk: File): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.registro", apk, Updater.FILE)
        return start(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    override fun play(sound: Sound) = audio.play(sound)
    override fun applyMusic(on: Boolean, volume: Float, muffled: Boolean) = audio.applyMusic(on, volume, muffled)
    fun release() = audio.release()
}

fun loadLook(assets: AssetManager): Look {
    // As fontes do GCK ficam fora do GitHub (veja o README). Sem elas o app usa a Rubik.
    val present = assets.list("Fonts").orEmpty().toSet()
    fun font(file: String) = FontFamily(Font("Fonts/${if (file in present) file else "Rubik_500Medium.ttf"}", assets))
    return Look(font("Amongus.ttf"), font("VCR_OSD_Mono.ttf"),
        load = { name -> assets.open("Menu/$name.png").use { BitmapFactory.decodeStream(it) }.asImageBitmap() },
        decode = ::decodeCover)
}

/** Reduz ao carregar: uma capa pequena em MB pode ocupar centenas deles aberta. */
private fun decodeCover(file: File) = BitmapFactory.Options().run {
    inJustDecodeBounds = true
    BitmapFactory.decodeFile(file.path, this)
    inJustDecodeBounds = false
    inSampleSize = 1
    while (maxOf(outWidth, outHeight) / inSampleSize > 640) inSampleSize *= 2
    BitmapFactory.decodeFile(file.path, this)?.asImageBitmap()
}
