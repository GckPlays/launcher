package com.gckplays.launcher.core

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress

class CoreTests {
    @get:Rule val folder = TemporaryFolder()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val address = "http://127.0.0.1:${server.address.port}"
    private val asked = mutableListOf<String>()

    private val blobs by lazy { BlobStore(folder.newFolder("blobs")) }
    private val library by lazy { Library(folder.newFolder("dados"), blobs) }
    private val api by lazy { Api(address, BlobStore(folder.newFolder("capas"))) }

    /** Escrito pelo próprio GckLauncher.Core em .NET, com acentos, emoji, aspas e controles. */
    private val published = javaClass.getResource("/manifesto-do-servidor.json")!!.readText()

    @After fun stop() = server.stop(0)

    private fun serve(path: String, status: Int, body: ByteArray, type: String = "application/json", headers: Map<String, String> = emptyMap()) {
        server.createContext(path) { http ->
            asked += "${http.requestMethod} ${http.requestURI} ${http.requestBody.readBytes().decodeToString()}"
            http.responseHeaders.add("Content-Type", type)
            headers.forEach { (k, v) -> http.responseHeaders.add(k, v) }
            http.sendResponseHeaders(status, body.size.toLong().takeIf { it > 0 } ?: -1)
            http.responseBody.use { it.write(body) }
        }
    }

    private fun fails(block: suspend () -> Unit): String =
        assertThrows(LauncherException::class.java) { runBlocking { block() } }.message!!

    private fun item(id: String, body: ByteArray, path: String = "/$id") =
        ManifestItem(id, id, "Gck", "1.0", file = ModFile("$id.dll", body.size.toLong(), sha256(body), address + path))

    private fun manifest(vararg items: ManifestItem) = Manifest(1, "Gravação", 1, "Gravação", items = items.toList())

    @Test fun codigoAceitaOQueAPessoaDigita() {
        for (typed in listOf("GCK-7X92-KLM", "gck7x92klm", " 7x92 klm ", "7X92-KLM")) assertEquals("GCK-7X92-KLM", CodeFormat.normalize(typed))
        for (typed in listOf("", "GCK", "GCK-7X92-KL", "GCK-7X92-KL0", "GCK-7X92-KLI", "GCK-7X92-KLMN")) assertNull(typed, CodeFormat.normalize(typed))
    }

    @Test fun manifestoDoServidorConfere() = runBlocking {
        serve("/v1/codes/preview", 200, published.toByteArray())
        val pack = api.preview("gck7x92klm", "abc")
        assertEquals("Gravação \"d'água\" 🎮 <b>&+`\\/", pack.name)
        assertEquals(listOf("torneio"), pack.mods.map { it.modId })
        assertEquals(PlatformSupport.NotTested, pack.android)
        assertEquals("""POST /v1/codes/preview {"code":"GCK-7X92-KLM","installationId":"abc"}""", asked.single())
    }

    @Test fun manifestoAlteradoERecusado() {
        serve("/v1/codes/redeem", 200, published.replace("0.20.2", "0.20.3").toByteArray())
        assertTrue(fails { api.redeem("GCK-7X92-KLM", "abc") }.contains("alterado"))
    }

    @Test fun errosDoServidorChegamEmPortugues() {
        serve("/v1/codes/preview", 404, """{"error":"Esse código expirou."}""".toByteArray())
        serve("/v1/mods", 502, "<html>Bad gateway</html>".toByteArray(), "text/html")
        assertEquals("Esse código expirou.", fails { api.preview("GCK-7X92-KLM", "abc") })
        assertTrue(fails { api.mods() }.contains("HTTP 502"))
        assertTrue(fails { api.preview("nada", "abc") }.contains("Código inválido"))
        server.stop(0)
        assertEquals(OFFLINE, fails { api.mods() })
    }

    @Test fun baixaConfereEGuarda() = runBlocking {
        val body = ByteArray(300_000) { it.toByte() }
        serve("/torneio", 200, body, "application/octet-stream")
        val seen = mutableListOf<Float>()
        val pack = library.save(manifest(item("torneio", body)), true, 5) { _, part -> seen += part }
        assertEquals("pack-grava--o", pack.id)
        assertEquals(1f, seen.last())
        assertEquals(listOf(pack), library.list())
        assertTrue(library.damaged(pack).isEmpty())

        blobs.fileOf(sha256(body)).writeText("estragado")
        assertEquals(1, library.damaged(pack).size)
        library.save(pack.manifest, true, 6) { _, _ -> }
        assertTrue(library.damaged(pack).isEmpty())
        assertEquals(2, asked.size)

        library.remove(pack)
        assertTrue(library.list().isEmpty())
        assertFalse(blobs.has(sha256(body)))
    }

