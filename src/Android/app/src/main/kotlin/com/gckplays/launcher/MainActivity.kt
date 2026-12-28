package com.gckplays.launcher

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gckplays.launcher.ui.LauncherApp
import com.gckplays.launcher.ui.LauncherState
import com.gckplays.launcher.ui.Screen

/** Mantém o estado e o som enquanto o Android recria a tela. */
class LauncherModel(app: Application) : AndroidViewModel(app) {
    private val device = AndroidDevice(app)
    val look = loadLook(app.assets)
    val state = LauncherState(app.filesDir, BuildConfig.SERVER_URL, BuildConfig.UPDATE_URL, device, viewModelScope)

    override fun onCleared() = device.release()
}

class MainActivity : ComponentActivity() {
    private val model: LauncherModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openMatch(intent)
        setContent {
            BackHandler(model.state.screen != null) { model.state.close() }
            // Voltar sai primeiro da edição do perfil.
            BackHandler(model.state.screen == Screen.Mods && model.state.showSaved && model.state.draft != null) { model.state.cancelDraft() }
            LauncherApp(model.state, model.look)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openMatch(intent)
    }

    /** gcklauncher://entrar/<partida>?k=<chave>, aberto pelo mod dentro do jogo. */
    private fun openMatch(intent: Intent) {
        // Reabrir pela lista de recentes repete o último link.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val link = intent.data?.takeIf { it.scheme == "gcklauncher" && it.host == "entrar" } ?: return
        model.state.openMatch(link.lastPathSegment ?: return, link.getQueryParameter("k"))
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Tela cheia, como o jogo. Deslizar da borda mostra as barras por um instante.
        if (hasFocus) WindowCompat.getInsetsController(window, window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onStart() { super.onStart(); model.state.setVisible(true) }
    override fun onStop() { model.state.setVisible(false); super.onStop() }
}
