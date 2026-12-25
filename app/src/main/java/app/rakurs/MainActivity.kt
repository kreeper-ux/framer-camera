package app.rakurs

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.rakurs.camera.CameraViewModel
import app.rakurs.editor.EditorViewModel
import app.rakurs.ui.Accent
import app.rakurs.ui.CameraScreen
import app.rakurs.ui.EditorScreen
import app.rakurs.ui.Ink
import app.rakurs.ui.RakursTheme
import java.io.File

class MainActivity : ComponentActivity() {
    internal val camera: CameraViewModel by viewModels()
    internal val editor: EditorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Превью лежит под окном и видно сквозь него, см. PreviewHost.
        window.setFormat(PixelFormat.TRANSLUCENT)
        val black = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(black, black)
        setContent {
            RakursTheme {
                CameraPermission {
                    var photo by rememberSaveable { mutableStateOf<String?>(null) }
                    AnimatedContent(photo, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { path ->
                        if (path == null) {
                            CameraScreen(camera, onPhoto = { photo = it.path })
                        } else {
                            LaunchedEffect(path) { editor.open(File(path)) }
                            fun back(note: String?) {
                                camera.restart(note)
                                photo = null
                            }
                            EditorScreen(editor, onSaved = { back("Сохранено в галерею") }, onClose = { back(null) })
                        }
                    }
                }
            }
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
    LaunchedEffect(Unit) { if (!ok) ask.launch(Manifest.permission.CAMERA) }
    // Пользователь мог дать доступ в настройках и вернуться.
    LifecycleResumeEffect(Unit) {
        ok = granted()
        onPauseOrDispose {}
    }
    if (ok) return content()

    Column(
        Modifier.fillMaxSize().background(Ink).padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Чтобы снимать, нужен доступ к камере", fontSize = 20.sp, textAlign = TextAlign.Center)
        Text(
            if (denied) "Открыть настройки" else "Разрешить",
            Modifier.clip(CircleShape).background(Accent).clickable {
                if (denied) {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                } else {
                    ask.launch(Manifest.permission.CAMERA)
                }
            }.padding(horizontal = 28.dp, vertical = 14.dp),
            color = Ink, fontWeight = FontWeight.SemiBold,
        )
    }
}
