package app.rakurs.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rakurs.BuildConfig
import app.rakurs.data.Settings
import app.rakurs.data.ShotLibrary
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(settings: Settings, library: ShotLibrary, onPickAccount: () -> Unit, onPrivacy: () -> Unit, onBack: () -> Unit) {
    val prefs by settings.prefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var clearing by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())) {
        ScreenTitle("Настройки", onBack)

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Avatar(prefs, 60)
            Column(Modifier.weight(1f)) {
                if (prefs.signedIn) {
                    var name by remember(prefs.account) { mutableStateOf(prefs.name) }
                    BasicTextField(
                        name,
                        { v ->
                            name = v.take(40)
                            settings.update { it.copy(name = name) }
                        },
                        Modifier.fillMaxWidth().semantics { contentDescription = "Ваше имя" }, singleLine = true,
                        textStyle = LocalTextStyle.current.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold), cursorBrush = SolidColor(Accent),
                    )
                    Text(prefs.account, Modifier.padding(top = 3.dp), color = Soft)
                } else {
                    Text("Без аккаунта", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Text("Приложение работает полностью", Modifier.padding(top = 3.dp), color = Soft)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        if (!prefs.signedIn) WideButton("Выбрать аккаунт", onPickAccount, Modifier.padding(horizontal = 20.dp))
        else {
            Line("Сменить аккаунт", onClick = onPickAccount)
            Line("Выйти", onClick = settings::signOut)
        }

        Section("Съёмка")
        Toggle("Сетка третей", null, prefs.grid) { v -> settings.update { it.copy(grid = v) } }
        Toggle("Вибрация при наведении", null, prefs.haptics) { v -> settings.update { it.copy(haptics = v) } }

        Section("Обработка и сохранение")
        Toggle("Сразу применять образ", "Подбирается по тому, что на снимке", prefs.autoLook) { v -> settings.update { it.copy(autoLook = v) } }
        Toggle("Сохранять и снимок без правок", "В галерее появится второй файл", prefs.keepOriginal) { v -> settings.update { it.copy(keepOriginal = v) } }

        Section("О приложении")
        Line("Конфиденциальность", onClick = onPrivacy)
        Line("Очистить снимки в приложении", onClick = { clearing = true })
        Text("Версия ${BuildConfig.VERSION_NAME}", Modifier.padding(horizontal = 20.dp, vertical = 18.dp), color = Soft)
    }

    if (clearing) ConfirmDialog(
        "Очистить снимки в приложении? Готовые останутся в галерее, но доработать их здесь уже не получится", "Очистить", { clearing = false },
    ) {
        clearing = false
        scope.launch { library.clear() }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, Modifier.padding(start = 20.dp, top = 32.dp, bottom = 6.dp), color = Accent, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Line(title: String, onClick: () -> Unit) {
    Text(
        title, Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp),
        fontSize = 16.sp,
    )
}

@Composable
private fun Toggle(title: String, detail: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, fontSize = 16.sp)
            if (detail != null) Text(detail, Modifier.padding(top = 2.dp), color = Soft, fontSize = 13.sp)
        }
        Switch(
            on, null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Ink, checkedTrackColor = Accent, uncheckedThumbColor = Soft,
                uncheckedTrackColor = Raised, uncheckedBorderColor = Color(0xFF3A3A3E),
            ),
        )
    }
}

@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Ink).safeDrawingPadding().verticalScroll(rememberScrollState())) {
        ScreenTitle("Конфиденциальность", onBack)
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            for (p in PRIVACY) Text(p, color = Color(0xFFD6D6DA), fontSize = 16.sp, lineHeight = 24.sp)
            Spacer(Modifier.height(24.dp))
        }
    }
}

private val PRIVACY = listOf(
    "У «Ракурса» нет доступа в интернет. Снимки никуда не отправляются, статистика не собирается.",
    "Камера нужна для съёмки и поиска кадра. Люди и предметы распознаются на самом телефоне, лица не запоминаются.",
    "Готовый снимок попадает в галерею, в альбом Rakurs. Копия без правок хранится внутри приложения, чтобы к ней можно было вернуться.",
    "Аккаунт вы выбираете сами из тех, что есть на телефоне. Приложение видит только его адрес и показывает в профиле. Пароль и содержимое аккаунта ему недоступны.",
    "Стереть всё можно в настройках: «Выйти» убирает профиль, «Очистить снимки в приложении» удаляет рабочие копии. При удалении приложения стирается и то и другое, а галерея остаётся.",
)
