package com.gckplays.launcher.ui

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gckplays.launcher.core.Api
import com.gckplays.launcher.core.BlobStore
import com.gckplays.launcher.core.LauncherException
import com.gckplays.launcher.core.LauncherUpdate
import com.gckplays.launcher.core.Library
import com.gckplays.launcher.core.Manifest
import com.gckplays.launcher.core.ModEntry
import com.gckplays.launcher.core.PlatformSupport
import com.gckplays.launcher.core.SavedPack
import com.gckplays.launcher.core.Settings
import com.gckplays.launcher.core.Updater
import com.gckplays.launcher.core.manifestFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class Screen { Code, Mods, Settings }

data class Notice(val text: String, val isError: Boolean)

/** Estado e ações do app inteiro. Sobrevive à rotação da tela. */
class LauncherState(root: File, server: String, updates: String, private val device: Device, private val scope: CoroutineScope) {
    private val blobs = BlobStore(File(root, "mods"))
    private val covers = BlobStore(File(root, "capas"))
    private val library = Library(root, blobs)
    private val api = Api(server, covers)
    private val updater = Updater(updates, device.appVersion, File(root, "atualizacao"))
    private var nextUpdateCheck = 0L
    private var job: Job? = null
    private var visible = false

    var settings by mutableStateOf(library.loadSettings()); private set
    var screen by mutableStateOf<Screen?>(null); private set
    var showSaved by mutableStateOf(false)
    var saved by mutableStateOf(library.list()); private set

    var code by mutableStateOf(""); private set
    var pack by mutableStateOf<Manifest?>(null); private set

    var gallery by mutableStateOf<List<ModEntry>?>(null); private set
    var galleryError by mutableStateOf<String?>(null); private set
    var loadingGallery by mutableStateOf(false); private set
    /** Muda quando chega uma capa, para os cartões tentarem de novo. */
    var coversLoaded by mutableIntStateOf(0); private set

    var working by mutableStateOf<String?>(null); private set
    var progress by mutableFloatStateOf(0f); private set
    /** Versão nova publicada. Enquanto existir, o aviso cobre o app e pede a instalação. */
    var update by mutableStateOf<LauncherUpdate?>(null); private set
    var notice by mutableStateOf<Notice?>(null)

    /** A data deste arquivo é a hora em que o jogo abriu. Fica no disco porque o Android costuma fechar o app durante o jogo. */
    private val launchMark = File(root, "jogo-aberto")

    val canPlay get() = device.canPlay
    val canExport get() = device.canExport
    val appVersion get() = device.appVersion
    fun versionOf(app: String) = device.versionOf(app)
    fun coverOf(mod: ModEntry): File? = mod.coverSha256?.takeIf(covers::has)?.let(covers::fileOf)
    fun savedVersion(mod: ModEntry) = saved.firstOrNull { it.id == Library.idOf(mod.id, false) }
        ?.manifest?.items?.firstOrNull { it.modId == mod.id }?.version

    fun open(target: Screen) {
        play(Sound.Open)
        screen = target
        if (target == Screen.Mods && gallery == null) loadGallery()
        updateMusic()
    }

    fun close() {
        play(Sound.Close)
        screen = null
        updateMusic()
    }

    /** A música para quando o app sai da tela. */
    fun setVisible(value: Boolean) {
        visible = value
        val since = launchMark.lastModified()
        if (value && since != 0L) {
            launchMark.delete()
            val failed = device.failedMods(since)
            if (failed.isEmpty()) show("Se o jogo não abriu, vá em Ajustes e toque em Enviar registro.", false)
            else show("O jogo não conseguiu carregar: ${failed.joinToString()}. Vá em Ajustes e toque em Enviar registro.", true)
        }
        updateMusic()
        if (value) checkUpdate()
    }

    /** Procura ao abrir e ao voltar para o app, no máximo a cada 30 minutos. Sem internet, o launcher segue funcionando. */
    private fun checkUpdate() {
        val now = System.currentTimeMillis()
        if (update != null || now < nextUpdateCheck) return
        nextUpdateCheck = now + 60_000
        scope.launch {
            try {
                update = updater.check()
                nextUpdateCheck = now + 30 * 60_000
            } catch (e: LauncherException) { Log.w("GckLauncher", e.message, e.cause) }
        }
    }

    fun installUpdate() = run("Baixando a atualização") {
        val apk = updater.download(update!!) { part -> scope.launch { if (working != null) progress = part } }
        if (!device.installUpdate(apk)) throw LauncherException("O Android não abriu o instalador. Baixe a versão nova pelo site.")
    }

    fun openUpdatePage() = openUrl("https://github.com/GckPlays/launcher/releases/latest")

    fun play(sound: Sound) { if (settings.sounds) device.play(sound) }

    fun change(value: Settings) {
        settings = value
        updateMusic()
    }

    /** Separado de change para o controle de volume não gravar a cada passo. */
    fun persist() = try { library.saveSettings(settings) } catch (e: LauncherException) { show(e.message!!, true) }

