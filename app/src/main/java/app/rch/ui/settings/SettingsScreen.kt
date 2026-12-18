package app.rch.ui.settings

import android.app.Activity
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.Copyright
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rch.AppLocale
import app.rch.BuildConfig
import app.rch.R
import app.rch.data.Account
import app.rch.data.PrivacyZone
import app.rch.data.ThemeMode
import app.rch.data.WeightInput
import app.rch.data.attempt
import app.rch.data.messageRes
import app.rch.ui.common.Avatar
import app.rch.ui.common.Legal
import app.rch.ui.common.LicensesDialog
import app.rch.ui.common.appContainer
import app.rch.ui.common.formatKg
import app.rch.ui.common.openLink
import app.rch.ui.record.BatteryGuideDialog
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onImport: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val container = appContainer()
    val settings = container.settings
    val theme by settings.theme.collectAsStateWithLifecycle()
    val profile by container.profile.profile.collectAsStateWithLifecycle()
    val account by container.auth.account.collectAsStateWithLifecycle(Account.Loading)
    val name = profile?.displayName?.ifBlank { null } ?: (account as? Account.SignedIn)?.name.orEmpty()

    var dialog by remember { mutableStateOf(Dialog.NONE) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            // Account
            ListItem(
                headlineContent = { Text(name.ifBlank { stringResource(R.string.settings_account) }) },
                supportingContent = { (account as? Account.SignedIn)?.email?.let { Text(it) } },
                leadingContent = { Avatar(name, Modifier.size(40.dp)) },
                colors = rowColors(),
            )

            Section(R.string.settings_section_activities)
            SettingRow(
                Icons.Outlined.MonitorWeight,
                stringResource(R.string.settings_weight),
                profile?.weightKg?.let { stringResource(R.string.unit_kg, formatKg(it)) } ?: stringResource(R.string.settings_weight_none),
                onClick = { dialog = Dialog.WEIGHT }.takeIf { profile != null },
            )
            SettingRow(
                Icons.Outlined.Shield,
                stringResource(R.string.settings_privacy_zone),
                profile?.let { privacyZoneLabel(it.privacyZoneM) + " · " + stringResource(R.string.settings_privacy_zone_text) }
                    ?: stringResource(R.string.settings_privacy_zone_text),
                onClick = { dialog = Dialog.ZONE }.takeIf { profile != null },
            )
            SettingRow(Icons.Outlined.FileDownload, stringResource(R.string.import_open), stringResource(R.string.import_open_text), onClick = onImport)
            SettingRow(
                Icons.Outlined.BatteryAlert,
                stringResource(R.string.settings_battery),
                stringResource(R.string.settings_battery_text),
            ) { dialog = Dialog.BATTERY }

            Section(R.string.settings_section_app)
            SettingRow(Icons.Outlined.Language, stringResource(R.string.settings_language), languageLabel(AppLocale.current(context))) {
                dialog = Dialog.LANGUAGE
            }
            SettingRow(Icons.Outlined.DarkMode, stringResource(R.string.settings_theme), stringResource(theme.label)) {
                dialog = Dialog.THEME
            }
            SettingRow(Icons.Outlined.Description, stringResource(R.string.legal_terms), null) { context.openLink(Legal.terms) }
            SettingRow(Icons.Outlined.PrivacyTip, stringResource(R.string.legal_privacy), null) { context.openLink(Legal.privacy) }
            SettingRow(Icons.Outlined.Copyright, stringResource(R.string.legal_licenses), null) { dialog = Dialog.LICENSES }
            SettingRow(Icons.Outlined.Info, stringResource(R.string.settings_version), BuildConfig.VERSION_NAME, onClick = null)

            Section(R.string.settings_account)
            SettingRow(Icons.AutoMirrored.Outlined.Logout, stringResource(R.string.sign_out), null) { dialog = Dialog.SIGN_OUT }
            SettingRow(
                Icons.Outlined.DeleteForever,
                stringResource(R.string.delete_account),
                null,
                tint = MaterialTheme.colorScheme.error,
            ) { dialog = Dialog.DELETE }
            Spacer(Modifier.height(24.dp))
        }
    }

    when (dialog) {
        Dialog.NONE -> Unit
        Dialog.BATTERY -> BatteryGuideDialog(onDismiss = { dialog = Dialog.NONE })
        Dialog.LICENSES -> LicensesDialog(onDismiss = { dialog = Dialog.NONE })
        Dialog.LANGUAGE -> ChoiceDialog(
            title = stringResource(R.string.settings_language),
            options = AppLocale.choices,
            selected = AppLocale.current(context),
            label = { languageLabel(it) },
            onSelect = { tag ->
                dialog = Dialog.NONE
                if (activity != null) AppLocale.set(activity, settings, tag)
            },
            onDismiss = { dialog = Dialog.NONE },
        )
        Dialog.THEME -> ChoiceDialog(
            title = stringResource(R.string.settings_theme),
            options = ThemeMode.entries,
            selected = theme,
            label = { stringResource(it.label) },
            onSelect = {
                dialog = Dialog.NONE
                settings.setTheme(it)
            },
            onDismiss = { dialog = Dialog.NONE },
        )
        Dialog.ZONE -> ChoiceDialog(
            title = stringResource(R.string.settings_privacy_zone),
            text = stringResource(R.string.privacy_zone_dialog_text),
            options = PrivacyZone.choices,
            selected = profile?.privacyZoneM ?: PrivacyZone.DEFAULT,
            label = { privacyZoneLabel(it) },
            onSelect = {
                dialog = Dialog.NONE
                container.profile.setPrivacyZone(it)
            },
            onDismiss = { dialog = Dialog.NONE },
        )
        Dialog.WEIGHT -> WeightDialog(
            initial = profile?.weightKg,
            onSave = { kg ->
                container.profile.setWeight(kg)
                dialog = Dialog.NONE
            },
            onDismiss = { dialog = Dialog.NONE },
        )
        Dialog.SIGN_OUT -> SignOutDialog(
            check = { container.activities.sendBeforeSignOut() },
            onSignOut = {
                dialog = Dialog.NONE
                // Outlives this screen, which disappears as soon as the session is gone.
                container.applicationScope.launch { container.account.signOut(container.application) }
            },
            onDismiss = { dialog = Dialog.NONE },
        )
        Dialog.DELETE -> DeleteAccountDialog(
            onDelete = {
                // Outlives this screen, so the deletion is never left half done.
                val act = activity
                if (act == null) {
                    Result.success(false)
                } else {
                    container.applicationScope.async { attempt { container.account.deleteAccount(act) } }.await()
                }
            },
            onDone = { dialog = Dialog.NONE },
        )
    }
}

