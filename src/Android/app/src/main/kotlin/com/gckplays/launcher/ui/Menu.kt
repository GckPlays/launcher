package com.gckplays.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Menu com a arte do GCK, a mesma do Windows (Controls/MainMenu.cs). As medidas são as da arte, feita em 1920x1080.
 * Deitado, a composição é a do Windows; em pé, a logo fica em cima, a janela do espaço no meio e os botões embaixo,
 * perto do polegar.
 */
@Composable
fun Menu(look: Look, reduceMotion: Boolean, active: Boolean, onSound: (Sound) -> Unit, onChoose: (Screen) -> Unit) {
    val scene = remember { MenuScene(look) }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(reduceMotion, active) {
        if (reduceMotion) { scene.rest(); frame++; return@LaunchedEffect }
        if (!active) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last != 0L) scene.update(min((now - last) / 1e9, 0.05))
            last = now
            frame = now
        }
    }
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val insets = WindowInsets.safeDrawing
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val safe = Rect(insets.getLeft(density, direction).toFloat(), insets.getTop(density).toFloat(),
            constraints.maxWidth - insets.getRight(density, direction).toFloat(), constraints.maxHeight.toFloat())
        val layout = remember(constraints, safe) { MenuLayout(Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()), safe) }
        scene.fit(layout)
        val sound by rememberUpdatedState(onSound)
        Canvas(Modifier.fillMaxSize().pointerInput(layout) {
            detectTapGestures { if (scene.tap(layout, it)) sound(Sound.Bump) }
        }) {
            frame // lê o estado aqui para redesenhar sem recompor a tela
            with(scene) { draw(layout) }
        }
        for (button in CornerButton.entries) {
            val touch = remember { MutableInteractionSource() }
            val pressed by touch.collectIsPressedAsState()
            scene.cornerPressed[button.ordinal] = pressed
            val area = layout.areaOf(button)
            with(density) {
                Box(Modifier.absoluteOffset(area.left.toDp(), area.top.toDp()).size(area.width.toDp(), area.height.toDp())
                    .clickable(touch, null, enabled = active) { sound(Sound.Click); onChoose(button.screen) }
                    .semantics { contentDescription = button.label; role = Role.Button })
            }
        }
        for (button in MenuButton.entries) {
            val touch = remember { MutableInteractionSource() }
            val pressed by touch.collectIsPressedAsState()
            scene.pressed[button.ordinal] = pressed
            val area = layout.areaOf(button)
            with(density) {
                Box(Modifier.absoluteOffset(area.left.toDp(), area.top.toDp()).size(area.width.toDp(), area.height.toDp())
                    .clickable(touch, null, enabled = active) {
                        sound(Sound.Click)
                        scene.burst(button)
                        onChoose(button.screen)
                    }
                    .semantics { contentDescription = button.label; role = Role.Button })
            }
        }
    }
}

private enum class MenuButton(val screen: Screen, val label: String, val base: String, val icon: String, val at: Offset, val iconAt: Offset, val phase: Double) {
    Code(Screen.Code, "Gck Code", "btn_code_base", "icon_face", Offset(91f, 74f), Offset(32f, 31f), 0.0),
    Mods(Screen.Mods, "Mods", "btn_mods_base", "icon_crew", Offset(90f, 267f), Offset(26f, 24f), 1.1),
    Settings(Screen.Settings, "Ajustes", "btn_ajustes_base", "icon_gear", Offset(92f, 463f), Offset(13f, 16f), 2.2)
}

/** Botões presos à borda direita, por cima da janela do espaço. A posição é a da arte de 1920x1080, com a tela deitada. */
private enum class CornerButton(val screen: Screen, val label: String, val art: String, val at: Offset, val size: Size, val phase: Double) {
    Quick(Screen.Quick, "Partidas rápidas", "btn_quick", Offset(1320f, 30f), Size(579f, 165f), 3.1),
    Ranking(Screen.Ranking, "Ranking", "icon_ranking", Offset(1426f, 869f), Size(256f, 210f), 0.7),
    Achievements(Screen.Achievements, "Conquistas", "icon_medal", Offset(1697f, 802f), Size(212f, 272f), 1.9)
}

