package app.rch.ui.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.rch.BuildConfig
import app.rch.R

/** The legal pages (play/site in the repository, served by GitHub Pages). */
object Legal {
    val terms: String get() = "${BuildConfig.LEGAL_BASE_URL}/terms.html"
    val privacy: String get() = "${BuildConfig.LEGAL_BASE_URL}/privacy-policy.html"
}

/** Opens [url] in the browser; a short message when the phone has no app for it. */
fun Context.openLink(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.legal_open_failed, Toast.LENGTH_SHORT).show()
    }
}

/** "By continuing, you accept the terms of use and the privacy policy.", both as links. */
@Composable
fun legalNotice(): AnnotatedString {
    val context = LocalContext.current
    val template = stringResource(R.string.signin_legal)
    val links = listOf(
        "%1\$s" to (stringResource(R.string.signin_legal_terms) to Legal.terms),
        "%2\$s" to (stringResource(R.string.signin_legal_privacy) to Legal.privacy),
    )
    val style = TextLinkStyles(
        SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline),
    )
    return buildAnnotatedString {
        var at = 0
        links.map { (placeholder, link) -> template.indexOf(placeholder) to link }
            .filter { it.first >= 0 }
            .sortedBy { it.first }
            .forEach { (index, link) ->
                val (text, url) = link
                append(template.substring(at, index))
                withLink(LinkAnnotation.Clickable(url, style) { context.openLink(url) }) { append(text) }
                at = index + 4 // "%1$s"
            }
        append(template.substring(at))
    }
}

private data class Notice(val name: String, val holder: String, val license: String, val url: String)

private val NOTICES = listOf(
    Notice("Oswald", "© 2016 The Oswald Project Authors", "SIL Open Font License 1.1", "https://openfontlicense.org"),
    Notice("MapLibre Native", "© MapLibre contributors", "BSD 2-Clause", "https://github.com/maplibre/maplibre-native/blob/main/LICENSE.md"),
    Notice("OpenFreeMap", "© OpenFreeMap", "MIT", "https://openfreemap.org"),
    Notice("OpenMapTiles", "© OpenMapTiles", "BSD 3-Clause, CC BY 4.0", "https://openmaptiles.org"),
    Notice("OpenStreetMap", "© OpenStreetMap contributors", "Open Database License", "https://www.openstreetmap.org/copyright"),
    Notice("Android Jetpack: Compose, Room, WorkManager", "© The Android Open Source Project", "Apache License 2.0", "https://www.apache.org/licenses/LICENSE-2.0"),
    Notice("Kotlin, kotlinx.coroutines, kotlinx.serialization", "© JetBrains s.r.o. and contributors", "Apache License 2.0", "https://www.apache.org/licenses/LICENSE-2.0"),
    Notice("Firebase Android SDK", "© Google LLC", "Apache License 2.0", "https://github.com/firebase/firebase-android-sdk"),
    Notice("Google Play services", "© Google LLC", "Android Software Development Kit License", "https://developer.android.com/studio/terms"),
)

/** The free projects RCH is made with (fonts, maps, libraries), each linking to its license. */
@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.legal_licenses)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.legal_licenses_text), Modifier.padding(bottom = 8.dp))
                NOTICES.forEach { notice ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { context.openLink(notice.url) }
                            .padding(vertical = 8.dp),
                    ) {
                        Text(notice.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            "${notice.holder} · ${notice.license}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}
