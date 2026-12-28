package com.gckplays.launcher.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gckplays.launcher.core.LocalProfiles
import com.gckplays.launcher.core.ModEntry
import com.gckplays.launcher.core.ModKind
import com.gckplays.launcher.core.NetworkScope
import com.gckplays.launcher.core.PlatformSupport
import com.gckplays.launcher.core.SavedPack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val DISCLAIMER = "This mod is not affiliated with Among Us or Innersloth LLC, and the content contained therein is not endorsed or otherwise sponsored by " +
    "Innersloth LLC. Portions of the materials contained herein are property of Innersloth LLC. © Innersloth LLC."

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodeScreen(state: LauncherState) = Scrolling {
    val focus = LocalFocusManager.current
    val idle = state.working == null
    val look = { focus.clearFocus(); state.preview() }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.hero).padding(18.dp), Arrangement.spacedBy(14.dp)) {
        Quiet("Digite o código que o GCK compartilhou para ver os mods da gravação.", color = Color(0xFFD8F5E9))
        Field(state.code, "GCK-XXXX-XXX", "Código do modpack", size = 22.sp, onDone = look, onChange = state::type,
            options = KeyboardOptions(KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Go))
        Action("Ver modpack", Modifier.fillMaxWidth(), primary = state.pack == null, enabled = idle && state.code.isNotBlank(), onClick = look)
        state.pack?.let { pack ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x66051412)).padding(16.dp), Arrangement.spacedBy(10.dp)) {
                Name(pack.name)
                if (pack.description.isNotBlank()) Quiet(pack.description)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SupportChip(pack.android)
                    pack.mods.forEach { Chip("${it.name} ${it.version}") }
                }
                if (pack.android == PlatformSupport.NotSupported) Quiet("O GCK marcou esse modpack como só para Windows. Use o launcher no PC.")
                else Action("Baixar", Modifier.fillMaxWidth(), primary = true, enabled = idle, onClick = state::downloadPack)
            }
        }
    }
    AndroidNote(state)
}

@Composable
fun ModsScreen(state: LauncherState) {
    var search by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val mods = remember(state.gallery) { state.gallery.orEmpty().filter { it.kind == ModKind.Mod } }
    val found = mods.filter { mod ->
        (category == null || mod.category == category) && search.trim().let { s -> listOf(mod.name, mod.author, mod.description).any { it.contains(s, true) } }
    }
    // Fica fora da lista: a resposta do seletor precisa chegar mesmo se o editor sair da tela.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> state.addFiles(uris.map { it.toString() }) }
    // O Android não conhece o tipo .dll, então o seletor mostra tudo e a conferência é nossa.
    val pickFiles = { try { picker.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { state.pickerMissing() } }
    LazyVerticalGrid(
        GridCells.Adaptive(300.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 14.dp, bottom = 90.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        wide("abas") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tab("Galeria", !state.showSaved, Modifier.weight(1f)) { state.showSaved = false }
                Tab("Baixados", state.showSaved, Modifier.weight(1f)) { state.showSaved = true }
            }
        }
        val draft = state.draft
        if (state.showSaved && draft != null) {
            wide("editor") { ProfileEditor(draft, state, pickFiles) }
        } else if (state.showSaved) {
            wide("novo") { Action("Novo perfil", Modifier.fillMaxWidth(), primary = true, enabled = state.working == null) { state.edit(null) } }
            wide("aviso") { AndroidNote(state) }
            if (state.saved.isEmpty()) wide("vazio") { Quiet("Nenhum mod baixado ainda. Use um código do GCK, a galeria ou crie um perfil com os mods que quiser.", Modifier.padding(8.dp)) }
            items(state.saved, { it.id }) { SavedCard(it, state) }
        } else {
            if (mods.isNotEmpty()) wide("busca") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field(search, "Buscar mods", "Buscar mods", options = KeyboardOptions(imeAction = ImeAction.Search)) { search = it }
                    val categories = mods.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
                    if (categories.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                        Tab("Todas", category == null) { category = null }
                        categories.forEach { name -> Tab(name, category == name) { category = name } }
                    }
                }
            }
            if (state.loadingGallery && mods.isEmpty()) wide("carregando") {
                Column(Modifier.padding(8.dp), Arrangement.spacedBy(12.dp)) {
                    Quiet("Carregando a galeria. Se o servidor estava dormindo, leva cerca de um minuto.")
                    LinearProgressIndicator(Modifier.fillMaxWidth(), Palette.highlight, Palette.raised)
                }
            } else if (state.galleryError != null) wide("erro") {
                Panel { Quiet(state.galleryError!!); Action("Tentar de novo", primary = true, onClick = state::loadGallery) }
            } else if (found.isEmpty()) wide("nada") {
                Quiet(if (mods.isEmpty()) "Ainda não há mods na galeria." else "Nenhum mod combina com essa busca.", Modifier.padding(8.dp))
            }
            items(found, { it.id }) { ModCard(it, state) }
        }
    }
}

