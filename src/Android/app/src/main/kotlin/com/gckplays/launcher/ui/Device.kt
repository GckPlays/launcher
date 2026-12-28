package com.gckplays.launcher.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import java.io.File
import java.io.InputStream

enum class Sound { Click, Open, Close, Success, Error, Bump, Launch }

/** O que as telas precisam do Android. As telas não usam nenhuma outra API do sistema. */
interface Device {
    val appVersion: String
    /** Versão instalada, ou nulo se o app não está no aparelho. */
    fun versionOf(packageName: String): String?
    fun launch(packageName: String): Boolean
    fun openUrl(url: String): Boolean
    /** Falso antes do Android 10, onde salvar em Downloads pede acesso a todos os arquivos. */
    val canExport: Boolean
    /** Copia para a pasta Downloads do aparelho e devolve o nome final. */
    fun export(file: File, name: String): String
    /** Nome de um arquivo que a pessoa escolheu no seletor do Android. */
    fun pickedName(uri: String): String
    /** Abre esse arquivo. Falha com IOException se ele sumiu ou o Android negou a leitura. */
    fun openPicked(uri: String): InputStream
    /** Falso em celular de 32 bits ou se o app foi compilado sem o carregador (docs/android.md). */
    val canPlay: Boolean
    /** Abre o Among Us pelo carregador. A lista vazia abre sem nenhum mod. Com calm, a tela de carregamento fica parada. */
    fun playWithMods(mods: List<ModToPlay>, calm: Boolean)
    /** DLL do mod do launcher, ou nulo se o app foi compilado sem ela (scripts/gerar-mod.sh). */
    fun launcherMod(): ByteArray?
    /** Mods que o jogo tentou carregar e não conseguiu, desde o instante dado (em ms). */
    fun failedMods(since: Long): List<String>
    /** Junta os registros da última abertura do jogo e mostra as opções de envio do Android. */
    fun shareLog()
    /** Entrega o APK ao instalador do Android, que pede a confirmação. Falso se nenhum instalador abriu. */
    fun installUpdate(apk: File): Boolean
    fun play(sound: Sound)
    fun applyMusic(on: Boolean, volume: Float, muffled: Boolean)
}

/** Arte e fontes, lidas dos assets no Android. */
class Look(val title: FontFamily, val text: FontFamily, private val load: (String) -> ImageBitmap, val decode: (File) -> ImageBitmap?) {
    private val images = HashMap<String, ImageBitmap>()
    fun art(name: String): ImageBitmap = images.getOrPut(name) { load(name) }
}

const val AMONG_US = "com.innersloth.spacemafia"
class ModToPlay(val file: File, val name: String, val sha256: String)