/** Onde cada peça fica, em pixels da tela. */
private class MenuLayout(val screen: Size, safe: Rect) {
    val logo: Rect
    val panel: Rect
    val tablet: Offset
    val tabletScale: Float
    /** Largura da janela do espaço em medidas da arte. Ela sempre sai pela borda direita. */
    val spaceWidth: Float
    private val corner: Map<CornerButton, Rect>

    init {
        if (screen.width > screen.height) {
            val scale = min(screen.height / 1080f, screen.width / 1280f)
            val top = (screen.height - 1080 * scale) / 2
            fun x(value: Float) = safe.left + value * scale
            fun y(value: Float) = top + value * scale
            logo = Rect(Offset(x(46f), y(40f)), Size(711f, 329f) * scale)
            panel = Rect(Offset(x(7f), y(348f)), Size(714f, 723f) * scale)
            tablet = Offset(x(732f), y(37f))
            tabletScale = scale
            // Em telas quase quadradas o botão encolhe para não cobrir a logo.
            val quick = min(scale, (safe.right - 21 * scale - x(790f)) / 579f)
            corner = CornerButton.entries.associateWith { button ->
                val size = button.size * (if (button == CornerButton.Quick) quick else scale)
                Rect(Offset(safe.right - (1920f - button.at.x - button.size.width) * scale - size.width, y(button.at.y)), size)
            }
        } else {
            val scale = min(screen.width / 1080f, screen.height / 1900f)
            val center = screen.width / 2
            val logoSize = Size(711f, 329f) * (scale * 1.3f)
            val panelSize = Size(714f, 723f) * (scale * 1.2f)
            logo = Rect(Offset(center - logoSize.width / 2, safe.top + 40 * scale), logoSize)
            panel = Rect(Offset(center - panelSize.width / 2, screen.height - panelSize.height - 70 * scale), panelSize)
            val top = logo.bottom - 20 * scale
            tabletScale = (panel.top + 70 * scale - top) / TABLET.height
            tablet = Offset(24 * scale, top)
            // Em pé não há canto livre embaixo: os ícones ficam logo acima dos botões.
            val edge = safe.right - 22 * scale
            val base = panel.top - 6 * scale
            val medal = CornerButton.Achievements.size * (scale * 0.85f)
            val podium = CornerButton.Ranking.size * (scale * 0.85f)
            corner = mapOf(
                CornerButton.Quick to (CornerButton.Quick.size * (scale * 0.85f)).let { Rect(Offset(edge - it.width, top + 55 * tabletScale), it) },
                CornerButton.Achievements to Rect(Offset(edge - medal.width, base - medal.height), medal),
                CornerButton.Ranking to Rect(Offset(edge - medal.width - 20 * scale - podium.width, base - podium.height), podium)
            )
        }
        spaceWidth = max(900f, (screen.width - tablet.x) / tabletScale - SPACE.x + 90)
    }

    fun areaOf(button: MenuButton): Rect {
        val scale = panel.width / 714f
        return Rect(panel.topLeft + button.at * scale, Size(538f, 211f) * scale)
    }

    fun areaOf(button: CornerButton) = corner.getValue(button)

    companion object {
        val TABLET = Size(1188f, 997f)
        val SPACE = Offset(64f, 89f)
        const val SPACE_HEIGHT = 850f
        const val CAP = 748
    }
}

private class Crew(var art: String, var x: Double, var y: Double, val depth: Double) {
    var angle = 0.0
    var vx = 0.0; var vy = 0.0; var spin = 0.0
    var baseVx = 0.0; var baseVy = 0.0; var baseSpin = 0.0
    val phase = Random.nextDouble() * 6.3
    /** O vermelho foi desenhado mais perto da câmera que os outros. */
    val size get() = (if (art == "red") 1.0 else 1.5) * (0.28 + 0.72 * depth)
    val radius get() = 125 * size * (if (art == "red") 1.0 else 0.7)
    /** Quem está longe fica mais escuro, em vez de transparente, para as estrelas não aparecerem através dele. */
    val shade = (0.2 + 0.55 * depth).toFloat().let { light ->
        ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(light, 0f, 0f, 0f, 0f, 0f, light, 0f, 0f, 0f, 0f, 0f, light, 0f, 21 * (1 - light), 0f, 0f, 0f, 1f, 0f)))
    }

    fun launch(direction: Int) {
        baseVx = direction * (30 + 58 * depth) * (0.8 + Random.nextDouble() * 0.5)
        baseVy = (Random.nextDouble() - 0.5) * 30
        baseSpin = (if (Random.nextBoolean()) 1 else -1) * (14 + Random.nextDouble() * 24)
        vx = baseVx; vy = baseVy; spin = baseSpin
    }
}

