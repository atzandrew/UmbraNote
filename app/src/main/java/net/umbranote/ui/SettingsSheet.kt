package net.umbranote.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import net.umbranote.MainViewModel
import net.umbranote.data.Accents
import net.umbranote.data.FontChoice
import net.umbranote.data.ThemeMode
import net.umbranote.sync.SyncEngine

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(vm: MainViewModel) {
    val c = LocalUmbra.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val status by vm.syncStatus.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        vm.onAuthResult(it.data)
    }
    val systemDark = isSystemInDarkTheme()

    ModalBottomSheet(onDismissRequest = { vm.settingsOpen = false }, containerColor = c.glassStrong, shape = RectangleShape) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Section("Theme")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { m ->
                    val p = palette(m, systemDark, c.accent)
                    val sel = prefs.theme == m
                    val edge by animateColorAsState(if (sel) c.accent else c.faint, label = "themeEdge")
                    Column(
                        Modifier.weight(1f).clip(OptionShape).clickable { vm.updatePrefs { it.copy(theme = m) } },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.fillMaxWidth().height(46.dp).clip(OptionShape).background(p.backdrop)
                                .background(Brush.radialGradient(listOf(p.glows[0], p.glows[0].copy(alpha = 0f))))
                                .background(p.glass)
                                .border(if (sel) 2.dp else 1.dp, edge, OptionShape),
                            contentAlignment = Alignment.Center,
                        ) { Text("Aa", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                        Text(m.label, color = if (sel) c.accent else c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }

            Section("Accent")
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Accents.forEachIndexed { i, col ->
                    val ring by animateDpAsState(if (prefs.accent == i) 3.dp else 0.dp, spring(dampingRatio = 0.5f), label = "ring")
                    // Drawn, not clipped + bordered: a 0dp border still paints a hairline, which made
                    // every unselected swatch look scratchy on dark themes.
                    Box(
                        Modifier.size(34.dp).clip(CircleShape)
                            .clickable { vm.updatePrefs { it.copy(accent = i) } }
                            .drawBehind {
                                val r = size.minDimension / 2f
                                val ringPx = ring.toPx()
                                if (ringPx > 0.5f) drawCircle(c.text, r - ringPx / 2f, style = Stroke(ringPx))
                                val gap = if (ringPx > 0.5f) 2.dp.toPx() else 0f
                                drawCircle(col, r - ringPx - gap)
                            },
                    )
                }
            }

            Section("Font")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FontChoice.entries.forEach { f ->
                    val fam = familyFor(f)
                    Choice(f.label, prefs.font == f, Modifier.weight(1f), fam, size = 18.sp) { vm.updatePrefs { it.copy(font = f) } }
                }
            }

            Section("Text size  ·  ${prefs.fontSize.roundToInt()}")
            Slider(
                value = prefs.fontSize, onValueChange = { v -> vm.updatePrefs { it.copy(fontSize = v.roundToInt().toFloat()) } },
                valueRange = 13f..26f, steps = 12,
                colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent),
            )
            Text(
                "The quick brown fox jumps over the lazy dog.", color = c.text, fontSize = prefs.fontSize.sp,
                fontFamily = LocalUmbraType.current.family,
            )

            Spacer(Modifier.height(8.dp))
            Section("Google Drive")
            val line = when (val s = status) {
                SyncEngine.Status.Off -> "Not connected. Notes stay on this device."
                SyncEngine.Status.Running -> "Syncing…"
                is SyncEngine.Status.Done -> if (s.at > 0) "Synced ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(s.at))}" else "Connected"
                is SyncEngine.Status.Failed -> "Sync failed: ${s.message}"
                SyncEngine.Status.NeedsSignIn -> "Google needs you to sign in again."
            }
            Text(line, color = c.muted, fontSize = 14.sp)
            vm.authError?.let { Text(it, color = c.danger, fontSize = 14.sp) }
            Text(
                "Notes are saved as Markdown files in My Drive › UmbraNote, one folder per notebook.",
                color = c.muted, fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!prefs.driveEnabled || status == SyncEngine.Status.NeedsSignIn) {
                    Button(
                        onClick = { scope.launch { vm.connectDrive()?.let { authLauncher.launch(IntentSenderRequest.Builder(it).build()) } } },
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent),
                    ) { Text("Connect Google Drive") }
                } else {
                    Button(onClick = { vm.syncNow() }, colors = ButtonDefaults.buttonColors(containerColor = c.accent)) { Text("Sync now") }
                    OutlinedButton(onClick = { vm.disconnectDrive() }) { Text("Disconnect", color = c.muted) }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    val c = LocalUmbra.current
    Text(title.uppercase(), color = c.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Choice(
    label: String, selected: Boolean, modifier: Modifier, family: FontFamily? = null,
    size: TextUnit = 13.sp, onClick: () -> Unit,
) {
    val c = LocalUmbra.current
    val bg by animateColorAsState(if (selected) c.accent else c.faint.copy(alpha = 0.5f), label = "choice")
    val fg by animateColorAsState(if (selected) (if (c.dark) Color.Black else Color.White) else c.text, label = "choiceFg")
    Box(
        modifier.clip(OptionShape).background(bg).clickable(onClick = onClick).padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = fg, fontSize = size, fontFamily = family, maxLines = 1) }
}
