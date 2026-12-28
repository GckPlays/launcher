package com.gckplays.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ApplicationProvider
import com.gckplays.launcher.core.BlobStore
import com.gckplays.launcher.core.Library
import com.gckplays.launcher.ui.Device
import com.gckplays.launcher.ui.LauncherApp
import com.gckplays.launcher.ui.LauncherState
import com.gckplays.launcher.ui.ModToPlay
import com.gckplays.launcher.ui.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowMediaPlayer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Toca nos botões de verdade e responde no lugar do seletor de arquivos do Android. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [26, 35], qualifiers = "w800dp-h1100dp")
class PickFilesTest {
    /** Antes de a tela abrir: o simulador não toca áudio, e com o menu animado a tela nunca fica parada. */
    @get:Rule(order = 0) val quiet = object : ExternalResource() {
        override fun before() {
            ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(60_000, 0) }
            Library(app.filesDir, BlobStore(app.filesDir.resolve("mods"))).run { saveSettings(loadSettings().copy(reduceMotion = true)) }
        }
    }
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var state: LauncherState
    private var played: List<ModToPlay>? = null

    private fun dll(version: String): ByteArray = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        .putShort(0, 0x5A4D).putInt(0x3C, 0x80).putInt(0x80, 0x4550).putShort(0x98, 0x10B).putInt(0x98 + 92, 16).putInt(0x98 + 96 + 14 * 8, 0x2008).array() +
        "ProductVersion\u0000\u0000$version\u0000".toByteArray(Charsets.UTF_16LE)

    @Before fun prepare() {
        val real = AndroidDevice(app)
        val device = object : Device by real {
            override val canPlay = true
            override fun versionOf(packageName: String) = "2026.9.29"
            override fun launcherMod() = null
            override fun playWithMods(mods: List<ModToPlay>, calm: Boolean) { played = mods }
        }
        compose.runOnUiThread {
            compose.activity.run {
                state = LauncherState(app.filesDir, "http://127.0.0.1:1", "", device, lifecycleScope)
                setContent { LauncherApp(state, loadLook(app.assets)) }
            }
        }
    }

    private fun pick(vararg files: Pair<String, ByteArray?>) {
        compose.onNode(hasText("Escolher arquivos")).performScrollTo().performClick()
        val asked = shadowOf(compose.activity).nextStartedActivityForResult.intent
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, asked.action)
        assertTrue(asked.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        val uris = files.map { (name, body) ->
            Uri.parse("content://arquivos/${Uri.encode(name)}").also { uri ->
                shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { body?.inputStream() ?: throw SecurityException("negado") }
            }
        }
        val answer = Intent().apply {
            clipData = android.content.ClipData.newRawUri("", uris.first()).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
        }
        compose.runOnUiThread { shadowOf(compose.activity).receiveResult(asked, Activity.RESULT_OK, answer) }
        waitFor { state.working == null }
    }

    /** O simulador só entrega o que volta dos outros threads quando alguém pede. */
    private fun waitFor(done: () -> Boolean) = compose.waitUntil(10_000) { shadowOf(Looper.getMainLooper()).idle(); done() }

    private fun shoot(name: String) {
        compose.waitForIdle()
        val folder = System.getProperty("gck.shots") ?: return
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            File("$folder/$name-${Build.VERSION.SDK_INT}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun criaPerfilComArquivosDoCelularEJoga() {
        compose.runOnUiThread { state.open(Screen.Mods); state.showSaved = true }
        compose.onNode(hasText("Novo perfil")).performClick()

        // Um arquivo ruim e um negado não impedem os bons.
        pick("Meu mod.dll" to dll("1.2.0"), "Outro.dll" to dll("3.0"), "foto.dll" to "x".toByteArray(), "negado.dll" to null)
        assertEquals(listOf("Meu mod 1.2.0", "Outro 3.0"), state.draft!!.items.map { it.label })
        assertTrue(state.notice!!.isError && "foto.dll" in state.notice!!.text && "negado.dll" in state.notice!!.text)
        compose.runOnUiThread { state.notice = null }
        compose.onNode(hasText("Meu mod 1.2.0")).performScrollTo().assertIsDisplayed()
        shoot("arquivos")

        compose.onNode(hasContentDescription("Nome do perfil")).performTextReplacement("Gravação")
        compose.onNode(hasText("Salvar perfil")).performScrollTo().performClick()
        waitFor { state.working == null && state.draft == null }
        assertEquals("Gravação", state.saved.single().manifest.name)
        compose.runOnUiThread { state.notice = null }
        shoot("perfil-com-arquivos")

        compose.onNode(hasText("Jogar (teste)")).performScrollTo().performClick()
        waitFor { played != null }
        assertEquals(listOf("Meu mod.dll", "Outro.dll"), played!!.map { it.name })
        assertTrue(dll("1.2.0").contentEquals(played!!.first().file.readBytes()))
    }

    @Test fun cancelarApagaACopia() {
        compose.runOnUiThread { state.open(Screen.Mods); state.showSaved = true; state.edit(null) }
        pick("Mod.dll" to dll("1.0"))
        val mods = app.filesDir.resolve("mods")
        assertEquals(1, mods.list()!!.size)
        assertEquals("Mod", state.draft!!.name)
        compose.onNode(hasText("Cancelar")).performScrollTo().performClick()
        assertNull(state.draft)
        waitFor { mods.list()!!.isEmpty() }
    }

    @Test fun nomeVemDoAppDeArquivos() {
        val uri = Uri.parse("content://sem-dono/documento%3A12")
        assertEquals("documento:12", AndroidDevice(app).pickedName(uri.toString()))
        val denied = Uri.parse("content://sem-dono/negado")
        shadowOf(app.contentResolver).registerInputStreamSupplier(denied) { throw SecurityException("negado") }
        try { AndroidDevice(app).openPicked(denied.toString()); throw AssertionError("Abriu") } catch (_: IOException) {}
    }
}
