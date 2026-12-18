package app.rch.ui.medals

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.MilitaryTech
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.rch.R
import app.rch.domain.Medal
import app.rch.domain.MedalBoard
import app.rch.domain.MedalCategory
import app.rch.domain.MedalType
import app.rch.domain.RecordKind
import app.rch.ui.common.Dates
import app.rch.ui.common.EmptyState
import app.rch.ui.common.ProgressLine
import app.rch.ui.common.ScreenTitle
import app.rch.ui.common.appContainer
import app.rch.ui.common.label
import app.rch.ui.record.appLocale
import app.rch.ui.theme.NumberFont
import java.util.Locale

/** Medals (SPEC §8): records of each sport, firsts, streaks, totals and the month's challenges. */
@Composable
fun MedalsScreen(onOpenActivity: (String) -> Unit, onShare: (Medal) -> Unit, onImport: () -> Unit) {
    val records = appContainer().records
    val board by records.board.collectAsStateWithLifecycle()
    val measuring by records.measuring.collectAsStateWithLifecycle()
    MedalsContent(board, measuring, onOpenActivity, onShare, onImport)
}

/** Past challenges shown before "Show all": the last two rows. */
private const val PAST_SHOWN = 8

private enum class Filter(val label: Int, val category: MedalCategory?) {
    ALL(R.string.medals_cat_all, null),
    RECORDS(R.string.medals_cat_records, MedalCategory.RECORDS),
    FIRSTS(R.string.medals_cat_firsts, MedalCategory.FIRSTS),
    STREAKS(R.string.medals_cat_streaks, MedalCategory.STREAKS),
    TOTALS(R.string.medals_cat_totals, MedalCategory.TOTALS),
    CHALLENGES(R.string.medals_cat_challenges, MedalCategory.CHALLENGES),
}

