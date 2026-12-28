package com.gckplays.launcher.ui

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gckplays.launcher.core.Achievement
import com.gckplays.launcher.core.Api
import com.gckplays.launcher.core.BlobStore
import com.gckplays.launcher.core.GameMod
import com.gckplays.launcher.core.LauncherException
import com.gckplays.launcher.core.LauncherUpdate
import com.gckplays.launcher.core.Library
import com.gckplays.launcher.core.LocalProfiles
import com.gckplays.launcher.core.Manifest
import com.gckplays.launcher.core.ManifestItem
import com.gckplays.launcher.core.ModEntry
import com.gckplays.launcher.core.PlatformSupport
import com.gckplays.launcher.core.Ranking
import com.gckplays.launcher.core.SavedPack
import com.gckplays.launcher.core.Settings
import com.gckplays.launcher.core.SharedMatch
import com.gckplays.launcher.core.Updater
import com.gckplays.launcher.core.manifestFor
import com.gckplays.launcher.core.playerToken
import com.gckplays.launcher.core.sha256
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

enum class Screen { Code, Mods, Settings, Quick, Ranking, Achievements }

/** Perfil sendo criado ou editado. */
data class ProfileDraft(val source: SavedPack?, val name: String, val items: List<ManifestItem>) {
    /** O modpack de um código fica como o criador publicou, para a pessoa ainda poder jogar com o grupo. */
    val isCopy get() = source?.isModpack == true
}

data class Notice(val text: String, val isError: Boolean)

/** Estado e ações do app inteiro. Sobrevive à rotação da tela. */
class LauncherState(private val root: File, private val server: String, updates: String, private val device: Device, private val scope: CoroutineScope) {
    private val blobs = BlobStore(File(root, "mods"))
    private val covers = BlobStore(File(root, "capas"))
    private val library = Library(root, blobs) { draft?.items.orEmpty().map { it.file.sha256 }.toSet() }
    private val player = playerToken(library.loadSettings().installationId)
    private val api = Api(server, covers, player)
    private val updater = Updater(updates, device.appVersion, File(root, "atualizacao"))
    private var nextUpdateCheck = 0L
    private var job: Job? = null
    private var visible = false
    private var beating: Job? = null

    var settings by mutableStateOf(library.loadSettings()); private set
    var screen by mutableStateOf<Screen?>(null); private set
    var showSaved by mutableStateOf(false)
    var saved by mutableStateOf(library.list()); private set

    var draft by mutableStateOf<ProfileDraft?>(null); private set

    var code by mutableStateOf(""); private set
    var pack by mutableStateOf<Manifest?>(null); private set

    var gallery by mutableStateOf<List<ModEntry>?>(null); private set
    var galleryError by mutableStateOf<String?>(null); private set
    var loadingGallery by mutableStateOf(false); private set
    /** Muda quando chega uma capa, para os cartões tentarem de novo. */
    var coversLoaded by mutableIntStateOf(0); private set

