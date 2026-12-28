package uk.nathanwhite.betasapiens.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CalendarViewDay
import androidx.compose.material.icons.rounded.CalendarViewWeek
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Room
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZonedDateTime
import uk.nathanwhite.betasapiens.data.local.CourseEntity
import uk.nathanwhite.betasapiens.data.local.HomeworkEntity
import uk.nathanwhite.betasapiens.data.preferences.PlannerSettings
import uk.nathanwhite.betasapiens.data.preferences.TimetableView
import uk.nathanwhite.betasapiens.domain.Course
import uk.nathanwhite.betasapiens.domain.CourseSlot
import uk.nathanwhite.betasapiens.domain.HomeworkFiltering
import uk.nathanwhite.betasapiens.domain.HomeworkStatus
import uk.nathanwhite.betasapiens.domain.SchoolClock
import uk.nathanwhite.betasapiens.domain.TimetableLayout

private val GUTTER_WIDTH = 52.dp
private val MIN_DAY_WIDTH = 104.dp
private val BLOCK_GAP = 2.dp

/** Vertical room reserved above the grid for the first hour label, which straddles its line. */
private val HOUR_LABEL_HEADROOM = 8.dp

/**
 * Real school calendar: an hour ruler, one column per day, and every course positioned and sized
 * by its actual duration. Overlapping courses share the column width instead of hiding each other.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableScreen(
    courses: List<CourseEntity>,
    homework: List<HomeworkEntity>,
    planner: PlannerSettings,
    focusEpochDay: Long?,
    onFocusConsumed: () -> Unit,
    onOpenSettings: () -> Unit = {},
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
) {
    val today = rememberToday()
    var anchorEpochDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    var viewKey by rememberSaveable { mutableStateOf(planner.defaultTimetableView.key) }
    var viewChosenByUser by rememberSaveable { mutableStateOf(false) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showOptions by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var detailCourseId by rememberSaveable { mutableStateOf<String?>(null) }

    // Preferences load asynchronously; adopt the stored default view until the user picks one.
    LaunchedEffect(planner.defaultTimetableView) {
        if (!viewChosenByUser) viewKey = planner.defaultTimetableView.key
    }
    // A planning left on "today" follows it the next morning; a date chosen by the user stays put.
    var shownToday by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    LaunchedEffect(today) {
        if (anchorEpochDay == shownToday) anchorEpochDay = today.toEpochDay()
        shownToday = today.toEpochDay()
    }
    LaunchedEffect(focusEpochDay) {
        focusEpochDay?.let { anchorEpochDay = it; query = ""; onFocusConsumed() }
    }

    val view = TimetableView.fromKey(viewKey)
    val anchor = LocalDate.ofEpochDay(anchorEpochDay)
    val domainCourses = remember(courses, planner.showCancelledCourses) {
        courses.map { it.toDomain() }.filter { planner.showCancelledCourses || !it.cancelled }
    }
    val datesWithCourses = remember(domainCourses) { TimetableLayout.datesWithCourses(domainCourses, parisZone) }
    val days = remember(anchor, view, planner.weekStart, planner.showWeekend, datesWithCourses) {
        if (view == TimetableView.WEEK) {
            TimetableLayout.weekDays(anchor, planner.weekStart.dayOfWeek, planner.showWeekend, datesWithCourses)
        } else {
            listOf(anchor)
        }
    }
    val slotsPerDay = remember(domainCourses, days) {
        days.associateWith { TimetableLayout.slotsForDay(domainCourses, it, parisZone) }
    }
    val hours = remember(slotsPerDay, planner.dayStartHour, planner.dayEndHour, planner.autoFitHours) {
        TimetableLayout.visibleHours(
            slotsPerDay.values.flatten(),
            planner.dayStartHour,
            planner.dayEndHour,
            planner.autoFitHours,
        )
    }
    val homeworkPerDay = remember(homework, planner.showHomeworkOnTimetable) {
        if (!planner.showHomeworkOnTimetable) emptyMap()
        // "À rendre" means still to be done: finished work no longer inflates the badge.
        else homework.map { it.toPlanner() }.filter { it.status != HomeworkStatus.DONE && it.status != HomeworkStatus.IGNORED }
            .groupBy { HomeworkFiltering.dueDate(it, parisZone) }
    }

    val matching = remember(domainCourses, query) { if (query.isBlank()) emptyList() else searchCourses(domainCourses, query) }
    Column(Modifier.fillMaxSize()) {
        CompactSchoolSearch(query, { query = it }, "Rechercher un cours", "Réglages de l’emploi du temps", { showOptions = true })
        if (query.isNotBlank()) {
            if (matching.isEmpty()) Text("Aucun cours trouvé.", Modifier.padding(16.dp))
            else LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
                items(matching, key = Course::id) { course ->
                    val date = TimetableLayout.dateOf(course.startAt, parisZone)
                    ListItem(
                        modifier = Modifier.clickable { detailCourseId = course.id },
                        headlineContent = { Text(course.subject) },
                        supportingContent = { Text(listOfNotNull(date.format(fullDayFormat), course.startAt.timeLabel(), course.room, course.teacher, "Annulé".takeIf { course.cancelled }).joinToString(" · ")) },
                    )
                    HorizontalDivider()
                }
            }
        } else {
            val shiftPage: (Int) -> Unit = { delta -> anchorEpochDay = anchorEpochDay + delta }
            val showView: (TimetableView, LocalDate) -> Unit = { chosen, date ->
                viewChosenByUser = true
                viewKey = chosen.key
                anchorEpochDay = date.toEpochDay()
            }
            CalendarPageBand(
                anchor, days, view, shiftPage,
                onPick = { showDatePicker = true },
                onToday = if (today in days) null else ({ anchorEpochDay = today.toEpochDay() }),
                onToggleView = { showView(if (view == TimetableView.WEEK) TimetableView.DAY else TimetableView.WEEK, anchor) },
            )
            RefreshableTab(refreshing, onRefresh) {
                if (courses.isEmpty()) TimetableEmptyState()
                else androidx.compose.runtime.key(anchorEpochDay, view) { CalendarGrid(
                    days = days,
                    slotsPerDay = slotsPerDay,
                    hours = hours,
                    today = today,
                    hourHeight = planner.slotDensity.hourHeightDp.dp,
                    colorBySubject = planner.colorBySubject,
                    nowMinute = rememberMinuteOfDay(planner.showCurrentTimeLine),
                    homeworkCountPerDay = homeworkPerDay.mapValues { it.value.size },
                    onCourse = { detailCourseId = it.id },
                    week = view == TimetableView.WEEK,
                    onPage = shiftPage,
                    onDay = { showView(TimetableView.DAY, it) },
                ) }
            }
        }
    }

    if (showOptions) {
        ModalBottomSheet(onDismissRequest = { showOptions = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            TimetableOptions(
                days, anchor, view,
                onPrevious = { query = ""; anchorEpochDay = anchor.minusDays(if (view == TimetableView.WEEK) 7L else 1L).toEpochDay() },
                onNext = { query = ""; anchorEpochDay = anchor.plusDays(if (view == TimetableView.WEEK) 7L else 1L).toEpochDay() },
                onToday = { query = ""; anchorEpochDay = today.toEpochDay(); showOptions = false },
                onPickDate = { query = ""; showOptions = false; showDatePicker = true },
                onView = { selected -> query = ""; viewChosenByUser = true; viewKey = selected.key; showOptions = false },
                onOpenSettings = { showOptions = false; onOpenSettings() },
                onDone = { showOptions = false },
            )
        }
    }

    if (showDatePicker) {
        PlannerDatePickerDialog(
            initial = anchor,
            title = "Aller à une date",
            onDismiss = { showDatePicker = false },
        ) { picked ->
            anchorEpochDay = picked.toEpochDay()
            showDatePicker = false
        }
    }

    val detail = detailCourseId?.let { id -> domainCourses.firstOrNull { it.id == id } }
    if (detail != null) {
        val sheetState = rememberModalBottomSheetState()
        ModalBottomSheet(onDismissRequest = { detailCourseId = null }, sheetState = sheetState) {
            CourseDetailContent(detail, homeworkPerDay[TimetableLayout.dateOf(detail.startAt, parisZone)]?.size ?: 0)
        }
    }
}

@Composable
private fun CalendarPageBand(
    anchor: LocalDate,
    days: List<LocalDate>,
    view: TimetableView,
    onPage: (Int) -> Unit,
    onPick: () -> Unit,
    /** Null while today is already on screen. */
    onToday: (() -> Unit)?,
    onToggleView: () -> Unit,
) {
    val next by rememberUpdatedState(onPage)
    val week = view == TimetableView.WEEK
    val step = if (week) 7 else 1
    val first = days.firstOrNull() ?: anchor
    val last = days.lastOrNull() ?: anchor
    val caption = if (week) "${first.format(dayMonthFormat)} – ${last.format(dayMonthFormat)}" else anchor.format(fullDayFormat).capitalizeFrench()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp).pointerInput(week) {
            var drag = 0f
            detectHorizontalDragGestures(onDragStart = { drag = 0f }, onHorizontalDrag = { _, amount -> drag += amount }, onDragEnd = {
                val delta = calendarPageDelta(drag, 52.dp.toPx(), week)
                if (delta != 0) next(delta)
            })
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onPage(-step) }) { Icon(Icons.AutoMirrored.Rounded.ArrowBackIos, if (week) "Semaine précédente" else "Jour précédent", Modifier.size(16.dp)) }
        TextButton(onClick = onPick, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
            ShrinkToFitText(caption, style = MaterialTheme.typography.labelLarge)
        }
        IconButton(onClick = { onPage(step) }) { Icon(Icons.AutoMirrored.Rounded.ArrowForwardIos, if (week) "Semaine suivante" else "Jour suivant", Modifier.size(16.dp)) }
        if (onToday != null) IconButton(onClick = onToday) { Icon(Icons.Rounded.Today, "Revenir à aujourd’hui", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) }
        IconButton(onClick = onToggleView) {
            Icon(
                if (week) Icons.Rounded.CalendarViewDay else Icons.Rounded.CalendarViewWeek,
                if (week) "Afficher un seul jour" else "Afficher la semaine", Modifier.size(20.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TimetableOptions(
    days: List<LocalDate>,
    anchor: LocalDate,
    view: TimetableView,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    onPickDate: () -> Unit,
    onView: (TimetableView) -> Unit,
    onOpenSettings: () -> Unit,
    onDone: () -> Unit,
) {
    val title = when {
        view == TimetableView.DAY -> anchor.format(fullDayFormat).capitalizeFrench()
        days.isEmpty() -> anchor.format(monthYearFormat).capitalizeFrench()
        else -> {
            val first = days.first()
            val last = days.last()
            if (first.month == last.month) "${first.dayOfMonth} – ${last.format(dayMonthFormat)}"
            else "${first.format(dayMonthFormat)} – ${last.format(dayMonthFormat)}"
        }
    }
    val subtitle = anchor.year.toString()

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Réglages de l’emploi du temps", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onPrevious) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBackIos,
                    contentDescription = if (view == TimetableView.WEEK) "Semaine précédente" else "Jour précédent",
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(
                Modifier.weight(1f)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClick = onPickDate)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .semantics { contentDescription = "$title, $subtitle. Choisir une date" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ShrinkToFitText(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onNext) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowForwardIos,
                    contentDescription = if (view == TimetableView.WEEK) "Semaine suivante" else "Jour suivant",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                TimetableView.entries.forEachIndexed { index, entry ->
                    SegmentedButton(
                        selected = view == entry,
                        onClick = { onView(entry) },
                        shape = SegmentedButtonDefaults.itemShape(index, TimetableView.entries.size),
                        label = { Text(entry.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onToday) { Text("Aujourd’hui") }
            TextButton(onClick = onPickDate) { Text("Aller à une date") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onOpenSettings) { Text("Réglages avancés") }
            OutlinedButton(onClick = onDone) { Text("Afficher") }
        }
    }
}

@Composable
private fun TimetableEmptyState() {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
            Text("Aucun cours enregistré", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tire vers le bas pour actualiser, ou lance une synchronisation depuis l’accueil. Une fois chargé, l’emploi du temps reste consultable hors ligne.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun CalendarGrid(
    days: List<LocalDate>,
    slotsPerDay: Map<LocalDate, List<CourseSlot>>,
    hours: IntRange,
    today: LocalDate,
    hourHeight: Dp,
    colorBySubject: Boolean,
    /** Minutes since midnight for the current-time line, or -1 when it is turned off. */
    nowMinute: Int,
    homeworkCountPerDay: Map<LocalDate, Int>,
    onCourse: (Course) -> Unit,
    week: Boolean,
    onPage: (Int) -> Unit,
    onDay: (LocalDate) -> Unit,
) {
    val hourList = hours.toList()
    val gridHeight = hourHeight * hourList.size
    // Opens around the current hour when today is shown: at 15:00 the grid used to start at 08:00.
    val firstMinute = if (today in days) SchoolClock.minuteOfDay(ZonedDateTime.now(parisZone)) - 60 - hours.first * 60 else 0
    val initialScroll = with(LocalDensity.current) { (hourHeight * (firstMinute.coerceAtLeast(0) / 60f)).roundToPx() }
    val verticalScroll = rememberScrollState(initialScroll)
    val horizontalScroll = rememberScrollState()
    val currentOnPage by rememberUpdatedState(onPage)
    val outline = MaterialTheme.colorScheme.outlineVariant
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val available = maxWidth - GUTTER_WIDTH
        val evenWidth = if (days.isEmpty()) available else available / days.size
        // One column per day when they all fit; otherwise keep a readable width and scroll sideways.
        val dayWidth = if (days.size == 1) available else maxOf(evenWidth, MIN_DAY_WIDTH)
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.width(GUTTER_WIDTH))
                Row(Modifier.horizontalScroll(horizontalScroll, enabled = false)) {
                    days.forEach { day ->
                        DayHeader(
                            day = day,
                            isToday = day == today,
                            courseCount = slotsPerDay[day]?.size ?: 0,
                            homeworkCount = homeworkCountPerDay[day] ?: 0,
                            compact = landscape || dayWidth < 120.dp,
                            onOpen = if (week) ({ onDay(day) }) else null,
                            modifier = Modifier.width(dayWidth),
                        )
                    }
                }
            }
            HorizontalDivider()
            // The hour labels sit slightly above their line, so the grid needs that much headroom
            // or the very first one ("08:00") is clipped by the divider.
            Row(Modifier.weight(1f).verticalScroll(verticalScroll).padding(top = HOUR_LABEL_HEADROOM)) {
                HourGutter(hourList, hourHeight)
                Row(Modifier.pointerInput(week, horizontalScroll) {
                    var overflow = 0f
                    detectHorizontalDragGestures(onDragStart = { overflow = 0f }, onHorizontalDrag = { _, delta ->
                        val consumed = horizontalScroll.dispatchRawDelta(-delta)
                        val extra = delta + consumed
                        overflow = if (extra == 0f || overflow * extra < 0f) extra else overflow + extra
                    }, onDragEnd = {
                        val page = calendarPageDelta(overflow, 65.dp.toPx(), week)
                        if (page != 0) currentOnPage(page)
                    })
                }.horizontalScroll(horizontalScroll, enabled = false)) {
                    days.forEach { day ->
                        DayColumn(
                            slots = slotsPerDay[day].orEmpty(),
                            hours = hours,
                            hourHeight = hourHeight,
                            gridHeight = gridHeight,
                            width = dayWidth,
                            outline = outline,
                            colorBySubject = colorBySubject,
                            nowMinute = if (day == today) nowMinute else -1,
                            onCourse = onCourse,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayHeader(
    day: LocalDate,
    isToday: Boolean,
    courseCount: Int,
    homeworkCount: Int,
    compact: Boolean,
    /** Opens this day alone, from the week view only. */
    onOpen: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val container = if (isToday) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val description = buildString {
        append(day.format(fullDayFormat))
        if (isToday) append(", aujourd’hui")
        append(", ")
        append(if (courseCount == 0) "aucun cours" else if (courseCount == 1) "1 cours" else "$courseCount cours")
        if (homeworkCount > 0) append(", $homeworkCount devoir${if (homeworkCount > 1) "s" else ""} à rendre")
    }
    Column(
        modifier
            .padding(horizontal = 2.dp, vertical = 4.dp)
            .clip(MaterialTheme.shapes.small)
            .background(container)
            .then(if (onOpen != null) Modifier.clickable(onClickLabel = "Afficher ce jour", onClick = onOpen) else Modifier)
            .heightIn(min = 44.dp)
            .padding(vertical = 4.dp)
            .clearAndSetSemantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            day.format(weekdayShortFormat).capitalizeFrench().trimEnd('.'),
            style = MaterialTheme.typography.labelMedium,
            color = if (isToday) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            day.dayOfMonth.toString(),
            style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.SemiBold,
            color = if (isToday) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        if (homeworkCount > 0) {
            Badge(
                containerColor = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary,
            ) { Text(homeworkCount.toString()) }
        }
    }
}

@Composable
private fun HourGutter(hours: List<Int>, hourHeight: Dp) {
    Column(Modifier.width(GUTTER_WIDTH)) {
        hours.forEach { hour ->
            Box(Modifier.height(hourHeight).fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
                Text(
                    "%02d:00".format(hour),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 6.dp, top = 1.dp).offset(y = (-6).dp),
                )
            }
        }
    }
}

@Composable
private fun DayColumn(
    slots: List<CourseSlot>,
    hours: IntRange,
    hourHeight: Dp,
    gridHeight: Dp,
    width: Dp,
    outline: Color,
    colorBySubject: Boolean,
    nowMinute: Int,
    onCourse: (Course) -> Unit,
) {
    val windowStart = hours.first * 60
    val windowEnd = (hours.last + 1) * 60
    val nowColor = MaterialTheme.colorScheme.error
    Box(
        Modifier
            .width(width)
            .height(gridHeight)
            .drawBehind {
                val hourPx = hourHeight.toPx()
                val stroke = 1.dp.toPx()
                for (index in 0..hours.count()) {
                    val y = index * hourPx
                    drawLine(outline, Offset(0f, y), Offset(size.width, y), stroke)
                }
                for (index in 0 until hours.count()) {
                    val y = index * hourPx + hourPx / 2f
                    drawLine(outline.copy(alpha = 0.35f), Offset(0f, y), Offset(size.width, y), stroke)
                }
                drawLine(outline, Offset(size.width, 0f), Offset(size.width, size.height), stroke)
                if (nowMinute in windowStart until windowEnd) {
                    val y = (nowMinute - windowStart) / 60f * hourPx
                    drawLine(nowColor, Offset(0f, y), Offset(size.width, y), stroke * 2f)
                }
            },
    ) {
        if (slots.isEmpty()) {
            Text(
                "Aucun cours",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp),
            )
        }
        val usableWidth = width - BLOCK_GAP * 2
        slots.forEach { slot ->
            val visibleStart = slot.startMinute.coerceAtLeast(windowStart)
            val visibleEnd = slot.endMinute.coerceAtMost(windowEnd)
            if (visibleEnd <= visibleStart) return@forEach
            val top = hourHeight * ((visibleStart - windowStart) / 60f)
            val blockHeight = (hourHeight * ((visibleEnd - visibleStart) / 60f)).coerceAtLeast(24.dp)
            val columnWidth = usableWidth / slot.columnCount
            CourseBlock(
                slot = slot,
                colorBySubject = colorBySubject,
                modifier = Modifier
                    .offset(x = BLOCK_GAP + columnWidth * slot.column, y = top)
                    .width(columnWidth - BLOCK_GAP)
                    .height(blockHeight),
                onClick = { onCourse(slot.course) },
            )
        }
    }
}

@Composable
private fun CourseBlock(
    slot: CourseSlot,
    colorBySubject: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val cancelled = slot.course.cancelled
    val (container, content) = when {
        cancelled -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        colorBySubject -> subjectTone(slot.course.subject, dark)
        else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    }
    val timeRange = "${slot.course.startAt.timeLabel()} – ${slot.course.endAt.timeLabel()}"
    val description = buildString {
        append(slot.course.subject)
        append(", ")
        append(timeRange)
        slot.course.room?.takeIf { it.isNotBlank() }?.let { append(", salle $it") }
        slot.course.teacher?.takeIf { it.isNotBlank() }?.let { append(", $it") }
        if (cancelled) append(", cours annulé")
        if (slot.continuesBefore) append(", commence la veille")
        if (slot.continuesAfter) append(", se termine le lendemain")
    }
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(container)
            .border(1.dp, content.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 5.dp, vertical = 3.dp)) {
            val height = maxHeight
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    slot.course.subject,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = content,
                    maxLines = if (height >= 62.dp) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (cancelled) TextDecoration.LineThrough else null,
                )
                if (height >= 40.dp) {
                    Text(
                        timeRange,
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (height >= 62.dp) {
                    val detail = if (cancelled) "Annulé"
                    else listOfNotNull(
                        slot.course.room?.takeIf { it.isNotBlank() },
                        slot.course.teacher?.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    if (detail.isNotBlank()) {
                        Text(
                            detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = content.copy(alpha = 0.85f),
                            maxLines = if (height >= 86.dp) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CourseDetailContent(course: Course, homeworkDue: Int) {
    Column(
        Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(course.subject, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            TimetableLayout.dateOf(course.startAt, parisZone).format(fullDayFormat).capitalizeFrench(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(
                onClick = {},
                enabled = false,
                leadingIcon = { Icon(Icons.Rounded.Schedule, null, Modifier.size(18.dp)) },
                label = { Text("${course.startAt.timeLabel()} – ${course.endAt.timeLabel()}") },
            )
            course.room?.takeIf { it.isNotBlank() }?.let {
                AssistChip(
                    onClick = {},
                    enabled = false,
                    leadingIcon = { Icon(Icons.Rounded.Room, null, Modifier.size(18.dp)) },
                    label = { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            course.teacher?.takeIf { it.isNotBlank() }?.let {
                AssistChip(
                    onClick = {},
                    enabled = false,
                    leadingIcon = { Icon(Icons.Rounded.Person, null, Modifier.size(18.dp)) },
                    label = { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
        val minutes = ((course.endAt - course.startAt) / 60_000L).toInt().coerceAtLeast(0)
        Text("Durée : ${minutes / 60} h ${"%02d".format(minutes % 60)}")
        if (course.cancelled) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.EventBusy, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                    Spacer(Modifier.width(10.dp))
                    Text("Ce cours est annulé.", color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }
        if (homeworkDue > 0) {
            Text(
                "$homeworkDue devoir${if (homeworkDue > 1) "s" else ""} à rendre ce jour-là.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
