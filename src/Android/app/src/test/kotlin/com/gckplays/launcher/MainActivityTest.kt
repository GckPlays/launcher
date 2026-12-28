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
import com.gckplays.launcher.ui.Device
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

    /** Servidor com respostas gravadas do servidor de verdade. O pedido de um caminho desconhecido recebe 404. */
    private fun serve(files: Map<String, ByteArray>): ServerSocket {
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) {
                val client = try { server.accept() } catch (_: IOException) { return@thread }
                client.use {
                    val lines = it.getInputStream().bufferedReader().run { generateSequence { readLine() }.takeWhile(String::isNotEmpty).toList() }
                    val body = files[lines.first().split(' ')[1]]
                    val head = "HTTP/1.1 ${if (body == null) "404 Nada" else "200 OK"}\r\nContent-Length: ${body?.size ?: 0}\r\nConnection: close\r\n\r\n"
                    it.getOutputStream().write(head.toByteArray() + (body ?: ByteArray(0)))
                }
            }
        }
        return server
    }

    @Config(qualifiers = "w800dp-h1100dp")
    @Test fun editaPerfisComVariosMods() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        fun sha(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        val files = mutableMapOf<String, ByteArray>()
        val server = serve(files)
        val address = "http://127.0.0.1:${server.localPort}"
        fun mod(id: String, name: String, needs: String = "") = """{"id":"$id","name":"$name","author":"Gck","category":"","versions":[{"version":"1.0","dependsOn":[$needs],
            "file":{"fileName":"$id.dll","size":${id.length},"sha256":"${sha(id)}","url":"$address/$id"}}]}""".also { files["/$id"] = id.toByteArray() }
        files["/v1/mods"] = "[${mod("torneio", "Torneio do Gck", "\"reactor\"")},${mod("reactor", "Reactor")},${mod("papeis", "Novos papéis")},${mod("mapa", "Mapa novo")}]".toByteArray()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var state: LauncherState
                scenario.onActivity {
                    state = LauncherState(app.filesDir, address, "", AndroidDevice(app), it.lifecycleScope)
                    it.setContent { LauncherApp(state, loadLook(app.assets)) }
                }
                fun shoot(name: String) {
                    waitFor { true }
                    System.getProperty("gck.shots")?.let { folder -> scenario.onActivity { shot(it, "$folder/$name-${Build.VERSION.SDK_INT}.png") } }
                }
                fun add(id: String) = state.addToDraft(state.gallery!!.first { it.id == id })
                fun save() { state.saveDraft(); waitFor { state.working == null }; assertNull(state.notice?.takeIf { it.isError }) }
                state.open(Screen.Mods)
                waitFor { state.gallery != null }

                // Um mod avulso vira um perfil com mais mods.
                state.download(state.gallery!!.first { it.id == "torneio" })
                waitFor { state.working == null }
                state.showSaved = true
                state.edit(state.saved.single())
                add("papeis")
                state.notice = null
                shoot("perfil")
                state.dropFromDraft(state.draft!!.items.first { it.modId == "reactor" })
                assertTrue("precisa de" in state.notice!!.text)
                state.renameDraft("Gravação")
                save()
                val profile = state.saved.single()
                assertEquals("Gravação", profile.manifest.name)
                assertEquals(setOf("torneio", "reactor", "papeis"), profile.manifest.mods.map { it.modId }.toSet())
                state.notice = null
                shoot("perfis")

                // Editar um modpack deixa o original como estava.
                val pack = profile.copy(id = "pack-x", isModpack = true, manifest = profile.manifest.copy(revision = 3, modpackId = "x", name = "Modpack"))
                state.edit(pack)
                assertTrue(state.draft!!.isCopy)
                add("mapa")
                save()
                assertEquals(setOf("Gravação", "Modpack (editado)"), state.saved.map { it.manifest.name }.toSet())
            }
        } finally { server.close() }
    }

    @Test fun rankingConquistasEPartidas() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        fun real(name: String) = File("../core/src/test/resources/$name-do-servidor.json").readText()
        val dll = "um mod".toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(dll).joinToString("") { "%02x".format(it) }
        lateinit var files: Map<String, ByteArray>
        val server = serve(object : AbstractMap<String, ByteArray>() {
            override val entries get() = files.entries
        })
        val address = "http://127.0.0.1:${server.localPort}"
        val matches = real("partidas").replace(Regex("76ca0d4e[0-9a-f]{56}"), sha).replace(Regex("https://github.com/[^\"]*Reactor.dll"), "$address/Reactor.dll")
        val open = Regex("""\{"id":"([0-9a-f]+)","title":"Sala da Luana.*\}""").find(matches)!!
        val id = open.groupValues[1]
        files = mapOf("/v1/matches?platform=android" to matches.toByteArray(), "/v1/matches/$id?platform=android" to open.value.toByteArray(), "/Reactor.dll" to dll,
            "/v1/ranking?period=day" to real("ranking").toByteArray(), "/v1/achievements" to real("conquistas").toByteArray(), "/v1/beat" to "{}".toByteArray())
        val real = AndroidDevice(app)
        var played: List<ModToPlay>? = null
        val device = object : Device by real {
            override val canPlay = true
            override fun versionOf(packageName: String) = "2026.9.29"
            override fun launcherMod() = byteArrayOf(1, 2)
            override fun playWithMods(mods: List<ModToPlay>, calm: Boolean) { played = mods }
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var state: LauncherState
                scenario.onActivity {
                    state = LauncherState(app.filesDir, address, "", device, it.lifecycleScope)
                    it.setContent { LauncherApp(state, loadLook(app.assets)) }
                }
                fun shoot(name: String) {
                    waitFor { true }
                    System.getProperty("gck.shots")?.let { folder -> scenario.onActivity { shot(it, "$folder/$name-${Build.VERSION.SDK_INT}.png") } }
                }
                shoot("menu")
                state.open(Screen.Ranking); waitFor { state.ranking.value != null }; shoot("ranking")
                state.open(Screen.Achievements); waitFor { state.achievements.value != null }; shoot("conquistas")
                state.open(Screen.Quick); waitFor { state.matches.value != null }; shoot("partidas")

                // Um link qualquer só mostra a pergunta; o do próprio jogo entra direto.
                state.openMatch(id, "chave errada")
                waitFor { state.asking != null }
                shoot("pergunta")
                assertNull(played)
                state.join(id)
                waitFor { played != null }
                assertEquals(listOf("Reactor.dll", "GckLauncher.zip"), played!!.map { it.name })
                val zip = ZipInputStream(played!![1].file.inputStream())
                zip.nextEntry; zip.nextEntry
                val info = zip.readBytes().decodeToString()
                assertTrue(info, "\"join\":{\"code\":\"ABCDEF\"" in info)
                assertTrue(info, sha in info)
                waitFor { state.working == null }

                played = null
                state.openMatch(id, Regex("\"key\":\"([^\"]+)").find(info)!!.groupValues[1])
                waitFor { played != null && state.working == null }
                assertEquals("Partida rápida", state.saved.single().manifest.name)

                state.change(state.settings.copy(gameMod = false))
                state.playWithMods(state.saved.single())
                waitFor { state.working == null && played!!.size == 1 }
                state.open(Screen.Settings); shoot("ajustes")
            }
        } finally { server.close() }
    }
}