    var period by mutableStateOf("day"); private set
    var ranking by mutableStateOf(Online<Ranking>()); private set
    var achievements by mutableStateOf(Online<List<Achievement>>()); private set
    var matches by mutableStateOf(Online<List<SharedMatch>>()); private set
    /** Sala escolhida, esperando a confirmação. */
    var asking by mutableStateOf<SharedMatch?>(null); private set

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
        when (target) {
            Screen.Mods -> if (gallery == null) loadGallery()
            Screen.Quick -> { asking = null; loadMatches() }
            Screen.Ranking -> loadRanking(period)
            Screen.Achievements -> loadAchievements()
            else -> {}
        }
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
        beating?.cancel()
        if (!value) return
        checkUpdate()
        // Com o jogo aberto quem marca o tempo é o mod.
        beating = scope.launch {
            while (true) {
                try { api.beat() } catch (_: LauncherException) {} // sem internet, este pedaço não conta
                delay(120_000)
            }
        }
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
        success(if (manifest.isLocal) "Perfil ${pack.manifest.name} pronto para jogar." else "${pack.manifest.name} foi baixado e conferido.")
    }

    // ---- Perfis montados pela pessoa

    fun edit(pack: SavedPack?) {
        val name = pack?.manifest?.name.orEmpty()
        draft = ProfileDraft(pack, if (pack?.isModpack == true) "${name.take(50).trim()} (editado)" else name.take(LocalProfiles.MAX_NAME), pack?.manifest?.mods.orEmpty())
        if (gallery == null) loadGallery()
    }

    fun renameDraft(name: String) { draft = draft?.copy(name = name.take(LocalProfiles.MAX_NAME)) }

    fun addToDraft(mod: ModEntry) {
        val now = draft ?: return
        try { draft = now.copy(name = now.name.ifBlank { mod.name.take(LocalProfiles.MAX_NAME) }, items = LocalProfiles.add(now.items, gallery.orEmpty(), mod.id)) }
        catch (e: LauncherException) { show(e.message!!, true) }
    }

    fun dropFromDraft(item: ManifestItem) {
        val now = draft ?: return
        val other = LocalProfiles.neededBy(now.items, item)
        if (other != null) show("${other.name} precisa de ${item.name}. Tire ${other.name} antes.", true)
        else draft = now.copy(items = now.items - item)
    }

    /** Copia os arquivos escolhidos para o perfil em edição. Um arquivo recusado não impede os outros. */
    fun addFiles(uris: List<String>) {
        if (uris.isEmpty() || draft == null) return
        run("Lendo os arquivos") {
            val errors = mutableListOf<String>()
            for ((i, uri) in uris.withIndex()) {
                progress = i.toFloat() / uris.size
                try {
                    val name = withContext(Dispatchers.IO) { device.pickedName(uri) }
                    val item = blobs.import(name) { device.openPicked(uri) }
                    val now = draft ?: return@run
                    draft = now.copy(name = now.name.ifBlank { item.name.take(LocalProfiles.MAX_NAME) }, items = LocalProfiles.addFiles(now.items, listOf(item)))
                } catch (e: LauncherException) { errors += e.message!! }
            }
            if (errors.isNotEmpty()) throw LauncherException(errors.joinToString("\n"))
        }
    }

    fun pickerMissing() = show("Este aparelho não tem um app para escolher arquivos.", true)

    fun cancelDraft() {
        draft = null
        scope.launch { if (working == null) library.clean() }
    }

    fun saveDraft() = run("Preparando") {
        val now = draft ?: return@run
        store(LocalProfiles.build(now.name, now.items, saved, now.source), false)
        // O perfil novo já está completo: o mod avulso que deu origem a ele sai da lista.
        now.source?.takeIf { !now.isCopy && !it.manifest.isLocal }?.let { library.remove(it); saved = library.list() }
        draft = null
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
        start(mods, pack.manifest.mods)
    }

    /** Primeiro teste em um celular novo: mostra se o problema é do carregador ou de um mod. */
    fun playWithoutMods() = run("Abrindo o jogo") {
        if (device.versionOf(AMONG_US) == null) throw LauncherException("Instale o Among Us da Play Store antes.")
        start(emptyList(), null)
    }

    /** Sem used, o jogo abre sem nem o mod do launcher. */
    private suspend fun start(mods: List<ModToPlay>, used: List<ManifestItem>?, join: SharedMatch? = null) {
        val own = if (settings.gameMod && used != null) withContext(Dispatchers.IO) { launcherMod(used, join) } else null
        play(Sound.Launch)
        try { launchMark.writeText("") } catch (_: IOException) {} // só o aviso na volta depende disso
        device.playWithMods(mods + listOfNotNull(own), settings.reduceMotion)
    }

    private fun launcherMod(used: List<ManifestItem>, join: SharedMatch?): ModToPlay? {
        val dll = device.launcherMod() ?: return null
        val key = UUID.randomUUID().toString()
        val file = File(root, GameMod.FILE)
        val body = GameMod.pack(dll, server, player, used, join, key)
        try {
            linkKey.writeText(key)
            file.writeBytes(body)
        } catch (e: IOException) { throw LauncherException("Não consegui preparar o mod do launcher. Confira o espaço livre.", e) }
        return ModToPlay(file, GameMod.FILE, sha256(body))
    }

    /** Muda a cada abertura do jogo e só o mod conhece. Fica no disco porque o Android costuma fechar o app durante o jogo. */
    private val linkKey = File(root, "chave-do-jogo")

    // ---- Ranking, conquistas e partidas

    fun loadRanking(period: String) {
        this.period = period
        ranking = Online()
        load({ api.ranking(period) }) { if (this.period == period) ranking = it }
    }

    fun loadAchievements() {
        achievements = Online()
        load(api::achievements) { achievements = it }
    }

    fun loadMatches() {
        matches = Online()
        load(api::matches) { matches = it }
    }

    private fun <T> load(ask: suspend () -> T, keep: (Online<T>) -> Unit) {
        scope.launch { keep(try { Online(ask()) } catch (e: LauncherException) { Online(error = e.message) }) }
    }

    fun ask(match: SharedMatch?) { asking = match }

    /** Pedido que chegou por um link. Com a chave certa, a pessoa já confirmou dentro do jogo. */
    fun openMatch(id: String, key: String?) {
        if (update != null) return
        val fromGame = key != null && linkKey.exists() && linkKey.readText() == key
        if (fromGame) join(id)
        else run("Procurando a sala") {
            val match = api.match(id)
            open(Screen.Quick)
            asking = match
        }
    }

    /** Baixa o que falta e abre o jogo já na sala. */
    fun join(id: String, withOptional: Boolean = false) = run("Procurando a sala") {
        if (!device.canPlay) throw LauncherException("Este aparelho não abre os mods: é preciso um celular de 64 bits.")
        if (device.versionOf(AMONG_US) == null) throw LauncherException("Instale o Among Us da Play Store antes.")
        // De novo no servidor: a sala pode ter fechado, enchido ou trocado de mods.
        val match = api.match(id)
        match.blocker()?.let { throw LauncherException(it) }
        val ready = match.findPack(saved, withOptional)?.takeIf { library.damaged(it).isEmpty() }
        val used = when {
            match.required.isEmpty() && !(withOptional && match.optional.isNotEmpty()) -> emptyList()
            ready != null -> ready.manifest.mods
            else -> match.manifest(withOptional).also { store(it, true) }.mods
        }
        asking = null
        notice = null
        start(used.map { ModToPlay(blobs.fileOf(it.file.sha256), Library.exportName(it.file), it.file.sha256) }, used, match)
        if (!settings.gameMod) show("O mod do launcher está desligado nos Ajustes. Entre pelo código ${match.code} (${match.region}).", false)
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
