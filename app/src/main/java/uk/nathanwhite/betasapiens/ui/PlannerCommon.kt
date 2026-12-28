package uk.nathanwhite.betasapiens.ui

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import uk.nathanwhite.betasapiens.data.local.CourseEntity
import uk.nathanwhite.betasapiens.data.local.HomeworkEntity
import uk.nathanwhite.betasapiens.domain.Course
import uk.nathanwhite.betasapiens.domain.HomeworkStatus
import uk.nathanwhite.betasapiens.domain.PlannerHomework
import uk.nathanwhite.betasapiens.domain.SchoolClock

val parisZone: ZoneId = ZoneId.of("Europe/Paris")

val hourMinuteFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.FRANCE)
val weekdayShortFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.FRENCH)
val monthYearFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRENCH)
val dayMonthFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)
val fullDayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)

fun Long.atParis(): java.time.ZonedDateTime = Instant.ofEpochMilli(this).atZone(parisZone)
fun Long.timeLabel(): String = atParis().format(hourMinuteFormat)
fun String.capitalizeFrench(): String = replaceFirstChar { it.titlecase(Locale.FRENCH) }

fun CourseEntity.toDomain(): Course = Course(id, subject, startAt, endAt, room, teacher, cancelled)

fun HomeworkEntity.toPlanner(): PlannerHomework = PlannerHomework(
    id = id,
    title = title,
    description = description,
    subject = subjectId,
    dueAt = dueAt,
    status = runCatching { HomeworkStatus.valueOf(status) }.getOrDefault(HomeworkStatus.TODO),
    progress = progress,
    attachmentCount = attachmentCount,
    addedAt = addedAt,
)

/**
 * Deterministic per-subject tone. Hue comes from the subject name so the same matière keeps its
 * colour across weeks; saturation and lightness are picked per theme so the label always reads.
 */
fun subjectTone(subject: String, dark: Boolean): Pair<Color, Color> {
    val hue = ((subject.trim().lowercase(Locale.FRENCH).hashCode().toLong() and 0xFFFFFFFFL) % 360L).toFloat()
    return if (dark) {
        Color.hsl(hue, 0.34f, 0.26f) to Color.hsl(hue, 0.62f, 0.86f)
    } else {
        Color.hsl(hue, 0.58f, 0.88f) to Color.hsl(hue, 0.72f, 0.24f)
    }
}

/**
 * Text that shrinks until it fits instead of being cut mid-word — the fix behind titles such as
 * "Emploi du temps" previously rendering as "Emploi du".
 */
@Composable
fun ShrinkToFitText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleLarge,
    minScale: Float = 0.7f,
    maxLines: Int = 1,
    color: Color = Color.Unspecified,
) {
    var scale by remember(text, style) { mutableFloatStateOf(1f) }
    Text(
        text = text,
        modifier = modifier,
        style = style.copy(fontSize = style.fontSize * scale, lineHeight = TextUnit.Unspecified),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        color = color,
        softWrap = maxLines > 1,
        onTextLayout = { result ->
            if ((result.hasVisualOverflow || result.didOverflowWidth) && scale > minScale) {
                scale = (scale - 0.05f).coerceAtLeast(minScale)
            }
        },
    )
}

/**
 * Today, recomputed when the date actually changes. The planner is often left open overnight, and
 * a date captured once at composition silently turned "Aujourd’hui" into yesterday.
 */
@Composable
fun rememberToday(zone: ZoneId = parisZone): LocalDate {
    var today by remember { mutableStateOf(LocalDate.now(zone)) }
    LaunchedEffect(zone) {
        while (true) {
            delay(SchoolClock.millisUntilNextMidnight(ZonedDateTime.now(zone)))
            today = LocalDate.now(zone)
        }
    }
    // A timer does not run while the phone sleeps: after a night, the wait above is still pending.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { today = LocalDate.now(zone) }
    return today
}

/**
 * Minutes since midnight, refreshed on each minute boundary so the current-time line moves instead
 * of freezing where it was drawn. Returns -1 while [enabled] is false, and stops the ticker with it.
 */
@Composable
fun rememberMinuteOfDay(enabled: Boolean, zone: ZoneId = parisZone): Int {
    // Structured unconditionally: an early return before `remember` would make the slot layout
    // depend on [enabled]. The ticker itself is what stops when the line is turned off.
    var minute by remember { mutableIntStateOf(SchoolClock.minuteOfDay(ZonedDateTime.now(zone))) }
    LaunchedEffect(enabled, zone) {
        if (!enabled) return@LaunchedEffect
        while (true) {
            delay(SchoolClock.millisUntilNextMinute(ZonedDateTime.now(zone)))
            minute = SchoolClock.minuteOfDay(ZonedDateTime.now(zone))
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { minute = SchoolClock.minuteOfDay(ZonedDateTime.now(zone)) }
    return if (enabled) minute else -1
}

/** Material date picker returning a [LocalDate], used by both planner screens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlannerDatePickerDialog(
    initial: LocalDate,
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String = "Aller à cette date",
    onPick: (LocalDate) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val picked = state.selectedDateMillis
                    ?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                onPick(picked ?: initial)
            }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    ) {
        DatePicker(state = state, title = { Text(title, style = MaterialTheme.typography.titleMedium) })
    }
}