    @Test fun arquivoTrocadoNaoEntra() {
        serve("/torneio", 200, "outro".toByteArray(), "application/octet-stream")
        assertTrue(fails { library.save(manifest(item("torneio", "certo".toByteArray())), false, 0) { _, _ -> } }.contains("SHA-256"))
        assertTrue(library.list().isEmpty())
        assertEquals(0, folder.root.resolve("blobs").list()!!.size)
    }

    @Test fun recusaLinkInseguroPaginaEDesvio() {
        val body = "x".toByteArray()
        serve("/pagina", 200, body, "text/html")
        serve("/desvio", 302, ByteArray(0), headers = mapOf("Location" to "https://127.0.0.1:1/x"))
        fun save(url: String) = fails {
            library.save(manifest(item("a", body).run { copy(file = file.copy(url = url)) }), false, 0) { _, _ -> }
        }
        assertTrue(save("http://exemplo.com/a.dll").contains("https"))
        assertTrue(save("$address/pagina").contains("página"))
        assertTrue(save("$address/desvio").contains("HTTP 302"))
    }

    @Test fun arquivoUsadoPorOutroPacoteFica() = runBlocking {
        val body = "dll".toByteArray()
        serve("/a", 200, body, "application/octet-stream")
        val one = library.save(manifest(item("a", body)), true, 1) { _, _ -> }
        library.save(manifest(item("a", body)), false, 2) { _, _ -> }
        library.remove(one)
        assertTrue(blobs.has(sha256(body)))
    }

    @Test fun galeriaLevaDependenciasSemOCarregadorDoWindows() {
        fun mod(id: String, vararg needs: String, kind: ModKind = ModKind.Mod) =
            ModEntry(id, id, "Gck", kind = kind, versions = listOf(ModVersion("1", ModFile("$id.dll", 1, "a".repeat(64)), needs.toList())))
        val mods = listOf(mod("torneio", "reactor", "bepinex"), mod("reactor", "torneio"), mod("bepinex", kind = ModKind.Loader))
        assertEquals(listOf("torneio", "reactor"), manifestFor(mods, "torneio").items.map { it.modId })
        assertThrows(LauncherException::class.java) { manifestFor(mods.take(1), "torneio") }
        assertThrows(LauncherException::class.java) { manifestFor(mods, "bepinex") }
    }

    @Test fun nomeParaExportarNaoSaiDaPasta() {
        fun name(raw: String) = Library.exportName(ModFile(raw, 1, "a".repeat(64)))
        assertEquals("PartyMod(17).dll", name("PartyMod(17).dll"))
        assertEquals("x.dll", name("../../x.dll"))
        assertEquals("x.zip", name("C:\\pasta\\x.zip"))
        assertThrows(LauncherException::class.java) { name("virus.apk") }
    }

    @Test fun comparaVersoes() {
        for ((new, old) in listOf("0.9.1" to "0.9.0", "0.10.0" to "0.9.9", "1.0" to "0.9.9")) {
            assertTrue(Updater.isNewer(new, old)); assertFalse(Updater.isNewer(old, new))
        }
        assertFalse(Updater.isNewer("0.9.0", "0.9.0"))
    }

    @Test fun achaEBaixaAAtualizacao() = runBlocking {
        val apk = "apk novo".toByteArray()
        val dir = folder.newFolder("atualizacao")
        dir.resolve("a".repeat(64)).writeText("versão velha")
        serve("/latest/versao.json", 200, """{"version":"0.9.1","windows":{"size":1,"sha256":"x"},"android":{"size":8,"sha256":"${sha256(apk)}"}}""".toByteArray())
        serve("/latest/GCK-Launcher.apk", 200, apk, "application/vnd.android.package-archive")
        assertNull(Updater("$address/latest", "0.9.1", folder.newFolder("igual")).check())
        val updater = Updater("$address/latest/", "0.9.0", dir)
        val update = updater.check()!!
        assertEquals("0.9.1", update.version)
        assertEquals("apk novo", updater.download(update) {}.readText())
        updater.download(update) {} // já está no aparelho
        assertEquals(1, asked.count { "apk" in it })
        assertEquals(listOf(sha256(apk)), dir.list()!!.toList())
        assertTrue(fails { updater.download(update.copy(build = Build(8, "b".repeat(64)))) {} }.contains("SHA-256"))
    }

    @Test fun semApkPublicadoNaoAvisa() = runBlocking {
        serve("/so-pc/versao.json", 200, """{"version":"9.0.0","windows":{"size":1,"sha256":"x"}}""".toByteArray())
        serve("/estragado/versao.json", 200, "<html>".toByteArray())
        serve("/nada/", 404, ByteArray(0))
        assertNull(Updater("$address/so-pc", "0.9.0", folder.newFolder("u1")).check())
        assertNull(Updater("$address/nada", "0.9.0", folder.newFolder("u2")).check())
        assertTrue(fails { Updater("$address/estragado", "0.9.0", folder.newFolder("u3")).check() }.contains("versão nova"))
    }