@Composable
fun MedalsContent(
    board: MedalBoard?,
    measuring: Int,
    onOpenActivity: (String) -> Unit,
    onShare: (Medal) -> Unit,
    onImport: () -> Unit,
) {
    val locale = appLocale
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var allPast by rememberSaveable { mutableStateOf(false) }
    var open by remember { mutableStateOf<Medal?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.padding(horizontal = 18.dp).height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            ScreenTitle(stringResource(R.string.tab_medals), Modifier.weight(1f))
            if (board != null && board.earnedCount > 0) {
                Text(
                    stringResource(R.string.medals_earned, board.earnedCount, board.totalCount),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when {
            board == null -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            board.all.none { it.isEarned || it.current > 0 } -> EmptyState(
                Icons.Outlined.MilitaryTech,
                stringResource(R.string.medals_empty_title),
                stringResource(R.string.medals_empty_text),
                Modifier.padding(horizontal = 18.dp),
            ) { FilledTonalButton(onClick = onImport) { Text(stringResource(R.string.import_open)) } }
            else -> {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Filter.entries.forEach { f ->
                        FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(stringResource(f.label)) })
                    }
                }
                if (measuring > 0) {
                    Text(
                        pluralStringResource(R.plurals.medals_measuring, measuring, measuring),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 18.dp),
                    )
                }
                val show = { c: MedalCategory -> filter.category == null || filter.category == c }
                if (show(MedalCategory.RECORDS)) {
                    board.records.forEach { (sport, medals) ->
                        Section(stringResource(R.string.medals_records_sport, stringResource(sport.label).lowercase(locale)), medals, locale) { open = it }
                    }
                }
                if (show(MedalCategory.FIRSTS)) Section(stringResource(R.string.medals_cat_firsts), board.firsts, locale) { open = it }
                if (show(MedalCategory.STREAKS)) Section(stringResource(R.string.medals_cat_streaks), board.streaks, locale) { open = it }
                if (show(MedalCategory.TOTALS)) Section(stringResource(R.string.medals_cat_totals), board.totals, locale) { open = it }
                if (show(MedalCategory.CHALLENGES)) {
                    val month = Dates.month(board.month.atDay(1), locale).lowercase(locale)
                    Section(stringResource(R.string.medals_challenges_month, month), board.challenges, locale) { open = it }
                    if (board.pastChallenges.isNotEmpty()) {
                        val past = board.pastChallenges
                        val shown = if (allPast || past.size <= PAST_SHOWN) past else past.take(PAST_SHOWN)
                        Section(stringResource(R.string.medals_past_challenges), shown, locale, monthAsSub = true) { open = it }
                        if (past.size > PAST_SHOWN) {
                            TextButton(onClick = { allPast = !allPast }, modifier = Modifier.padding(horizontal = 8.dp)) {
                                Text(
                                    if (allPast) stringResource(R.string.medals_show_less)
                                    else stringResource(R.string.medals_show_all, past.size),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    open?.let { medal ->
        MedalSheet(
            medal = medal,
            locale = locale,
            onOpenActivity = { id -> open = null; onOpenActivity(id) },
            onShare = { open = null; onShare(medal) },
            onDismiss = { open = null },
        )
    }
}

@Composable
private fun Section(title: String, medals: List<Medal>, locale: Locale, monthAsSub: Boolean = false, onOpen: (Medal) -> Unit) {
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        medals.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { m ->
                    val sub = if (monthAsSub && m.type is MedalType.Challenge) {
                        Dates.month((m.type as MedalType.Challenge).month.atDay(1), locale)
                    } else {
                        medalSub(m, locale)
                    }
                    MedalCell(m, sub, locale, Modifier.weight(1f)) { onOpen(m) }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun MedalCell(medal: Medal, sub: String, locale: Locale, modifier: Modifier, onClick: () -> Unit) {
    val title = medalTitle(medal.type, locale)
    val state = when {
        medal.isEarned -> stringResource(R.string.medals_earned_state)
        else -> sub
    }
    Column(
        modifier
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "$title: $state" }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MedalBadge(medal, size = 62.dp)
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            sub,
            style = MaterialTheme.typography.labelSmall,
            color = if (medal.isEarned) medalColor(medal.type) else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** One medal up close: when it was earned, how far along, and a record's history. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MedalSheet(medal: Medal, locale: Locale, onOpenActivity: (String) -> Unit, onShare: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MedalBadge(medal, size = 104.dp)
            Text(medalTitle(medal.type, locale), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            val type = medal.type
            if (type is MedalType.Record) {
                Text(
                    stringResource(type.sport.label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val record = medal.record
            val best = record?.best
            when {
                record != null && best != null -> Text(
                    recordValue(record.kind, best.value, locale),
                    fontFamily = NumberFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 40.sp,
                    color = medalColor(type),
                )
                medal.earned != null -> Text(
                    stringResource(R.string.medal_earned_on, Dates.dayMedium(medal.earned.date, locale)),
                    style = MaterialTheme.typography.bodyLarge,
                )
                medal.target > 0 -> {
                    Text(progressText(medal, locale), fontFamily = NumberFont, fontWeight = FontWeight.Medium, fontSize = 24.sp)
                    ProgressLine(medal.progress.toFloat(), medalColor(type), Modifier.padding(horizontal = 24.dp))
                }
            }
            when {
                type is MedalType.Record && type.kind is RecordKind.Fastest -> Hint(stringResource(R.string.medal_record_how))
                type is MedalType.Challenge -> Hint(stringResource(R.string.medal_challenge_how))
            }

            if (record != null && record.history.size > 1) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.medal_history),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.fillMaxWidth(),
                )
                record.history.asReversed().forEachIndexed { i, entry ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenActivity(entry.activityId) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(Dates.dayMedium(entry.date, locale), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(recordValue(record.kind, entry.value, locale), fontFamily = NumberFont, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                medal.earned?.let { e ->
                    OutlinedButton(onClick = { onOpenActivity(e.activityId) }) { Text(stringResource(R.string.medal_open_activity)) }
                }
                if (medal.isEarned) {
                    FilledTonalButton(onClick = onShare) {
                        Icon(Icons.Outlined.Share, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(stringResource(R.string.medal_share))
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/**
 * After an activity that earned medals (SPEC §8.2): they grow in with their ring drawn around them.
 * With animations off in the system settings, Compose skips the motion and shows them at once.
 */
@Composable
fun MedalCelebration(medals: List<Medal>, onShare: (Medal) -> Unit, onDismiss: () -> Unit) {
    val locale = appLocale
    val shown = medals.take(3)
    val scale = remember { Animatable(0.4f) }
    val ring = remember { Animatable(0f) }
    LaunchedEffect(medals) {
        scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
    }
    LaunchedEffect(medals) { ring.animateTo(1f, tween(900)) }
    val record = medals.all { it.type is MedalType.Record }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(if (record) R.string.medal_new_record else R.string.medal_new),
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.scale(scale.value)) {
                    shown.forEach { m ->
                        // Drawn as "on the way" until the ring closes, then earned.
                        val drawing = if (ring.value < 1f) m.copy(earned = null, current = ring.value * 100.0, target = 100.0) else m
                        MedalBadge(drawing, size = if (shown.size == 1) 112.dp else 76.dp)
                    }
                }
                medals.forEach { m ->
                    val type = m.type
                    val sportName = (type as? MedalType.Record)?.let { stringResource(it.sport.label) + " · " }.orEmpty()
                    Text(sportName + medalTitle(type, locale), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    val best = m.record?.best
                    if (m.record != null && best != null) {
                        Text(recordValue(m.record.kind, best.value, locale), fontFamily = NumberFont, fontSize = 22.sp, color = medalColor(type))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.medal_nice)) } },
        dismissButton = if (medals.size == 1) {
            { TextButton(onClick = { onShare(medals.first()) }) { Text(stringResource(R.string.medal_share)) } }
        } else null,
    )
}