private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) { content() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModCard(mod: ModEntry, state: LauncherState) = Panel {
    val look = LocalLook.current
    val cover by produceState<ImageBitmap?>(null, mod.coverSha256, state.coversLoaded) {
        if (value == null) value = state.coverOf(mod)?.let { withContext(Dispatchers.IO) { look.decode(it) } }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)).background(Palette.hero), Alignment.Center) {
            // Sem capa, cada mod ganha sempre o mesmo tripulante, igual no Windows.
            cover?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                ?: Image(look.art(listOf("red", "cyan", "orange", "lime")[mod.id.sumOf { it.code } % 4]), null, Modifier.size(58.dp))
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Name(mod.name)
            Quiet("${mod.author} • ${mod.latest.version}")
        }
    }
    if (mod.description.isNotBlank()) Quiet(mod.description)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SupportChip(mod.android)
        if (mod.category.isNotBlank()) Chip(mod.category)
        when (mod.scope) {
            NetworkScope.HostOnly -> Chip("Opcional para quem entra")
            NetworkScope.AllClients -> Chip("Todos precisam ter")
            NetworkScope.Unknown -> {}
        }
    }
    val saved = state.savedVersion(mod)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            mod.android == PlatformSupport.NotSupported -> {}
            saved == mod.latest.version -> Action("Já baixado") { state.showSaved = true }
            else -> Action(if (saved == null) "Baixar" else "Atualizar para ${mod.latest.version}", primary = true, enabled = state.working == null) { state.download(mod) }
        }
        if (mod.officialPage.isNotBlank()) Action("Página do autor") { state.openUrl(mod.officialPage) }
    }
}

@Composable
private fun ProfileEditor(draft: ProfileDraft, state: LauncherState, pickFiles: () -> Unit) = Panel {
    var search by rememberSaveable { mutableStateOf("") }
    val idle = state.working == null
    Title(if (draft.source == null) "Novo perfil" else if (draft.isCopy) "Editar uma cópia" else "Editar perfil")
    if (draft.isCopy) Quiet("O modpack original continua na lista, sem mudanças, para você jogar com quem usou o mesmo código.", color = Palette.highlight)
    Field(draft.name, "Nome do perfil", "Nome do perfil", onChange = state::renameDraft)
    Name("Mods deste perfil")
    if (draft.items.isEmpty()) Quiet("Nenhum ainda. Adicione quantos quiser, do celular ou da galeria.")
    draft.items.forEach { item -> ModLine(item.label, "Tirar", idle) { state.dropFromDraft(item) } }

    Name("Adicionar do celular")
    Quiet("Escolha um ou mais arquivos .dll ou .zip. O mod precisa ser feito para Android: o de PC pode não carregar. Use só arquivos de quem você confia.")
    Action("Escolher arquivos", Modifier.fillMaxWidth(), enabled = idle, onClick = pickFiles)

    Name("Adicionar da galeria")
    val mods = LocalProfiles.choices(state.gallery.orEmpty())
    val left = mods.filter { mod -> draft.items.none { it.modId == mod.id && it.version == mod.latest.version } }
    val found = left.filter { mod -> listOf(mod.name, mod.author).any { it.contains(search.trim(), true) } }
    if (left.size > 5) Field(search, "Buscar mods", "Buscar mods da galeria", options = KeyboardOptions(imeAction = ImeAction.Search)) { search = it }
    when {
        state.gallery == null && state.galleryError != null -> { Quiet(state.galleryError!!); Action("Tentar de novo", onClick = state::loadGallery) }
        state.gallery == null -> Quiet("Carregando a galeria. Se o servidor estava dormindo, leva cerca de um minuto.")
        mods.isEmpty() -> Quiet("Ainda não há mods para Android na galeria.")
        left.isEmpty() -> Quiet("Todos os mods da galeria já estão neste perfil.")
        found.isEmpty() -> Quiet("Nenhum mod combina com essa busca.")
    }
    found.forEach { mod ->
        ModLine("${mod.name} ${mod.latest.version}", if (draft.items.any { it.modId == mod.id }) "Atualizar" else "Adicionar", idle) { state.addToDraft(mod) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Action(if (draft.isCopy) "Salvar cópia" else "Salvar perfil", primary = true, enabled = idle && draft.items.isNotEmpty(), onClick = state::saveDraft)
        Action("Cancelar", enabled = idle, onClick = state::cancelDraft)
    }
}

@Composable
private fun ModLine(text: String, action: String, enabled: Boolean, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.bg).padding(start = 14.dp, top = 5.dp, end = 5.dp, bottom = 5.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        Action(action, enabled = enabled, onClick = onClick)
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedCard(pack: SavedPack, state: LauncherState) = Panel {
    var confirming by remember { mutableStateOf(false) }
    val idle = state.working == null
    Name(pack.manifest.name)
    Quiet(if (pack.manifest.isLocal) "Perfil deste aparelho" else if (pack.isModpack) "Modpack, revisão ${pack.manifest.revision}" else "Mod da galeria")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SupportChip(pack.manifest.android)
        pack.manifest.mods.forEach { Chip(it.label) }
    }
    if (confirming) {
        Quiet(if (pack.manifest.isLocal) "Remover este perfil? Os arquivos que você escolheu continuam na pasta de origem."
            else "Remover os arquivos deste aparelho? Um modpack só volta com o código.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Remover", danger = true, enabled = idle) { state.remove(pack) }
            Action("Voltar") { confirming = false }
        }
    } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.canPlay && pack.manifest.android != PlatformSupport.NotSupported) Action("Jogar (teste)", primary = true, enabled = idle) { state.playWithMods(pack) }
        Action("Editar", enabled = idle) { state.edit(pack) }
        Action("Conferir", enabled = idle) { state.check(pack) }
        if (state.canExport) Action("Salvar em Downloads", enabled = idle) { state.export(pack) }
        Action("Remover", enabled = idle) { confirming = true }
    }
}

