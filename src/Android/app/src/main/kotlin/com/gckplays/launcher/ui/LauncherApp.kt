package com.gckplays.launcher.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gckplays.launcher.core.LauncherUpdate
import kotlinx.coroutines.delay

@Composable
fun LauncherApp(state: LauncherState, look: Look) = GckTheme(look) {
    Box(Modifier.fillMaxSize().background(Palette.bg)) {
        Menu(look, state.settings.reduceMotion, state.screen == null && state.update == null, state::play, state::open)

        val time = if (state.settings.reduceMotion) 0 else 220
        AnimatedVisibility(state.screen != null, enter = fadeIn(tween(time)), exit = fadeOut(tween(time))) {
            // Segura os toques para o menu escurecido não responder; tocar fora da janela fecha.
            Box(Modifier.fillMaxSize().background(Color(0xC0030B09)).pointerInput(Unit) { detectTapGestures { state.close() } })
        }
        AnimatedVisibility(
            state.screen != null,
            enter = fadeIn(tween(time)) + scaleIn(tween(time), 0.92f), exit = fadeOut(tween(time)) + scaleOut(tween(time), 0.92f)
        ) {
            // Guarda a última tela para ela não sumir durante a animação de fechar.
            var shown by remember { mutableStateOf(state.screen ?: Screen.Code) }
            state.screen?.let { shown = it }
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp), Alignment.Center) {
                Window(shown, state)
            }
        }
        // Por cima de tudo até instalar. O andamento aparece nos avisos, logo acima.
        state.update?.let { UpdateLayer(it, state) }
        Notices(state, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun UpdateLayer(update: LauncherUpdate, state: LauncherState) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxSize().background(Color(0xE6030B09)).pointerInput(Unit) { detectTapGestures { } }
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
        Alignment.Center
    ) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(shape).background(Palette.bg).border(1.dp, Palette.line, shape)
                .verticalScroll(rememberScrollState()).padding(24.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally
        ) {
            Title("Nova atualização", 34.sp)
            Text("Baixe a nova versão para continuar usando!", fontSize = 18.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)
            Text("Você tem a versão ${state.appVersion}. A nova é a ${update.version} (${(update.build.size + 524_288) / 1_048_576} MB). Seus mods continuam aqui. " +
                "O Android vai pedir para você confirmar a instalação.", fontSize = 14.sp, lineHeight = 19.sp, color = Palette.muted, textAlign = TextAlign.Center)
            val idle = state.working == null
            Action("Instalar", Modifier.fillMaxWidth(), primary = true, enabled = idle) { state.installUpdate() }
            Action("Baixar pelo site", Modifier.fillMaxWidth(), enabled = idle) { state.openUpdatePage() }
        }
    }
}

@Composable
private fun Window(screen: Screen, state: LauncherState) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.widthIn(max = 900.dp).fillMaxWidth().clip(shape).background(Palette.bg).border(1.dp, Palette.line, shape)
            .pointerInput(Unit) { detectTapGestures { } }.padding(start = 18.dp, end = 18.dp, top = 16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Title(when (screen) { Screen.Code -> "Gck Code"; Screen.Mods -> "Mods"; Screen.Settings -> "Ajustes"
                Screen.Quick -> "Partidas rápidas"; Screen.Ranking -> "Ranking"; Screen.Achievements -> "Conquistas" }, 38.sp)
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(Palette.raised)
                    .clickable(role = Role.Button, onClick = state::close).semantics { contentDescription = "Fechar" },
                Alignment.Center
            ) {
                Canvas(Modifier.size(16.dp)) {
                    drawLine(Palette.text, Offset.Zero, Offset(size.width, size.height), 2.5.dp.toPx(), StrokeCap.Round)
                    drawLine(Palette.text, Offset(size.width, 0f), Offset(0f, size.height), 2.5.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        when (screen) {
            Screen.Code -> CodeScreen(state)
            Screen.Mods -> ModsScreen(state)
            Screen.Settings -> SettingsScreen(state)
            Screen.Quick -> MatchesScreen(state)
            Screen.Ranking -> RankingScreen(state)
            Screen.Achievements -> AchievementsScreen(state)
        }
    }
}

/** Andamento e avisos ficam por cima de tudo, perto do polegar. */
@Composable
private fun Notices(state: LauncherState, modifier: Modifier) {
    val notice = state.notice
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        delay(if (notice.isError) 9000 else 5000)
        if (state.notice == notice) state.notice = null
    }
    AnimatedVisibility(state.working != null || notice != null, modifier, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        val shape = RoundedCornerShape(16.dp)
        val working = state.working
        val color = if (working == null && notice?.isError == true) Palette.danger else Palette.highlight
        Column(
            Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp).widthIn(max = 560.dp).fillMaxWidth().clip(shape).background(Palette.raised)
                .border(1.dp, color, shape).clickable(enabled = working == null) { state.notice = null }.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(10.dp)
        ) {
            if (working != null) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Text(working, Modifier.weight(1f))
                    Text("Cancelar", Modifier.clip(shape).clickable(role = Role.Button, onClick = state::cancel).padding(8.dp), color = Palette.highlight)
                }
                val bar = Modifier.fillMaxWidth().height(6.dp).clip(shape)
                if (state.progress > 0f) LinearProgressIndicator({ state.progress }, bar, Palette.highlight, Palette.bg)
                else LinearProgressIndicator(bar, Palette.highlight, Palette.bg)
            } else if (notice != null) Text(notice.text)
        }
    }
}
