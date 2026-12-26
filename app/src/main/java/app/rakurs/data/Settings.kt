package app.rakurs.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Prefs(
    /** Экран приветствия пройден. */
    val welcomed: Boolean = false,
    /** Адрес выбранного на телефоне аккаунта; пусто, если работают без него. */
    val account: String = "",
    val name: String = "",
    val grid: Boolean = true,
    val haptics: Boolean = true,
    /** Сразу применять образ, подобранный по сюжету. */
    val autoLook: Boolean = true,
    /** Класть в галерею ещё и снимок без правок. */
    val keepOriginal: Boolean = false,
) {
    val signedIn get() = account.isNotEmpty()
}

/** Настройки и профиль. Хранятся только на телефоне. */
class Settings private constructor(private val store: SharedPreferences) {
    private val state = MutableStateFlow(
        Prefs(
            store.getBoolean("welcomed", false), store.getString("account", "").orEmpty(), store.getString("name", "").orEmpty(),
            store.getBoolean("grid", true), store.getBoolean("haptics", true),
            store.getBoolean("autoLook", true), store.getBoolean("keepOriginal", false),
        ),
    )
    val prefs = state.asStateFlow()

    fun update(change: (Prefs) -> Prefs) {
        val p = change(state.value)
        state.value = p
        store.edit {
            putBoolean("welcomed", p.welcomed).putString("account", p.account).putString("name", p.name)
                .putBoolean("grid", p.grid).putBoolean("haptics", p.haptics)
                .putBoolean("autoLook", p.autoLook).putBoolean("keepOriginal", p.keepOriginal)
        }
    }

    fun signIn(account: String) = update { it.copy(account = account, name = nameFrom(account), welcomed = true) }
    fun signOut() = update { it.copy(account = "", name = "") }

    companion object {
        @Volatile private var instance: Settings? = null

        fun of(context: Context): Settings = instance ?: synchronized(this) {
            instance ?: Settings(context.applicationContext.getSharedPreferences("app", Context.MODE_PRIVATE)).also { instance = it }
        }

        /** «ivan.petrov92@gmail.com» → «Ivan Petrov». Имя потом можно поменять. */
        fun nameFrom(account: String): String = account.substringBefore('@').split('.', '_', '-', '+')
            .map { it.trimEnd { c -> c.isDigit() } }.filter { it.isNotEmpty() }
            .joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
            .ifEmpty { account.substringBefore('@') }
    }
}
