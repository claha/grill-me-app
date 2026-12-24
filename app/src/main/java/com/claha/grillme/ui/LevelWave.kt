package com.claha.grillme.ui

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext

private const val STEP_MILLIS = 50L
private const val HISTORY = 120

/**
 * The voice level running outwards from the Stop button on both sides, newest nearest the button.
 * [centreGap] keeps the middle free. With animations removed, the bars stand still and only
 * change in a few coarse steps, so the user can still see that they are being heard.
 */
@Composable
internal fun LevelWave(level: Float, centreGap: Dp, modifier: Modifier = Modifier) {
    val latest by rememberUpdatedState(level.coerceIn(0f, 1f))
    val history = remember { FloatArray(HISTORY) }
    var newest by remember { mutableIntStateOf(0) }
    var still by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        still = currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f
        var previous = 0L
        while (!still) {
            withInfiniteAnimationFrameMillis { now ->
                if (now - previous >= STEP_MILLIS) {
                    previous = now
                    val next = (newest + 1) % HISTORY
                    history[next] = latest
                    newest = next
                }
            }
        }
    }

    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val stroke = 3.dp.toPx()
        val pitch = 7.dp.toPx()
        val start = centreGap.toPx() / 2 + pitch
        val count = ((size.width / 2 - start) / pitch).toInt().coerceIn(0, HISTORY)
        repeat(count) { bar ->
            val loudness = if (still) (latest * 4).roundToInt() / 4f else history[(newest - bar + HISTORY) % HISTORY]
            // The far ends fade into dots, so the wave does not stop abruptly at the screen edge.
            val half = loudness * (1 - bar.toFloat() / count) * (size.height - stroke) / 2
            for (x in listOf(center.x - start - bar * pitch, center.x + start + bar * pitch)) {
                drawLine(color, Offset(x, center.y - half), Offset(x, center.y + half), stroke, StrokeCap.Round)
            }
        }
    }
}
