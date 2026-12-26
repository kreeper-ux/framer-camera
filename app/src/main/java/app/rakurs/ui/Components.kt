package app.rakurs.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.rakurs.data.Prefs
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Широкая кнопка. Главная заполнена цветом, вторая только обведена. */
@Composable
fun WideButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = true) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "press")
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier.fillMaxWidth().height(56.dp).scale(scale).clip(shape)
            .then(if (primary) Modifier.background(Accent) else Modifier.border(1.dp, Color(0x40FFFFFF), shape))
            .clickable(source, null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (primary) Ink else Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Заголовок экрана с кнопкой «Назад». */
@Composable
fun ScreenTitle(title: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        IconAction(Icons.Back, "Назад", onBack, Modifier.padding(start = 4.dp, top = 4.dp))
        Text(title, Modifier.padding(start = 20.dp, top = 4.dp, bottom = 20.dp), fontFamily = Display, fontSize = 26.sp)
    }
}

/** Кружок профиля: первая буква имени или силуэт. */
@Composable
fun Avatar(prefs: Prefs, size: Int) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(if (prefs.signedIn) Accent else Raised),
        contentAlignment = Alignment.Center,
    ) {
        if (prefs.signedIn) {
            Text(prefs.name.take(1).uppercase(), color = Ink, fontSize = (size * 0.44f).sp, fontWeight = FontWeight.SemiBold)
        } else {
            Icon(Icons.Person, null, Modifier.size((size * 0.58f).dp), Color.White)
        }
    }
}

@Composable
fun ConfirmDialog(text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Dialog(onDismiss) {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp)).background(Raised).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Text(text, fontSize = 17.sp, lineHeight = 24.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                Text("Отмена", Modifier.clip(CircleShape).clickable(onClick = onDismiss).padding(horizontal = 16.dp, vertical = 12.dp))
                Text(
                    confirm,
                    Modifier.clip(CircleShape).background(Accent).clickable(onClick = onConfirm).padding(horizontal = 18.dp, vertical = 12.dp),
                    color = Ink, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

private val images = LruCache<String, Bitmap>(24)

/** Картинка с диска. version меняется после повторной правки, и кадр читается заново. */
@Composable
fun FileImage(file: File, version: Int, label: String?, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) {
    val key = "${file.path}#$version"
    val bitmap by produceState(images.get(key), key) {
        value = images.get(key) ?: withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path) }?.also { images.put(key, it) }
    }
    bitmap?.let { Image(it.asImageBitmap(), label, modifier, contentScale = scale) }
}
