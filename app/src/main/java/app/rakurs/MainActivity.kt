package app.rakurs

import android.Manifest
import android.accounts.AccountManager
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rakurs.camera.CameraViewModel
import app.rakurs.data.Settings
import app.rakurs.data.ShotLibrary
import app.rakurs.editor.EditorViewModel
import app.rakurs.ui.CameraScreen
import app.rakurs.ui.EditorScreen
import app.rakurs.ui.Ink
import app.rakurs.ui.LibraryScreen
import app.rakurs.ui.PrivacyScreen
import app.rakurs.ui.RakursTheme
import app.rakurs.ui.SettingsScreen
import app.rakurs.ui.Soft
import app.rakurs.ui.ViewerScreen
import app.rakurs.ui.WelcomeScreen
import app.rakurs.ui.WideButton
import java.io.File

class MainActivity : ComponentActivity() {
    internal val camera: CameraViewModel by viewModels()
    internal val editor: EditorViewModel by viewModels()

    /** Спуск кнопкой громкости работает, пока открыта камера. */
    private var volumeShutter: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Превью лежит под окном и видно сквозь него, см. PreviewHost.
        window.setFormat(PixelFormat.TRANSLUCENT)
        val black = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(black, black)
        setContent { RakursTheme { App() } }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val shoot = volumeShutter
        if (shoot != null && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (event?.repeatCount == 0) shoot()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    @Composable
    private fun App() {
        val settings = remember { Settings.of(this) }
        val library = remember { ShotLibrary.of(this) }
        val prefs by settings.prefs.collectAsStateWithLifecycle()

        // Стопка экранов через перевод строки: переживает пересоздание приложения.
        var saved by rememberSaveable { mutableStateOf(CAMERA) }
        val stack = saved.split('\n')
        fun open(route: String) { saved = "$saved\n$route" }
        fun back() { if (stack.size > 1) saved = stack.dropLast(1).joinToString("\n") }

        val pickAccount = rememberAccountPicker(settings::signIn)

        if (!prefs.welcomed) {
            WelcomeScreen(pickAccount) { settings.update { it.copy(welcomed = true) } }
            return
        }

        AnimatedContent(
            stack.last(), transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "screen",
        ) { route ->
            val argument = route.substringAfter(':', "")
            // Во время анимации уходящий экран не должен перехватывать «Назад».
            BackHandler(enabled = route == stack.last() && stack.size > 1 && !route.startsWith(EDIT)) { back() }
            when (route.substringBefore(':')) {
                CAMERA -> CameraPermission {
                    val shoot = { photo: File -> open("$EDIT_DRAFT:${photo.path}") }
                    LifecycleResumeEffect(Unit) {
                        volumeShutter = { camera.shutter(shoot) }
                        onPauseOrDispose { volumeShutter = null }
                    }
                    CameraScreen(camera, settings, library, shoot, onLibrary = { open(LIBRARY) }, onSettings = { open(SETTINGS) })
                }

                EDIT_DRAFT -> {
                    LaunchedEffect(argument) { editor.open(File(argument)) }
                    fun leave(note: String?) {
                        camera.restart(note)
                        back()
                    }
                    EditorScreen(editor, onSaved = { leave("Сохранено в галерею") }, onClose = { leave(null) })
                }

                EDIT_SHOT -> {
                    val shots by library.shots.collectAsStateWithLifecycle()
                    LaunchedEffect(argument, shots != null) {
                        if (shots != null) library.find(argument)?.let(editor::open) ?: back()
                    }
                    EditorScreen(editor, onSaved = ::back, onClose = ::back)
                }

                LIBRARY -> LibraryScreen(library, onOpen = { open("$VIEW:${it.id}") }, onBack = ::back)
                VIEW -> ViewerScreen(library, argument, onEdit = { open("$EDIT_SHOT:${it.id}") }, onBack = ::back)
                SETTINGS -> SettingsScreen(settings, library, pickAccount, onPrivacy = { open(PRIVACY) }, onBack = ::back)
                PRIVACY -> PrivacyScreen(::back)
            }
        }
    }

    private companion object {
        const val CAMERA = "camera"
        const val EDIT = "edit"
        const val EDIT_DRAFT = "edit-draft"
        const val EDIT_SHOT = "edit-shot"
        const val LIBRARY = "library"
        const val VIEW = "view"
        const val SETTINGS = "settings"
        const val PRIVACY = "privacy"
    }
}

/** Системное окно выбора аккаунта. Приложение узнаёт только адрес, и только выбранный. */
@Composable
private fun rememberAccountPicker(onPicked: (String) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val name = r.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (r.resultCode == Activity.RESULT_OK && !name.isNullOrBlank()) onPicked(name)
    }
    return {
        val pick = AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)
        try {
            launcher.launch(pick)
        } catch (_: ActivityNotFoundException) {
            // На телефоне нет системного окна аккаунтов: остаётся работа без аккаунта.
        }
    }
}

@Composable
private fun CameraPermission(content: @Composable () -> Unit) {
    val context = LocalContext.current
    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var ok by remember { mutableStateOf(granted()) }
    var denied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        ok = it
        denied = !it
    }
    // Пользователь мог дать доступ в настройках и вернуться.
    LifecycleResumeEffect(Unit) {
        ok = granted()
        onPauseOrDispose {}
    }
    if (ok) return content()

    Column(
        Modifier.fillMaxSize().background(Ink).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Нужен доступ к камере", fontSize = 22.sp, textAlign = TextAlign.Center)
        Text(
            "Чтобы искать кадр и снимать. Снимки никуда не отправляются", Modifier.padding(bottom = 12.dp),
            color = Soft, fontSize = 16.sp, lineHeight = 23.sp, textAlign = TextAlign.Center,
        )
        WideButton(if (denied) "Открыть настройки" else "Разрешить", onClick = {
            if (denied) {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            } else {
                ask.launch(Manifest.permission.CAMERA)
            }
        })
    }
}