    @Test fun preferenciasEIdentificacaoFicam() {
        val first = library.loadSettings()
        assertTrue(first.installationId.matches(Regex("[0-9a-f]{32}")))
        library.saveSettings(first.copy(music = false))
        assertEquals(first.copy(music = false), library.loadSettings())
    }

    @Test fun lePublicacaoDaGaleria() = runBlocking {
        serve("/v1/mods", 200, """[{"id":"t","name":"T","author":"Gck","kind":"Mod","scope":"AllClients","windows":"Tested","android":"Novo",
            "coverSha256":null,"versions":[{"version":"1","file":{"fileName":"a.dll","size":1,"sha256":"x","url":null,"arch":"Any","providesLoader":false},"dependsOn":[],"gameVersion":"67","publishedAt":"2026-12-24T02:34:23+00:00"}],"campoNovo":1}]""".toByteArray())
        val mod = api.mods().single()
        assertEquals(PlatformSupport.NotTested, mod.android)
        assertEquals("1", mod.latest.version)
        assertTrue(json.parseToJsonElement(published).jsonObject.containsKey("manifest"))
    }

    // ---- Ranking, conquistas e partidas. Os arquivos são respostas do servidor de verdade.

    private fun real(name: String) = javaClass.getResource("/$name-do-servidor.json")!!.readText()

    @Test fun lePartidasRankingEConquistas() = runBlocking {
        serve("/v1/matches", 200, real("partidas").toByteArray())
        serve("/v1/ranking", 200, real("ranking").toByteArray())
        serve("/v1/achievements", 200, real("conquistas").toByteArray())
        val matches = api.matches()
        assertEquals(5, matches.size)
        val ready = matches.first { it.code == "ABCDEF" }
        assertNull(ready.blocker())
        assertEquals(listOf("Reactor"), ready.manifest().mods.map { it.name })
        assertTrue(matches.first { it.code == "ZXCVBN" }.blocker()!!.contains("galeria"))
        assertTrue(matches.first { it.code == "PCPCPC" }.blocker()!!.contains("Android"))
        assertTrue(matches.first { it.code == "LOTADA" }.blocker()!!.contains("cheia"))
        val ranking = api.ranking("day")
        assertEquals(10, ranking.entries.size)
        assertTrue(ranking.entries.zipWithNext().all { (a, b) -> a.seconds >= b.seconds })
        assertTrue(api.achievements().single().unlockedAt!!.startsWith("20"))
        assertTrue(fails { api.match("../mods") }.contains("não existe"))
    }

    @Test fun reaproveitaOPacoteComOsMesmosMods() {
        val mod = item("a", byteArrayOf(1))
        fun match(vararg mods: MatchMod) = SharedMatch("m", "Sala", "ABCDEF", "Europe", 1, 10, mods = mods.toList())
        fun saved(vararg items: ManifestItem) = listOf(SavedPack("p", true, manifest(*items), 0))
        val room = match(MatchMod("a", "1", true, item = mod), MatchMod("host", "1", false))
        assertEquals("p", room.findPack(saved(mod))?.id)
        assertEquals("p", room.findPack(saved(mod, item("h", byteArrayOf(3)).copy(scope = NetworkScope.HostOnly)))?.id)
        assertNull(room.findPack(saved(mod, item("b", byteArrayOf(2)))))
        assertNull(match(MatchMod("b", "1", true, item = item("b", byteArrayOf(2)))).findPack(saved(mod)))
    }

    @Test fun senhaDoJogadorEAMesmaDoWindows() =
        // Community.PlayerToken("abc") no GckLauncher.Core.
        assertEquals("239fc6225901aaca0cd1e0e871d66f3deffa156d543cb7f09e0411869af78501", playerToken("abc"))

    @Test fun modDoLauncherVaiEmUmZip() {
        val match = SharedMatch("m", "Sala \"x\"", "ABCDEF", "Europe", 1, 10)
        val zip = java.util.zip.ZipInputStream(GameMod.pack(byteArrayOf(7), "https://x/", "senha", listOf(item("a", byteArrayOf(1))), match, "chave").inputStream())
        assertEquals("BepInEx/plugins/GckLauncher.Mod.dll", zip.nextEntry!!.name)
        assertEquals(listOf<Byte>(7), zip.readBytes().toList())
        assertEquals("BepInEx/plugins/gck-launcher.json", zip.nextEntry!!.name)
        assertEquals("""{"server":"https://x","player":"senha","mods":[{"name":"a","version":"1.0","sha256":"${sha256(byteArrayOf(1))}","scope":"Unknown"}],""" +
            """"join":{"code":"ABCDEF","region":"Europe"},"key":"chave"}""", zip.readBytes().decodeToString())
    }
}