private enum class Dialog { NONE, LANGUAGE, THEME, ZONE, WEIGHT, BATTERY, LICENSES, SIGN_OUT, DELETE }

/** Saved on the phone at once; Firestore sends it to the server when it can. */
/** Sign-out after checking that every activity reached the server (SPEC §11); warns if not. */
@Composable
private fun SignOutDialog(check: suspend () -> Int, onSignOut: () -> Unit, onDismiss: () -> Unit) {
    var unsent by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) { unsent = check() }
    val warn = (unsent ?: 0) > 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sign_out_title)) },
        text = {
            when (val n = unsent) {
                null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.sign_out_checking))
                }
                0 -> Text(stringResource(R.string.sign_out_text))
                else -> Text(pluralStringResource(R.plurals.sign_out_unsent, n, n))
            }
        },
        confirmButton = {
            TextButton(onClick = onSignOut, enabled = unsent != null) {
                Text(
                    stringResource(if (warn) R.string.sign_out_anyway else R.string.sign_out),
                    color = if (warn) MaterialTheme.colorScheme.error else Color.Unspecified,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun WeightDialog(initial: Double?, onSave: (Double?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial?.let { formatKg(it) }.orEmpty()) }
    val input = WeightInput.parse(text)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_weight)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.weight_dialog_text))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(6) },
                    singleLine = true,
                    suffix = { Text(stringResource(R.string.unit_kg_symbol)) },
                    isError = input == WeightInput.Invalid && text.isNotBlank(),
                    supportingText = {
                        if (input == WeightInput.Invalid) Text(stringResource(R.string.weight_invalid))
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = input != WeightInput.Invalid,
                onClick = { onSave((input as? WeightInput.Valid)?.kg) },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun DeleteAccountDialog(onDelete: suspend () -> Result<Boolean>, onDone: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    var errorRes by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!busy) onDone() },
        icon = { Icon(Icons.Outlined.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.delete_account_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.delete_account_text))
                if (errorRes != 0) Text(stringResource(errorRes), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        errorRes = 0
                        // On success the app returns to the sign-in screen by itself; false means
                        // the user closed Google's account picker, so the dialog just stays.
                        onDelete().onFailure { errorRes = it.messageRes() }
                        busy = false
                    }
                },
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDone) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private val ThemeMode.label: Int
    get() = when (this) {
        ThemeMode.DARK -> R.string.theme_dark
        ThemeMode.LIGHT -> R.string.theme_light
        ThemeMode.SYSTEM -> R.string.theme_system
    }

@Composable
private fun languageLabel(tag: String): String = when (tag) {
    AppLocale.ENGLISH -> stringResource(R.string.language_en)
    AppLocale.SERBIAN_CYRILLIC -> stringResource(R.string.language_sr)
    AppLocale.SERBIAN_LATIN -> stringResource(R.string.language_sr_latn)
    else -> stringResource(R.string.language_system)
}

@Composable
private fun privacyZoneLabel(meters: Int): String = when {
    meters == 0 -> stringResource(R.string.privacy_zone_off)
    meters % 1000 == 0 -> stringResource(R.string.unit_km_int, meters / 1000)
    else -> stringResource(R.string.unit_m, meters)
}

@Composable
private fun rowColors() = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background)

@Composable
private fun Section(@StringRes title: Int) {
    HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Text(
        stringResource(title).uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    title: String,
    value: String?,
    tint: Color = Color.Unspecified,
    onClick: (() -> Unit)?,
) {
    ListItem(
        headlineContent = { Text(title, color = if (tint == Color.Unspecified) Color.Unspecified else tint) },
        supportingContent = value?.let { { Text(it) } },
        leadingContent = { Icon(icon, contentDescription = null, tint = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else tint) },
        colors = rowColors(),
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    text: String? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup()) {
                if (text != null) {
                    Text(text, Modifier.padding(bottom = 8.dp))
                }
                options.forEach { option ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = option == selected, role = Role.RadioButton, onClick = { onSelect(option) })
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == selected, onClick = null)
                        Box(Modifier.padding(start = 12.dp)) { Text(label(option)) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}
