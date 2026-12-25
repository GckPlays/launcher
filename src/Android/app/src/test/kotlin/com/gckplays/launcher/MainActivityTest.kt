package com.gckplays.launcher

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Environment
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.gckplays.launcher.core.BlobStore
import com.gckplays.launcher.core.Library
import com.gckplays.launcher.core.Updater
import com.gckplays.launcher.ui.LauncherApp
import com.gckplays.launcher.ui.LauncherState
import com.gckplays.launcher.ui.ModToPlay
import com.gckplays.launcher.ui.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowMediaPlayer
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/** Abre o app de verdade, com os assets do APK, sem internet. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [26, 35])
class MainActivityTest {
    @Before fun prepare() {
        // O FileProvider guarda as pastas do primeiro teste, e cada teste tem as suas.
        FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null).let { (it as MutableMap<*, *>).clear() }
        // O simulador não toca áudio: só precisa saber que o arquivo existe.
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(60_000, 0) }
        // Com o menu animado a tela nunca fica parada, e o simulador espera por isso.
        val files = ApplicationProvider.getApplicationContext<Context>().filesDir
        Library(files, BlobStore(files.resolve("mods"))).run { saveSettings(loadSettings().copy(reduceMotion = true)) }
    }

    @Test fun abreOJogoEEnviaORegistro() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val device = AndroidDevice(app)
        device.playWithMods(listOf(ModToPlay(app.filesDir.resolve("mods/x"), "Mod.dll", "a".repeat(64))), calm = true)
        val play = shadowOf(app).nextStartedActivity
        assertEquals(app.packageName, play.component!!.packageName)
        assertTrue(play.getBooleanExtra("calm", false))
        assertEquals(listOf("Mod.dll"), play.getStringArrayExtra("names")!!.toList())

        val uri = FileProvider.getUriForFile(app, "${app.packageName}.registro", GameReport(app).write())
        val names = ZipInputStream(app.contentResolver.openInputStream(uri)!!).use { zip -> generateSequence { zip.nextEntry }.map { it.name }.toList() }
        assertTrue("aparelho.txt" in names)
    }

    @Test fun avisaQualModNaoCarregou() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val log = Environment.getExternalStorageDirectory().resolve("FusionCore/com.innersloth.spacemafia/BepInEx/LogOutput.log")
        log.parentFile!!.mkdirs()
        // Linhas do registro real de um tablet.
        log.writeText("""
            [Info   :   BepInEx] Loading [PartyMod 0.20.8]
            [Error  :   BepInEx] Error loading [PartyMod 0.20.8]: HarmonyLib.HarmonyException: Patching exception in method null
            [Message:   BepInEx] Chainloader startup complete
        """.trimIndent())
        assertEquals(listOf("PartyMod 0.20.8"), AndroidDevice(app).failedMods(log.lastModified()))
        assertEquals(emptyList<String>(), AndroidDevice(app).failedMods(log.lastModified() + 1000))

        // O Android fechou o launcher durante o jogo: só o arquivo conta que o jogo foi aberto.
        app.filesDir.resolve("jogo-aberto").run { writeText(""); setLastModified(log.lastModified() - 1000) }
        fun reopen() = LauncherState(app.filesDir, "", "", AndroidDevice(app), CoroutineScope(Dispatchers.Main)).apply { setVisible(true) }.notice
        val notice = reopen()!!
        assertTrue(notice.isError)
        assertTrue("PartyMod 0.20.8" in notice.text)
        assertNull(reopen())
    }

    @Test fun atualizacaoCobreOAppEVaiAoInstalador() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val sha = MessageDigest.getInstance("SHA-256").digest("apk".toByteArray()).joinToString("") { "%02x".format(it) }
        val files = mapOf("/versao.json" to """{"version":"99.0.0","android":{"size":70557576,"sha256":"$sha"}}""", "/${Updater.FILE}" to "apk")
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) {
                val client = try { server.accept() } catch (_: IOException) { return@thread }
                client.use {
                    val lines = it.getInputStream().bufferedReader().run { generateSequence { readLine() }.takeWhile(String::isNotEmpty).toList() }
                    val body = files.getValue(lines.first().split(' ')[1])
                    it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
                }
            }
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var state: LauncherState
                scenario.onActivity {
                    state = LauncherState(app.filesDir, "", "http://127.0.0.1:${server.localPort}", AndroidDevice(app), it.lifecycleScope)
                    it.setContent { LauncherApp(state, loadLook(app.assets)) }
                    state.setVisible(true)
                }
                waitFor { state.update != null }
                System.getProperty("gck.shots")?.let { folder -> scenario.onActivity { shot(it, "$folder/atualizacao-${Build.VERSION.SDK_INT}.png") } }
                state.installUpdate()
                waitFor { state.working == null }
                assertNull(state.notice)
                val intent = generateSequence { shadowOf(app).nextStartedActivity }.first { it.type != null }
                assertEquals("application/vnd.android.package-archive", intent.type)
                assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                assertEquals("apk", app.contentResolver.openInputStream(intent.data!!)!!.readBytes().decodeToString())
                assertEquals("99.0.0", state.update!!.version) // cancelou no Android: o aviso continua
            }
        } finally { server.close() }
    }

    private fun waitFor(done: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(25)
        }
        throw AssertionError("Demorou demais")
    }

    private fun shot(activity: MainActivity, path: String) {
        val view = activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(path).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun abreEVoltarFechaAJanela() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val state = ViewModelProvider(activity)[LauncherModel::class.java].state
                state.open(Screen.Settings)
                assertEquals(Screen.Settings, state.screen)
            }
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[LauncherModel::class.java]
                assertNull(model.state.screen)
                for (name in listOf("bg", "tablet", "panel", "logo_texto", "space", "icon_face")) model.look.art(name)
            }
        }
    }
}
