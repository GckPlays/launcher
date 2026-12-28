package com.gckplays.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gckplays.launcher.core.RankingEntry
import com.gckplays.launcher.core.SharedMatch

/** Conteúdo buscado no servidor a cada vez que a tela abre. */
class Online<T>(val value: T? = null, val error: String? = null)

@Composable
private fun <T> Loaded(data: Online<T>, label: String, retry: () -> Unit, content: @Composable (T) -> Unit) {
    when {
        data.error != null -> Panel { Quiet(data.error); Action("Tentar de novo", primary = true, onClick = retry) }
        data.value == null -> Column(Modifier.padding(8.dp), Arrangement.spacedBy(12.dp)) {
            Quiet("$label Se o servidor estava dormindo, leva cerca de um minuto.")
            LinearProgressIndicator(Modifier.fillMaxWidth(), Palette.highlight, Palette.raised)
        }
        else -> content(data.value)
    }
}

@Composable
fun RankingScreen(state: LauncherState) = Scrolling {
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        for ((period, label) in listOf("day" to "Hoje", "week" to "Esta semana", "all" to "Todos os tempos")) Tab(label, state.period == period) { state.loadRanking(period) }
    }
    Loaded(state.ranking, "Carregando o ranking.", { state.loadRanking(state.period) }) { ranking ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (ranking.entries.isEmpty()) Quiet("Ninguém marcou tempo neste período ainda. Para aparecer aqui, jogue uma vez pelo launcher: o nome vem do Among Us.")
            ranking.entries.forEach { RankingRow(it) }
            ranking.you?.takeIf { it.position > 10 }?.let { RankingRow(it) }
        }
    }
}

@Composable
private fun RankingRow(entry: RankingEntry) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (entry.isYou) Palette.raised else Palette.surface)
            .border(1.dp, if (entry.isYou) Palette.highlight else Palette.line, shape).padding(horizontal = 14.dp, vertical = 9.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically
    ) {
        val color = when (entry.position) { 1 -> Color(0xFFFFD34D); 2 -> Color(0xFFC3C9DC); 3 -> Color(0xFFE08A5A); else -> Palette.muted }
        Text("${entry.position}º", Modifier.width(48.dp), color = color)
        Text(if (entry.isYou) "${entry.name} (você)" else entry.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(duration(entry.seconds))
    }
}

private fun duration(seconds: Long) = when {
    seconds < 60 -> "menos de 1 min"
    seconds < 3600 -> "${seconds / 60} min"
    else -> "${seconds / 3600} h ${(seconds % 3600 / 60).toString().padStart(2, '0')} min"
}

@Composable
fun AchievementsScreen(state: LauncherState) = Scrolling {
    Loaded(state.achievements, "Carregando as conquistas.", state::loadAchievements) { list ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Quiet("${list.count { it.unlockedAt != null }} de ${list.size} desbloqueada${if (list.size == 1) "" else "s"}")
            for (item in list) Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(LocalLook.current.art("icon_medal"), null, Modifier.size(72.dp), alpha = if (item.unlockedAt == null) 0.25f else 1f)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                        Name(item.name)
                        Quiet(item.description)
                        // O servidor manda "2026-12-25T..." e aqui só interessa o dia.
                        Quiet(item.unlockedAt?.let { "Desbloqueada em ${it.substring(8, 10)}/${it.substring(5, 7)}/${it.substring(0, 4)}" } ?: "Bloqueada",
                            color = if (item.unlockedAt == null) Palette.muted else Palette.highlight)
                    }
                }
            }
        }
    }
}

@Composable
fun MatchesScreen(state: LauncherState) = Scrolling {
    val asking = state.asking
    if (asking != null) { Question(asking, state); return@Scrolling }
    Quiet("Salas abertas agora por quem joga com o GCK Launcher. O launcher baixa os mods da sala e abre o jogo já dentro dela.")
    Loaded(state.matches, "Procurando partidas.", state::loadMatches) { list ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (list.isEmpty()) Quiet("Nenhuma partida divulgada agora. Para divulgar a sua, abra as configurações do Among Us dentro da sala e toque em Gck Launcher.")
            for (match in list) Panel {
                Name(match.title)
                Quiet(listOfNotNull("Código ${match.code}", "${match.players}/${match.maxPlayers} pessoas", match.region, match.platform, match.gameVersion).filter { it.isNotBlank() }.joinToString("  •  "))
                Quiet(if (match.mods.isEmpty()) "Sem mods" else "Mods: " + match.mods.joinToString { it.label }, color = Palette.text)
                Action(if (match.isFull) "Cheia" else "Entrar", Modifier.fillMaxWidth(), primary = true, enabled = !match.isFull && state.working == null) { state.ask(match) }
            }
            Action("Atualizar", Modifier.fillMaxWidth(), onClick = state::loadMatches)
        }
    }
}

@Composable
private fun Question(match: SharedMatch, state: LauncherState) = Panel {
    Title("Entrar na partida")
    Quiet("${match.title}  •  ${match.code}")
    val blocker = if (state.canPlay) match.blocker() else "Este aparelho não abre os mods: é preciso um celular de 64 bits."
    if (blocker != null) Text(blocker, color = Palette.warning)
    else {
        var withOptional by remember(match.id) { mutableStateOf(false) }
        val needed = if (withOptional) match.required + match.optional else match.required
        Text(when {
            needed.isEmpty() -> "Essa sala não exige mods."
            match.findPack(state.saved, withOptional) != null -> "Você já tem tudo o que essa sala usa."
            else -> "Para entrar será necessário instalar alguns mods: ${needed.joinToString { it.name }}"
        })
        if (match.optional.isNotEmpty()) Row(
            Modifier.fillMaxWidth().toggleable(withOptional, role = Role.Checkbox) { withOptional = it }.padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically
        ) {
            Checkbox(withOptional, null, colors = CheckboxDefaults.colors(checkedColor = Palette.highlight, uncheckedColor = Palette.muted, checkmarkColor = Palette.surface))
            Text("Instalar também os opcionais: ${match.optional.joinToString { it.name }}", Modifier.weight(1f))
        }
        Name("Prosseguir?")
        Action("Prosseguir", Modifier.fillMaxWidth(), primary = true, enabled = state.working == null) { state.join(match.id, withOptional) }
    }
    Action("Voltar", Modifier.fillMaxWidth()) { state.ask(null) }
}
