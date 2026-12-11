package app.rch.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.rch.AppContainer
import app.rch.R
import app.rch.RchApp
import app.rch.domain.Sport
import app.rch.ui.theme.NumberFont
import app.rch.ui.theme.SportColors

/** The process-wide [AppContainer]. */
@Composable
fun appContainer(): AppContainer = (LocalContext.current.applicationContext as RchApp).container

@get:StringRes
val Sport.label: Int
    get() = when (this) {
        Sport.RUN -> R.string.sport_run
        Sport.RIDE -> R.string.sport_ride
        Sport.HIKE -> R.string.sport_hike
    }

val Sport.icon: ImageVector
    get() = when (this) {
        Sport.RUN -> Icons.AutoMirrored.Filled.DirectionsRun
        Sport.RIDE -> Icons.AutoMirrored.Filled.DirectionsBike
        Sport.HIKE -> Icons.Filled.Hiking
    }

/** The RCH mark: three rising bars in the sport colors. */
@Composable
fun RchLogo(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Bar(10, SportColors.Run)
            Bar(16, SportColors.Ride)
            Bar(22, SportColors.Hike)
        }
        Text(
            stringResource(R.string.app_name),
            fontFamily = NumberFont,
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            letterSpacing = 2.sp,
        )
    }
}

@Composable
private fun Bar(heightDp: Int, color: androidx.compose.ui.graphics.Color) {
    Box(
        Modifier
            .width(6.dp)
            .height(heightDp.dp)
            .background(color, RoundedCornerShape(2.dp)),
    )
}

/** Big uppercase screen title, as in the design. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineLarge,
        fontSize = 32.sp,
        letterSpacing = 0.5.sp,
    )
}

/** Rounded card with the design's border. */
@Composable
fun RchCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(16.dp),
    ) { content() }
}

/** A tab that a later phase fills in: title and a placeholder card. */
@Composable
fun TabScreen(title: String, placeholder: String, phase: String) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.height(44.dp), contentAlignment = Alignment.CenterStart) { ScreenTitle(title) }
        ComingSoonCard(placeholder, phase)
    }
}

/** Placeholder for a part of a screen that a later phase fills in. */
@Composable
fun ComingSoonCard(text: String, phase: String, modifier: Modifier = Modifier) {
    RchCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.coming_soon).uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 1.sp,
            )
            Text(text, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.size(2.dp))
            Text(phase, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