    private fun updateMusic() = device.applyMusic(visible && settings.music, settings.musicVolume, screen != null)

    fun type(value: String) {
        code = value.uppercase().take(20)
        pack = null
    }

    fun preview() = run("Consultando o código") { pack = api.preview(code, settings.installationId) }

    fun downloadPack() = run("Preparando") {
        if (pack?.android == PlatformSupport.NotSupported) throw LauncherException("O GCK marcou esse modpack como só para Windows.")
        store(api.redeem(code, settings.installationId), true)
        code = ""
        pack = null
        showSaved = true
        screen = Screen.Mods
        if (gallery == null) loadGallery()
    }

    fun download(mod: ModEntry) = run("Preparando") { store(manifestFor(gallery.orEmpty(), mod.id), false) }

    private suspend fun store(manifest: Manifest, isModpack: Boolean) {
        val pack = library.save(manifest, isModpack, System.currentTimeMillis()) { label, part ->
            scope.launch { if (working != null) { working = label; progress = part } }
        }
        saved = library.list()
        success("${pack.manifest.name} foi baixado e conferido.")
    }

    fun check(pack: SavedPack) = run("Conferindo os arquivos") {
        val damaged = library.damaged(pack)
        if (damaged.isEmpty()) success("${pack.manifest.name}: ${pack.manifest.mods.size} arquivo(s) conferido(s), tudo certo.")
        else store(pack.manifest, pack.isModpack)
    }

    fun remove(pack: SavedPack) = run("Removendo") {
        library.remove(pack)
        saved = library.list()
        success("${pack.manifest.name} removido deste aparelho.")
    }

    fun export(pack: SavedPack) = run("Salvando em Downloads") {
        if (library.damaged(pack).isNotEmpty()) throw LauncherException("Há arquivos faltando ou alterados. Toque em Conferir antes.")
        val names = withContext(Dispatchers.IO) {
            try { pack.manifest.mods.map { device.export(blobs.fileOf(it.file.sha256), Library.exportName(it.file)) } }
            catch (e: IOException) { throw LauncherException("Não consegui salvar em Downloads. Confira o espaço livre.", e) }
        }
        success("Salvo em Downloads: ${names.joinToString()}.")
    }

    fun playWithMods(pack: SavedPack) = run("Preparando os mods") {
        if (pack.manifest.android == PlatformSupport.NotSupported) throw LauncherException("O GCK marcou ${pack.manifest.name} como só para Windows.")
        if (device.versionOf(AMONG_US) == null) throw LauncherException("Instale o Among Us da Play Store antes.")
        if (library.damaged(pack).isNotEmpty()) throw LauncherException("Há arquivos faltando ou alterados. Toque em Conferir antes.")
        val mods = pack.manifest.mods.map { ModToPlay(blobs.fileOf(it.file.sha256), Library.exportName(it.file), it.file.sha256) }
        start(mods)
    }

    /** Primeiro teste em um celular novo: mostra se o problema é do carregador ou de um mod. */
    fun playWithoutMods() = run("Abrindo o jogo") {
        if (device.versionOf(AMONG_US) == null) throw LauncherException("Instale o Among Us da Play Store antes.")
        start(emptyList())
    }

    private fun start(mods: List<ModToPlay>) {
        play(Sound.Launch)
        try { launchMark.writeText("") } catch (_: IOException) {} // só o aviso na volta depende disso
        device.playWithMods(mods, settings.reduceMotion)
    }

    fun shareLog() = run("Juntando o registro") {
        withContext(Dispatchers.IO) {
            try { device.shareLog() } catch (e: IOException) { throw LauncherException("Não consegui gravar o registro. Confira o espaço livre.", e) }
        }
    }

    fun loadGallery() {
        if (loadingGallery) return
        loadingGallery = true
        galleryError = null
        scope.launch {
            try {
                val mods = api.mods()
                gallery = mods
                mods.mapNotNull { it.coverSha256 }.distinct().map { async { if (api.cover(it)) coversLoaded++ } }.awaitAll()
            } catch (e: LauncherException) { galleryError = e.message } finally { loadingGallery = false }
        }
    }

    fun launchApp(app: String) {
        if (device.launch(app)) play(Sound.Launch) else show("Esse app não está instalado neste aparelho.", true)
    }

    fun openUrl(url: String) {
        if (!url.startsWith("https://") || !device.openUrl(url)) show("Não consegui abrir o link.", true)
    }

    fun cancel() { job?.cancel() }

    private fun run(label: String, block: suspend () -> Unit) {
        if (working != null) return
        working = label
        progress = 0f
        notice = null
        job = scope.launch {
            try { block() }
            catch (e: LauncherException) { show(e.message!!, true) }
            catch (e: CancellationException) { show("Cancelado.", false); throw e }
            finally { working = null }
        }
    }

    private fun success(text: String) { play(Sound.Success); show(text, false) }

    private fun show(text: String, isError: Boolean) {
        if (isError) play(Sound.Error)
        notice = Notice(text, isError)
    }
}