private class Star(val x: Double, val y: Double, val depth: Double, val speed: Double, val phase: Double)
private class Spark(var x: Double, var y: Double, var vx: Double, var vy: Double, val size: Double, val spin: Double, val life: Double, val color: Color) { var age = 0.0 }

private class MenuScene(private val look: Look) {
    val pressed = BooleanArray(MenuButton.entries.size)
    private val heat = DoubleArray(MenuButton.entries.size)
    val cornerPressed = BooleanArray(CornerButton.entries.size)
    private val cornerHeat = DoubleArray(CornerButton.entries.size)
    private var gear = 0.0
    private var time = 0.0
    private var cameraX = 0.0
    private var cameraY = 0.0
    private var still = false
    private var width = 1100.0
    private val stars = List(70) { Star(Random.nextDouble(), Random.nextDouble(), 0.15 + Random.nextDouble() * 0.85, 0.6 + Random.nextDouble() * 2, Random.nextDouble() * 6.3) }
    private val crew = listOf(
        Crew("lime", 150.0, 480.0, 0.36), Crew("red", 900.0, 230.0, 0.32), Crew("orange", 1250.0, 420.0, 0.45), Crew("cyan", 371.0, 650.0, 0.5),
        Crew("orange", 361.0, 268.0, 0.55), Crew("lime", 963.0, 677.0, 0.7), Crew("red", 661.0, 475.0, 1.0)
    ).sortedBy { it.depth }.onEach { it.launch(if (Random.nextBoolean()) 1 else -1) }
    private val sparks = mutableListOf<Spark>()
    private var bump = 0.0
    private var cometLife = 0.0
    private var cometWait = 4.0
    private var comet = Offset.Zero

    fun fit(layout: MenuLayout) { width = layout.spaceWidth.toDouble() }

    fun rest() {
        still = true
        cameraX = 0.0; cameraY = 0.0
        cometLife = 0.0; bump = 0.0
        sparks.clear()
    }

    fun update(dt: Double) {
        still = false
        time += dt
        cameraX = (sin(time * 0.34) * 0.75 + sin(time * 0.13 + 1.7) * 0.45) * 0.8
        cameraY = (cos(time * 0.27) * 0.65 + sin(time * 0.17 + 0.6) * 0.4) * 0.8
        bump = max(0.0, bump - dt * 1.4)
        for (i in heat.indices) heat[i] += ((if (pressed[i]) 1 else 0) - heat[i]) * (1 - exp(-dt * 14))
        for (i in cornerHeat.indices) cornerHeat[i] += ((if (cornerPressed[i]) 1 else 0) - cornerHeat[i]) * (1 - exp(-dt * 14))
        gear += (16 + 240 * heat[MenuButton.Settings.ordinal]) * dt
        val settle = 1 - exp(-dt * 0.7)
        for (c in crew) {
            // Depois de um empurrão, volta aos poucos para a deriva normal.
            c.vx += (c.baseVx - c.vx) * settle
            c.vy += (c.baseVy - c.vy) * settle
            c.spin += (c.baseSpin - c.spin) * settle
            c.x += c.vx * dt; c.y += c.vy * dt; c.angle += c.spin * dt
            val margin = c.radius + 40
            if (c.x < -margin || c.x > width + margin || c.y < -margin || c.y > MenuLayout.SPACE_HEIGHT + margin) {
                val way = if (Random.nextBoolean()) 1 else -1
                c.art = listOf("red", "orange", "cyan", "lime").random()
                c.launch(way)
                c.x = if (way > 0) -c.radius - 30 else width + c.radius + 30
                c.y = MenuLayout.SPACE_HEIGHT * (0.12 + Random.nextDouble() * 0.76)
            }
        }
        if (cometLife > 0) {
            cometLife -= dt
            comet += Offset((980 * dt).toFloat(), (436 * dt).toFloat())
        } else {
            cometWait -= dt
            if (cometWait <= 0) {
                cometWait = 5 + Random.nextDouble() * 7
                cometLife = 0.9
                comet = Offset((Random.nextDouble() * width * 0.7).toFloat(), Random.nextFloat() * MenuLayout.SPACE_HEIGHT * 0.45f)
            }
        }
        for (s in sparks) { s.age += dt; s.vy += 900 * dt; s.x += s.vx * dt; s.y += s.vy * dt }
        sparks.removeAll { it.age >= it.life }
    }

