package app.rakurs.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rakurs.data.Shot
import app.rakurs.data.ShotLibrary
import app.rakurs.editor.GallerySaver
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Все снимки, сделанные в приложении. */
@Composable
fun LibraryScreen(library: ShotLibrary, onOpen: (Shot) -> Unit, onBack: () -> Unit) {
    val shots by library.shots.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        ScreenTitle("Снимки", onBack)
        val list = shots ?: return@Column
        if (list.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 32.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Здесь будут ваши снимки. Любой можно открыть и доработать позже", color = Soft, fontSize = 17.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)
                WideButton("Снять первый кадр", onBack)
            }
            return@Column
        }
        LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(list, key = { it.id }) { shot ->
                Box(
                    Modifier.aspectRatio(3f / 4f).clip(RoundedCornerShape(8.dp)).background(Raised)
                        .clickable(role = Role.Button) { onOpen(shot) },
                ) {
                    FileImage(shot.thumb, shot.version, "Снимок ${date(shot)}", Modifier.fillMaxSize())
                }
            }
        }
    }
}

/** Снимок во весь экран: листается пальцем. */
@Composable
fun ViewerScreen(library: ShotLibrary, startId: String, onEdit: (Shot) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gallery = remember { GallerySaver(context.applicationContext) }
    val loaded by library.shots.collectAsStateWithLifecycle()
    val shots = loaded ?: return
    if (shots.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val pager = rememberPagerState(shots.indexOfFirst { it.id == startId }.coerceAtLeast(0)) { shots.size }
    val shot = shots[pager.currentPage.coerceIn(shots.indices)]
    var deleting by remember { mutableStateOf<Shot?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(note) {
        if (note != null) {
            delay(3_000)
            note = null
        }
    }

    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.Back, "Назад", onBack)
            Text(date(shot), Modifier.weight(1f), textAlign = TextAlign.Center, color = Color.White, fontSize = 15.sp)
            Box(Modifier.size(52.dp))
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { shots[it].id }, pageSpacing = 16.dp) { i ->
            FileImage(shots[i].preview, shots[i].version, "Снимок", Modifier.fillMaxSize().padding(horizontal = 8.dp), ContentScale.Fit)
        }
        Hint(note.orEmpty())
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Action(Icons.Tune, "Изменить") { onEdit(shot) }
            Action(Icons.Share, "Поделиться") {
                scope.launch {
                    val uri = gallery.shareable(shot.gallery)
                    if (uri == null) {
                        note = "Файла нет в галерее. Откройте «Изменить» и сохраните снова"
                    } else {
                        val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(Intent.createChooser(send, null))
                    }
                }
            }
            Action(Icons.Trash, "Удалить") { deleting = shot }
        }
    }

    deleting?.let { target ->
        ConfirmDialog("Удалить снимок? Он исчезнет и из галереи, вернуть его не получится", "Удалить", { deleting = null }) {
            deleting = null
            scope.launch {
                gallery.delete(target.gallery)
                library.remove(target)
            }
        }
    }
}

@Composable
private fun Action(icon: ImageVector, title: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, Modifier.size(24.dp), Color.White)
        Text(title, fontSize = 13.sp)
    }
}

private fun date(s: Shot): String = SimpleDateFormat("d MMMM, HH:mm", Locale.forLanguageTag("ru")).format(Date(s.time))
