package com.gckplays.launcher.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gckplays.launcher.core.PlatformSupport

/** Paleta verde das janelas, a mesma de Theme.xaml no Windows. */
object Palette {
    val bg = Color(0xFF091512)
    val surface = Color(0xFF12251F)
    val raised = Color(0xFF1C3A30)
    val line = Color(0xFF2B5445)
    val text = Color(0xFFEFFBF6)
    val muted = Color(0xFF9FC4B5)
    val highlight = Color(0xFF4BE0A8)
    val success = Color(0xFF6BEFA9)
    val warning = Color(0xFFFFD479)
    val danger = Color(0xFFFF8F9B)
    val accent = Brush.linearGradient(listOf(Color(0xFF0B8A55), Color(0xFF0A7C78)))
    val hero = Brush.linearGradient(0f to Color(0xFF0F7A50), 0.65f to Color(0xFF0B5C58), 1f to Color(0xFF0A3A42))
}

val LocalLook = staticCompositionLocalOf<Look> { error("Look não informado") }

@Composable
fun GckTheme(look: Look, content: @Composable () -> Unit) {
    val body = TextStyle(fontFamily = look.text, fontSize = 15.sp, lineHeight = 20.sp, color = Palette.text)
    MaterialTheme(
        colorScheme = darkColorScheme(primary = Palette.highlight, onPrimary = Palette.bg, background = Palette.bg, surface = Palette.surface,
            onSurface = Palette.text, onBackground = Palette.text, onSurfaceVariant = Palette.muted, surfaceVariant = Palette.raised, outline = Palette.line),
        typography = Typography(bodyLarge = body, bodyMedium = body, bodySmall = body.copy(fontSize = 13.sp, lineHeight = 17.sp))
    ) { CompositionLocalProvider(LocalLook provides look, content = content) }
}

@Composable
fun Title(text: String, size: TextUnit = 28.sp) =
    Text(text, Modifier.semantics { heading() }, fontFamily = LocalLook.current.title, fontSize = size, lineHeight = size, color = Palette.text)

@Composable
fun Name(text: String) = Text(text, fontSize = 18.sp, lineHeight = 23.sp, color = Palette.text)

@Composable
fun Quiet(text: String, modifier: Modifier = Modifier, color: Color = Palette.muted) = Text(text, modifier, fontSize = 14.sp, lineHeight = 19.sp, color = color)

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.surface).border(1.dp, Palette.line, RoundedCornerShape(16.dp)).padding(18.dp),
        Arrangement.spacedBy(8.dp), content = content)

@Composable
fun Chip(text: String, color: Color = Palette.text) =
    Text(text, Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x22FFFFFF)).padding(horizontal = 9.dp, vertical = 4.dp), fontSize = 13.sp, lineHeight = 17.sp, color = color)

@Composable
fun SupportChip(support: PlatformSupport) = when (support) {
    PlatformSupport.Tested -> Chip("Testado no Android", Palette.success)
    PlatformSupport.NotTested -> Chip("Não testado no Android", Palette.warning)
    PlatformSupport.NotSupported -> Chip("Só no Windows", Palette.danger)
}

@Composable
fun Action(text: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val fill by animateColorAsState(if (pressed) Palette.line else Palette.raised)
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.scale(if (pressed) 0.97f else 1f).alpha(if (enabled) 1f else 0.45f).clip(shape)
            .then(if (primary) Modifier.background(Palette.accent) else Modifier.background(fill))
            .clickable(touch, null, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 12.dp),
        Alignment.Center
    ) { Text(text, textAlign = TextAlign.Center, color = if (danger) Palette.danger else Palette.text) }
}

@Composable
fun Tab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.clip(shape).then(if (selected) Modifier.background(Palette.accent) else Modifier.background(Palette.surface).border(1.dp, Palette.line, shape))
            .clickable(role = Role.Tab, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        Alignment.Center
    ) { Text(text, color = if (selected) Palette.text else Palette.muted) }
}

@Composable
fun Field(value: String, hint: String, label: String, modifier: Modifier = Modifier, size: TextUnit = 16.sp, options: KeyboardOptions = KeyboardOptions.Default, onDone: () -> Unit = {}, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, modifier.fillMaxWidth().semantics { contentDescription = label }, singleLine = true,
        textStyle = TextStyle(fontFamily = LocalLook.current.text, fontSize = size), placeholder = { Text(hint, fontSize = size, color = Palette.muted) },
        shape = RoundedCornerShape(12.dp), keyboardOptions = options, keyboardActions = KeyboardActions(onAny = { onDone() }),
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Palette.bg, unfocusedContainerColor = Palette.bg, focusedBorderColor = Palette.highlight,
            unfocusedBorderColor = Palette.line, cursorColor = Palette.highlight, focusedTextColor = Palette.text, unfocusedTextColor = Palette.text))

@Composable
fun Toggle(text: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!on) }.heightIn(min = 48.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        Switch(on, null)
    }