    /** Faíscas nas medidas do painel. */
    fun burst(button: MenuButton) {
        if (still) return
        repeat(26) {
            val angle = Random.nextDouble() * PI * 2
            val speed = 180 + Random.nextDouble() * 420
            sparks += Spark(button.at.x + 269 + cos(angle) * 226, button.at.y + 105 + sin(angle) * 84, cos(angle) * speed, sin(angle) * speed - 160,
                6 + Random.nextDouble() * 12, (Random.nextDouble() - 0.5) * 720, 0.45 + Random.nextDouble() * 0.4,
                listOf(Color(0xFF31ECCF), Color(0xFFE9FFFA), Color(0xFF9CA0E0), Color(0xFF12A58C)).random())
        }
    }

    /** Toque na logo ou em um tripulante. */
    fun tap(layout: MenuLayout, at: Offset): Boolean {
        if (still) return false
        if (layout.logo.contains(at)) { bump = 1.0; return true }
        val point = (at - layout.tablet) / layout.tabletScale - MenuLayout.SPACE
        val hit = crew.lastOrNull { hypot(it.x - point.x, it.y - point.y) < it.radius } ?: return false
        val dx = hit.x - point.x
        val dy = hit.y - point.y
        val length = max(1.0, hypot(dx, dy))
        val force = 430 * (0.5 + hit.depth / 2)
        hit.vx = dx / length * force; hit.vy = dy / length * force
        hit.spin = (if (dx >= 0) 1 else -1) * (260 + Random.nextDouble() * 220)
        return true
    }

    /** As camadas da frente andam mais que as do fundo e as sombras escorregam junto, como no Windows. */
    fun DrawScope.draw(layout: MenuLayout) {
        val wall = look.art("bg")
        val unit = layout.panel.width / 714f
        val fill = max((size.width + 60 * unit) / wall.width, (size.height + 60 * unit) / wall.height)
        val wallSize = Size(wall.width * fill, wall.height * fill)
        picture(wall, Rect(Offset((size.width - wallSize.width) / 2 + cameraX.toFloat() * 13 * unit, (size.height - wallSize.height) / 2 + cameraY.toFloat() * 9 * unit), wallSize))

        withTransform({
            translate(layout.tablet.x - cameraX.toFloat() * 9 * unit, layout.tablet.y - cameraY.toFloat() * 7 * unit)
            scale(layout.tabletScale, layout.tabletScale, Offset.Zero)
        }) { drawTablet(layout.spaceWidth) }

        withTransform({
            translate(layout.panel.left - cameraX.toFloat() * 16 * unit, layout.panel.top - cameraY.toFloat() * 12 * unit)
            scale(unit, unit, Offset.Zero)
        }) { drawPanel() }
        for (button in CornerButton.entries) drawCorner(button, layout.areaOf(button), unit)

        val logo = look.art("logo_texto")
        val logoUnit = layout.logo.width / logo.width
        val shake = sin(bump * 22) * 8 * bump * bump
        val squash = (1 - 0.14 * bump * abs(cos(bump * 9)) + if (still) 0.0 else sin(time * 1.6) * 0.012).toFloat()
        val drop = if (still) 0.0 else (1 - min(1.0, time / 0.7)).let { it * it * it } * -520
        withTransform({
            translate(layout.logo.left - cameraX.toFloat() * 15 * unit, layout.logo.top + ((if (still) 0.0 else sin(time * 1.1) * 7) - cameraY * 11 + drop).toFloat() * unit)
            scale(logoUnit, logoUnit, Offset.Zero)
            rotate((shake + if (still) 0.0 else sin(time * 0.7) * 1.1).toFloat(), Offset(logo.width / 2f, logo.height / 2f))
            scale(squash, squash, Offset(logo.width / 2f, logo.height / 2f))
        }) {
            shadow("shadow_logo", 14 + cameraX * 18, 28 + cameraY * 14, 0.62f)
            drawImage(logo)
        }
    }