/** O app não promete o que ainda não foi provado em um celular. Detalhes em docs/android.md. */
@Composable
private fun AndroidNote(state: LauncherState) = Panel {
    Name("Jogar com mods no celular")
    Quiet(if (state.canPlay) "Em teste: o jogo pode fechar ou não carregar o mod. Abra pelos mods baixados. A primeira vez demora alguns minutos."
        else "Este aparelho não abre os mods: é preciso um celular de 64 bits. Aqui você vê e baixa os mods.")
}

@Composable
fun SettingsScreen(state: LauncherState) = Scrolling {
    val settings = state.settings
    Panel {
        Title("Tela e som")
        Toggle("Reduzir animações", settings.reduceMotion) { state.change(settings.copy(reduceMotion = it)); state.persist() }
        Toggle("Sons dos botões", settings.sounds) { state.change(settings.copy(sounds = it)); state.persist() }
        Toggle("Música do menu", settings.music) { state.change(settings.copy(music = it)); state.persist() }
        if (settings.music) Slider(settings.musicVolume, { state.change(settings.copy(musicVolume = it)) }, Modifier.semantics { contentDescription = "Volume da música" },
            onValueChangeFinished = state::persist)
    }
    Panel {
        Title("Among Us")
        val game = remember { state.versionOf(AMONG_US) }
        Quiet(if (game == null) "Não encontrei o Among Us neste aparelho." else "Versão instalada: $game")
        if (game != null) Action("Abrir o jogo original") { state.launchApp(AMONG_US) }
        else Action("Ver na Play Store") { state.openUrl("https://play.google.com/store/apps/details?id=$AMONG_US") }
    }
    if (state.canPlay) Panel {
        Title("GCK Launcher no Among Us")
        Toggle("Ativar ao jogar com mods", settings.gameMod) { state.change(settings.copy(gameMod = it)); state.persist() }
        Quiet("Põe o botão Gck Launcher nas configurações do jogo, com ranking, conquistas e partidas rápidas. O ranking mostra o seu nome do Among Us e o seu tempo de uso para todos. " +
            "A mudança vale na próxima vez que você abrir o jogo pelo launcher.")
    }
    if (state.canPlay) Panel {
        Title("Mods (em teste)")
        Quiet("Se o jogo não abrir com mods, teste sem nenhum e envie o registro ao GCK. Ele traz o modelo do celular e o que o jogo registrou ao abrir.")
        Action("Testar sem mods", enabled = state.working == null) { state.playWithoutMods() }
        Action("Enviar registro", enabled = state.working == null) { state.shareLog() }
    }
    Panel {
        Name("GCK Launcher ${state.appVersion}")
        Quiet(DISCLAIMER)
    }
}

@Composable
fun Scrolling(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 14.dp, bottom = 18.dp), Arrangement.spacedBy(14.dp), content = content)
