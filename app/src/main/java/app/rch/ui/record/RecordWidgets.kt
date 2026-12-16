package app.rch.ui.record

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rch.R
import app.rch.tracking.GpsSignal
import app.rch.ui.theme.NumberFont
import kotlinx.coroutines.launch
import java.util.Locale

/** The app language's locale, for numbers (5,84 or 5.84). */
val appLocale: Locale
    @Composable @ReadOnlyComposable
    get() = LocalConfiguration.current.locales[0]

/** A number with its label under it; [unit] is shown small after the number. */
@Composable
fun Metric(
    value: String,
    @StringRes label: Int,
    modifier: Modifier = Modifier,
    unit: String? = null,
    size: TextUnit = 30.sp,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontFamily = NumberFont, fontWeight = FontWeight.SemiBold, fontSize = size, maxLines = 1)
            if (unit != null) {
                Text(
                    " $unit",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 5.dp),
                    maxLines = 1,
                )
            }
        }
        Text(
            stringResource(label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/** GPS state as a small chip: searching, weak or ready. */
@Composable
fun GpsChip(signal: GpsSignal, modifier: Modifier = Modifier) {
    val (text, color) = when (signal) {
        GpsSignal.SEARCHING -> R.string.gps_searching to MaterialTheme.colorScheme.onSurfaceVariant
        GpsSignal.WEAK -> R.string.gps_weak to WEAK_COLOR
        GpsSignal.GOOD -> R.string.gps_good to GOOD_COLOR
    }
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                if (signal == GpsSignal.GOOD) Icons.Filled.GpsFixed else Icons.Filled.GpsNotFixed,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(16.dp),
            )
            Text(stringResource(text), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * A round button that acts only after it is held for [holdMs] (finishing, unlocking), so a touch
 * in a pocket can't end a recording. TalkBack users get a plain action.
 */
@Composable
fun HoldButton(
    label: String,
    color: Color,
    contentColor: Color,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 76.dp,
    holdMs: Int = 1_200,
    content: @Composable () -> Unit,
) {
    val confirm by rememberUpdatedState(onConfirm)
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        modifier
            .size(size)
            .semantics {
                role = Role.Button
                contentDescription = label
                onClick(label) { confirm(); true }
            }
            .pointerInput(holdMs) {
                detectTapGestures(onPress = {
                    val hold = scope.launch {
                        progress.snapTo(0f)
                        progress.animateTo(1f, tween(holdMs, easing = LinearEasing))
                        confirm()
                        progress.snapTo(0f)
                    }
                    tryAwaitRelease()
                    if (hold.isActive) {
                        hold.cancel()
                        scope.launch { progress.animateTo(0f, tween(200)) }
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = CircleShape, color = color, contentColor = contentColor, modifier = Modifier.fillMaxSize().padding(6.dp)) {
            Box(contentAlignment = Alignment.Center) { content() }
        }
        CircularProgressIndicator(
            progress = { progress.value },
            modifier = Modifier.fillMaxSize(),
            color = color,
            strokeWidth = 4.dp,
            trackColor = Color.Transparent,
        )
    }
}

private val GOOD_COLOR = Color(0xFF3BE08A)
private val WEAK_COLOR = Color(0xFFFFB020)