    private fun DrawScope.drawTablet(spaceWidth: Float) {
        val art = look.art("tablet")
        val shade = look.art("shadow_tablet")
        val cap = MenuLayout.CAP
        val end = (MenuLayout.SPACE.x + spaceWidth - cap).roundToInt().coerceAtLeast(art.width - cap)
        // Só a metade direita estica, para os cantos da moldura não deformarem.
        val shadeCap = (cap + 60) / 4
        val sx = (-68 + cameraX * 8).roundToInt()
        val sy = (-40 + cameraY * 7).roundToInt()
        drawImage(shade, IntOffset.Zero, IntSize(shadeCap, shade.height), IntOffset(sx, sy), IntSize(shadeCap * 4, shade.height * 4), 0.62f)
        drawImage(shade, IntOffset(shadeCap, 0), IntSize(shade.width - shadeCap, shade.height), IntOffset(sx + shadeCap * 4, sy), IntSize(end, shade.height * 4), 0.62f)

        clipRect(MenuLayout.SPACE.x, MenuLayout.SPACE.y, MenuLayout.SPACE.x + spaceWidth, MenuLayout.SPACE.y + MenuLayout.SPACE_HEIGHT) {
            withTransform({ translate(MenuLayout.SPACE.x, MenuLayout.SPACE.y) }) { drawSpace(spaceWidth) }
        }
        drawImage(art, IntOffset.Zero, IntSize(cap, art.height), IntOffset.Zero, IntSize(cap, art.height))
        drawImage(art, IntOffset(cap, 0), IntSize(art.width - cap, art.height), IntOffset(cap, 0), IntSize(end, art.height))
    }

    private fun DrawScope.drawSpace(spaceWidth: Float) {
        val space = look.art("space")
        drawRect(Color(0xFF000012), size = Size(spaceWidth, MenuLayout.SPACE_HEIGHT))
        picture(space, Rect(Offset((-30 - cameraX * 10).toFloat(), (-35 - cameraY * 8).toFloat()), Size(max(space.width.toFloat(), spaceWidth + 60), space.height.toFloat())))
        val run = spaceWidth + 40.0
        for (s in stars) {
            val x = (s.x * run - time * 5 * s.depth).mod(run) - 20 - cameraX * 26 * s.depth
            val y = s.y * MenuLayout.SPACE_HEIGHT - cameraY * 18 * s.depth
            drawCircle(Color.White, (0.8 + s.depth * 1.7).toFloat(), Offset(x.toFloat(), y.toFloat()),
                (0.18 + 0.6 * s.depth * (0.5 + 0.5 * sin(time * s.speed + s.phase))).toFloat())
        }
        if (cometLife > 0) {
            val alpha = sin(PI * (cometLife / 0.9).coerceIn(0.0, 1.0)).toFloat() * 0.85f
            val tail = comet - Offset(174f, 77f)
            drawLine(Brush.linearGradient(listOf(Color.Transparent, Color.White), tail, comet), tail, comet, 3f, alpha = alpha.coerceIn(0f, 1f))
        }
        for (c in crew) {
            val art = look.art(c.art)
            val x = (c.x - cameraX * 55 * c.depth).toFloat()
            val y = (c.y + (if (still) 0.0 else sin(time * 0.8 + c.phase) * 9) - cameraY * 38 * c.depth).toFloat()
            withTransform({
                translate(x, y)
                rotate(c.angle.toFloat(), Offset.Zero)
                scale(c.size.toFloat(), c.size.toFloat(), Offset.Zero)
            }) { drawImage(art, Offset(-art.width / 2f, -art.height / 2f), colorFilter = c.shade) }
        }
    }

