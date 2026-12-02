package net.umbranote.data

import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) { System("Auto"), Light("Light"), Dark("Dark"), Sepia("Sepia"), Midnight("Midnight") }
enum class FontChoice(val label: String) { Nunito("Nunito"), Garamond("EB Garamond") }

val Accents = listOf(
    Color(0xFF4293F5), // blue (default)
    Color(0xFFE8B04B), // amber
    Color(0xFF7FB533), // green
    Color(0xFFFF375F), // pink
    Color(0xFFAC41F2), // purple
    Color(0xFF40C8E0), // teal
)

data class Prefs(
    val theme: ThemeMode = ThemeMode.System,
    val font: FontChoice = FontChoice.Nunito,
    val fontSize: Float = 17f,
    val accent: Int = 0,
    val driveEnabled: Boolean = false,
    val lastNotebook: String? = null,
    /** How the note list is ordered, and whether it's split into date sections. */
    val sort: NoteSort = NoteSort.Edited,
    val groupByDate: Boolean = true,
)

class SettingsRepo(context: Context) {
    private val sp = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    private val _prefs = MutableStateFlow(load())
    val prefs: StateFlow<Prefs> = _prefs.asStateFlow()
    val value get() = _prefs.value

    private fun load() = Prefs(
        theme = runCatching { ThemeMode.valueOf(sp.getString("theme", null)!!) }.getOrDefault(ThemeMode.System),
        font = runCatching { FontChoice.valueOf(sp.getString("font", null)!!) }.getOrDefault(FontChoice.Nunito), // older Sans/Serif/Mono values fall back here
        fontSize = sp.getFloat("fontSize", 17f),
        accent = sp.getInt("accent", 0),
        driveEnabled = sp.getBoolean("driveEnabled", false),
        lastNotebook = sp.getString("lastNotebook", null),
        sort = runCatching { NoteSort.valueOf(sp.getString("sort", null)!!) }.getOrDefault(NoteSort.Edited),
        groupByDate = sp.getBoolean("groupByDate", true),
    )

    fun update(fn: (Prefs) -> Prefs) {
        val p = fn(_prefs.value)
        _prefs.value = p
        sp.edit()
            .putString("theme", p.theme.name).putString("font", p.font.name)
            .putFloat("fontSize", p.fontSize).putInt("accent", p.accent)
            .putBoolean("driveEnabled", p.driveEnabled).putString("lastNotebook", p.lastNotebook)
            .putString("sort", p.sort.name).putBoolean("groupByDate", p.groupByDate)
            .apply()
    }
}
