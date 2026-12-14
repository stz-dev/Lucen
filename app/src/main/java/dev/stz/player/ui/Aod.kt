package dev.stz.player.ui

import dev.stz.player.shows
import dev.stz.player.Element
import dev.stz.player.library.activeLine
import dev.stz.player.library.Lyrics
import dev.stz.player.library.Track
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Schedule
import android.view.HapticFeedbackConstants
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.detectTapGestures
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dateFormat = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.forLanguageTag("ru"))

/** Seconds of no touch before the screen dims. */
private const val DIM_AFTER_MS = 10_000L

/** Screen brightness while dimmed: low, yet the clock and the words stay readable. */
private const val DIM_BRIGHTNESS = 0.12f

/**
 * The clock screen: the screen stays on, the system bars hide, and only the time, the cover and
 * the song are left. After ten seconds it dims to black like an always-on display, lowers the
 * brightness and drifts slowly so that nothing burns in. A touch wakes it; back leaves it.
 */
@Composable
fun AodScreen(model: PlayerViewModel, state: PlayerUiState, lyrics: Boolean = false, onExit: () -> Unit) {
    val activity = LocalActivity.current
    val view = LocalView.current
    var dim by remember { mutableStateOf(false) }
    var touches by remember { mutableIntStateOf(0) }
    // Opened from the lyrics, it shows the words; the button at the top switches.
    var words by rememberSaveable { mutableStateOf(lyrics) }
    LaunchedEffect(touches) {
        dim = false
        delay(DIM_AFTER_MS)
        dim = true
    }

    DisposableEffect(Unit) {
        view.keepScreenOn = true
        val window = activity?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            view.keepScreenOn = false
            bars?.show(WindowInsetsCompat.Type.systemBars())
            if (window != null) {
                window.attributes = window.attributes.apply {
                    screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
            }
        }
    }
    LaunchedEffect(dim) {
        val window = activity?.window ?: return@LaunchedEffect
        window.attributes = window.attributes.apply {
            screenBrightness = if (dim) DIM_BRIGHTNESS else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }
    BackHandler(onBack = onExit)

    // Drifts a little every 40 seconds while dimmed, so no pixel stays lit in one place.
    var driftX by remember { mutableIntStateOf(0) }
    var driftY by remember { mutableIntStateOf(0) }
    LaunchedEffect(dim) {
        if (!dim) {
            driftX = 0
            driftY = 0
            return@LaunchedEffect
        }
        while (true) {
            delay(40_000)
            driftX = Random.nextInt(-24, 25)
            driftY = Random.nextInt(-40, 41)
        }
    }
    val x by animateFloatAsState(driftX.toFloat(), tween(4_000), label = "driftX")
    val y by animateFloatAsState(driftY.toFloat(), tween(4_000), label = "driftY")
    val dark by animateFloatAsState(if (dim) 1f else 0f, tween(1_200), label = "dim")

    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(1_000L - System.currentTimeMillis() % 1_000L)
        }
    }
    val progress = model.progress.collectAsState()
    val track = state.current
    val colors = MaterialTheme.colorScheme
    // Dimmed, the words stay a light grey: readable at low brightness, not glaring.
    val text = lerp(colors.onSurface, Color(0xFFE2E2E2), dark)
    val hold by rememberUpdatedState(dim)
    val prefs = LocalPrefs.current

    Box(
        Modifier
            .fillMaxSize()
            .background(lerp(colors.background, Color.Black, dark))
            // Drags stay here, so they do not pull the player down behind.
            .pointerInput(Unit) { detectDragGestures { change, _ -> change.consume() } }
            // Dimmed, a tap does nothing, so a pocket or a passing hand does not wake it;
            // holding the screen does. Awake, any touch keeps it awake.
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { if (!hold) touches++ },
                    onLongPress = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        touches++
                    },
                )
            },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .offset(x.dp, y.dp)
                .graphicsLayer { alpha = 1f - 0.12f * dark },
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (words) {
                Text(now.format(clockFormat), color = text, fontSize = 40.sp, fontWeight = FontWeight.Light)
                Spacer(Modifier.height(24.dp))
                AodLyrics(model, track, progress.value.positionMs, text, Modifier.weight(1f, fill = false))
                Spacer(Modifier.height(24.dp))
                if (prefs.shows(Element.AOD_TITLE)) Text(
                    listOfNotNull(track?.title, track?.artist).joinToString(" · "),
                    Modifier.padding(horizontal = 32.dp),
                    color = text.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(now.format(clockFormat), color = text, fontSize = 96.sp, fontWeight = FontWeight.Light)
                if (prefs.shows(Element.AOD_DATE)) {
                    Text(now.format(dateFormat), color = text, style = MaterialTheme.typography.titleMedium)
                }
                if (prefs.shows(Element.AOD_COVER)) {
                    Spacer(Modifier.height(40.dp))
                    Artwork(track, Modifier.size(168.dp).graphicsLayer { alpha = 1f - 0.25f * dark }, 28.dp, ART_LARGE)
                }
                if (prefs.shows(Element.AOD_TITLE)) {
                Spacer(Modifier.height(20.dp))
                Text(
                    track?.title.orEmpty(),
                    Modifier.padding(horizontal = 32.dp),
                    color = text,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    track?.artist.orEmpty(),
                    color = text.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                )
                }
            }
            if (prefs.shows(Element.AOD_PROGRESS)) {
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { progress.value.positionMs.toFloat() / progress.value.durationMs.coerceAtLeast(1) },
                modifier = Modifier.width(220.dp),
                color = lerp(colors.primary, Color(0xFFB8B8B8), dark),
                trackColor = text.copy(alpha = 0.25f),
            )
            }
            AnimatedVisibility(!dim && prefs.shows(Element.AOD_BUTTONS), enter = fadeIn(), exit = fadeOut()) {
                Row(
                    Modifier.padding(top = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(model::previous) { Icon(Icons.Rounded.SkipPrevious, "Назад", Modifier.size(32.dp)) }
                    FilledIconButton(model::togglePlay, Modifier.size(64.dp)) {
                        Icon(
                            if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            "Играть или пауза",
                            Modifier.size(36.dp),
                        )
                    }
                    IconButton(model::next) { Icon(Icons.Rounded.SkipNext, "Вперёд", Modifier.size(32.dp)) }
                }
            }
        }
        AnimatedVisibility(!dim, Modifier.align(Alignment.TopStart).systemBarsPadding().padding(12.dp), enter = fadeIn(), exit = fadeOut()) {
            IconButton({ words = !words; touches++ }) {
                Icon(
                    if (words) Icons.Rounded.Schedule else Icons.Rounded.Lyrics,
                    if (words) "Показать часы" else "Показать текст песни",
                )
            }
        }
        AnimatedVisibility(!dim, Modifier.align(Alignment.TopEnd).systemBarsPadding().padding(12.dp), enter = fadeIn(), exit = fadeOut()) {
            IconButton(onExit) { Icon(Icons.Rounded.Close, "Выйти из экрана с часами") }
        }
    }
}

/** The line being sung, large, with the one before and the two after it fainter. */
@Composable
private fun AodLyrics(model: PlayerViewModel, track: Track?, positionMs: Long, color: Color, modifier: Modifier) {
    val version by model.lyricsVersion.collectAsState()
    val lyrics by produceState<Lyrics?>(null, track?.id, version) {
        value = null
        value = track?.let { model.lyrics(it).first }
    }
    val shown = lyrics
    Column(modifier.padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            shown == null -> Text("Текста нет", color = color.copy(alpha = 0.6f), style = MaterialTheme.typography.titleLarge)
            !shown.synced -> Text(
                shown.plain.orEmpty(),
                color = color,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                maxLines = 8,
                overflow = TextOverflow.Ellipsis,
            )
            else -> {
                val at = activeLine(shown.lines, positionMs)
                for (k in at - 1..at + 2) {
                    val line = shown.lines.getOrNull(k)?.text ?: continue
                    if (line.isBlank()) continue
                    val current = k == at
                    Text(
                        line,
                        Modifier.padding(vertical = 6.dp),
                        color = color.copy(alpha = if (current) 1f else 0.45f),
                        fontSize = if (current) 30.sp else 20.sp,
                        lineHeight = if (current) 36.sp else 26.sp,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