    private fun DrawScope.drawPanel() {
        shadow("shadow_panel", 12 + cameraX * 13, 24 + cameraY * 10, 0.62f)
        drawImage(look.art("panel"))
        for (button in MenuButton.entries) {
            val hot = heat[button.ordinal].toFloat()
            val base = look.art(button.base)
            withTransform({
                translate(button.at.x, button.at.y + if (still) 0f else (sin(time * 1.3 + button.phase) * 2.6).toFloat())
                scale(1 - 0.05f * hot, 1 - 0.1f * hot, Offset(base.width / 2f, base.height / 2f))
            }) {
                shadow("shadow_button", 4.0, 7.0, 0.7f, Size(base.width + 120f, base.height + 120f))
                drawImage(base)
                drawIcon(button, hot)
                if (hot > 0.01f) drawImage(base, colorFilter = ColorFilter.tint(Color.White), alpha = 0.18f * hot)
            }
        }
        for (s in sparks) {
            val side = (s.size * (1 - s.age / s.life)).toFloat()
            val at = Offset(s.x.toFloat(), s.y.toFloat())
            withTransform({ rotate((s.spin * s.age).toFloat(), at) }) { drawRect(s.color, at - Offset(side / 2, side / 2), Size(side, side)) }
        }
    }

    private fun DrawScope.drawCorner(button: CornerButton, area: Rect, unit: Float) {
        val art = look.art(button.art)
        val hot = cornerHeat[button.ordinal].toFloat()
        val center = Offset(art.width / 2f, art.height / 2f)
        val size = area.width / art.width
        withTransform({
            translate(area.left - cameraX.toFloat() * 16 * unit, area.top - cameraY.toFloat() * 12 * unit)
            scale(size, size, Offset.Zero)
            if (!still) when (button) {
                CornerButton.Quick -> translate(0f, (sin(time * 1.3 + button.phase) * 2.6).toFloat())
                CornerButton.Ranking -> translate(0f, -(3 + 15 * hot) * abs(sin(time * (if (hot > 0.5f) 7 else 2) + button.phase)).toFloat())
                CornerButton.Achievements -> rotate((sin(time * 1.6) * 5 + sin(time * 11) * 11 * hot).toFloat(), center)
            }
            scale(1 - 0.06f * hot, 1 - 0.1f * hot, center)
        }) {
            if (button == CornerButton.Quick) shadow("shadow_button", 4.0, 7.0, 0.7f, Size(art.width + 120f, art.height + 120f))
            drawImage(art)
            if (hot > 0.01f) drawImage(art, colorFilter = ColorFilter.tint(Color.White), alpha = 0.18f * hot)
        }
    }

    private fun DrawScope.drawIcon(button: MenuButton, hot: Float) {
        val icon = look.art(button.icon)
        val center = Offset(icon.width / 2f, icon.height / 2f)
        withTransform({
            translate(button.iconAt.x, button.iconAt.y)
            if (!still) when (button) {
                MenuButton.Settings -> rotate(gear.toFloat(), center)
                MenuButton.Code -> rotate((sin(time * 1.6) * 5 + sin(time * 11) * 11 * hot).toFloat(), center)
                MenuButton.Mods -> translate(0f, -(3 + 15 * hot) * abs(sin(time * (if (hot > 0.5f) 7 else 2))).toFloat())
            }
        }) { drawImage(icon) }
    }

    /** As sombras já vêm borradas e com um quarto do tamanho, com 60 de margem em volta da peça. */
    private fun DrawScope.shadow(name: String, x: Double, y: Double, alpha: Float, area: Size? = null) {
        val art = look.art(name)
        val size = area ?: Size(art.width * 4f, art.height * 4f)
        picture(art, Rect(Offset(x.toFloat() - 60, y.toFloat() - 60), size), alpha)
    }

    private fun DrawScope.picture(art: ImageBitmap, area: Rect, alpha: Float = 1f) =
        drawImage(art, IntOffset.Zero, IntSize(art.width, art.height), IntOffset(area.left.roundToInt(), area.top.roundToInt()),
            IntSize(area.width.roundToInt(), area.height.roundToInt()), alpha)
}
