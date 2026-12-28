package uk.nathanwhite.betasapiens.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.nathanwhite.betasapiens.data.preferences.HomeworkGrouping
import uk.nathanwhite.betasapiens.data.preferences.HomeworkSort

class HomeworkFilteringTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val today = LocalDate.of(2024, 8, 20)

    private fun homework(
        id: String,
        title: String = "Exercices",
        subject: String = "Maths",
        due: LocalDate = today,
        status: HomeworkStatus = HomeworkStatus.TODO,
        description: String = "",
        attachments: Int = 0,
        addedAt: Long = 0,
    ) = PlannerHomework(
        id = id,
        title = title,
        description = description,
        subject = subject,
        dueAt = due.atTime(8, 0).atZone(zone).toInstant().toEpochMilli(),
        status = status,
        attachmentCount = attachments,
        addedAt = addedAt,
    )

    private val catalogue = listOf(
        homework("1", "Équations", "Maths", today, addedAt = 30),
        homework("2", "Dissertation", "Français", today.plusDays(2), description = "Sur Zola", addedAt = 20),
        homework("3", "Exposé", "Histoire", today.minusDays(3), status = HomeworkStatus.TODO, addedAt = 10),
        homework("4", "Révisions", "Maths", today.plusDays(1), status = HomeworkStatus.DONE, attachments = 2, addedAt = 40),
        homework("5", "Rapport", "Physique", today.plusDays(10), status = HomeworkStatus.STARTED, addedAt = 50),
    )

    private fun filter(filters: HomeworkFilters) =
        HomeworkFiltering.apply(catalogue, filters, today, zone, DayOfWeek.MONDAY).map { it.id }

    @Test fun withoutFiltersEverythingStillDueIsKept() {
        assertEquals(listOf("1", "2", "4", "5"), filter(HomeworkFilters()))
        assertTrue(HomeworkFilters().isDefault)
        assertEquals(0, HomeworkFilters().activeCount)
    }

    @Test fun searchLooksAtTitleSubjectAndDescription() {
        assertEquals(listOf("2"), filter(HomeworkFilters(query = "zola")))
        assertEquals(listOf("1", "4"), filter(HomeworkFilters(query = "maths")))
        // "Exposé" is due three days ago: only the explicit history finds it.
        assertEquals(listOf("3"), filter(HomeworkFilters(query = "expos", range = DueRange.ALL)))
    }

    /** Searching from the default list must never bring past school dates back. */
    @Test fun defaultSearchNeverResurrectsPastDates() {
        assertEquals(emptyList<String>(), filter(HomeworkFilters(query = "expos")))
        assertEquals(emptyList<String>(), filter(HomeworkFilters(query = "histoire")))
    }

    /** Regression: "Cette semaine" on a Tuesday still listed Monday's (past) work. */
    @Test fun thisWeekStartsAtTodayRatherThanAtThePastWeekStart() {
        val monday = dueAtParis(LocalDate.of(2024, 8, 19), 8)
        val tuesday = dueAtParis(today, 8)
        val sunday = dueAtParis(LocalDate.of(2024, 8, 25), 8)
        val nextMonday = dueAtParis(LocalDate.of(2024, 8, 26), 8)
        val kept = HomeworkFiltering.apply(
            listOf(monday, tuesday, sunday, nextMonday), HomeworkFilters(range = DueRange.THIS_WEEK), today, zone, DayOfWeek.MONDAY,
        ).map { it.id }
        assertEquals(listOf(tuesday.id, sunday.id), kept)
    }

    @Test fun subjectStatusAndSearchCombine() {
        val combined = HomeworkFilters(
            query = "r",
            subjects = setOf("Maths", "Physique"),
            statuses = setOf(HomeworkStatus.STARTED),
        )
        assertEquals(listOf("5"), filter(combined))
        assertEquals(3, combined.activeCount)
        assertFalse(combined.isDefault)
    }

    @Test fun lateRangeKeepsOverdueWorkAndExcludesFinishedOne() {
        assertEquals(listOf("3"), filter(HomeworkFilters(range = DueRange.LATE)))
        val doneAndOverdue = listOf(homework("6", due = today.minusDays(1), status = HomeworkStatus.DONE))
        val kept = HomeworkFiltering.apply(doneAndOverdue, HomeworkFilters(range = DueRange.LATE), today, zone)
        assertTrue(kept.isEmpty())
    }

    @Test fun dateRangesSelectTheExpectedWindow() {
        assertEquals(listOf("1"), filter(HomeworkFilters(range = DueRange.TODAY)))
        assertEquals(listOf("4"), filter(HomeworkFilters(range = DueRange.TOMORROW)))
        assertEquals(listOf("1", "2", "4"), filter(HomeworkFilters(range = DueRange.NEXT_SEVEN)))
    }

    @Test fun thisWeekFollowsTheConfiguredFirstDayOfWeek() {
        val monday = HomeworkFiltering.rangeBounds(HomeworkFilters(range = DueRange.THIS_WEEK), today, DayOfWeek.MONDAY)
        assertEquals(LocalDate.of(2024, 8, 19) to LocalDate.of(2024, 8, 25), monday)
        val sunday = HomeworkFiltering.rangeBounds(HomeworkFilters(range = DueRange.THIS_WEEK), today, DayOfWeek.SUNDAY)
        assertEquals(LocalDate.of(2024, 8, 18) to LocalDate.of(2024, 8, 24), sunday)
    }

    @Test fun customRangeAcceptsReversedBoundsAndASingleBound() {
        val reversed = HomeworkFilters(range = DueRange.CUSTOM, customFrom = today.plusDays(2), customTo = today)
        assertEquals(listOf("1", "2", "4"), filter(reversed))
        val singleBound = HomeworkFilters(range = DueRange.CUSTOM, customFrom = today.plusDays(2))
        assertEquals(listOf("2"), filter(singleBound))
    }

    @Test fun switchingAwayFromCustomDropsItsBounds() {
        val normalized = HomeworkFilters(range = DueRange.TODAY, customFrom = today, customTo = today).normalized()
        assertNull(normalized.customFrom)
        assertNull(normalized.customTo)
    }

    @Test fun attachmentFilterKeepsOnlyWorkWithFiles() {
        assertEquals(listOf("4"), filter(HomeworkFilters(withAttachmentsOnly = true)))
    }

    @Test fun groupingByDateProducesLargeFrenchDateBlocks() {
        val groups = HomeworkFiltering.group(catalogue, HomeworkGrouping.DATE, HomeworkSort.DUE_DATE, today, zone)
        assertEquals(
            listOf("Samedi 17 août", "Mardi 20 août", "Mercredi 21 août", "Jeudi 22 août", "Vendredi 30 août"),
            groups.map { it.title },
        )
        assertEquals("Aujourd’hui", groups[1].subtitle)
        assertEquals("Demain", groups[2].subtitle)
        assertEquals("En retard de 3 jours", groups.first().subtitle)
        assertEquals(listOf(1, 1, 1, 1, 1), groups.map { it.items.size })
    }

    @Test fun dateTitlesShowTheYearOnlyWhenItDiffers() {
        assertEquals("Jeudi 22 août", HomeworkFiltering.dateTitle(LocalDate.of(2024, 8, 22), today))
        assertEquals("Vendredi 22 août 2025", HomeworkFiltering.dateTitle(LocalDate.of(2025, 8, 22), today))
    }

    @Test fun groupingBySubjectAndStatusStaysOrdered() {
        val bySubject = HomeworkFiltering.group(catalogue, HomeworkGrouping.SUBJECT, HomeworkSort.DUE_DATE, today, zone)
        assertEquals(listOf("Français", "Histoire", "Maths", "Physique"), bySubject.map { it.title })
        assertEquals(2, bySubject.first { it.title == "Maths" }.items.size)

        val byStatus = HomeworkFiltering.group(catalogue, HomeworkGrouping.STATUS, HomeworkSort.DUE_DATE, today, zone)
        assertEquals(listOf("À faire", "En cours", "Terminés"), byStatus.map { it.title })
    }

    @Test fun sortingHonoursTheChosenCriterion() {
        assertEquals(listOf("3", "1", "4", "2", "5"), HomeworkFiltering.sorted(catalogue, HomeworkSort.DUE_DATE).map { it.id })
        assertEquals(listOf("2", "3", "1", "4", "5"), HomeworkFiltering.sorted(catalogue, HomeworkSort.SUBJECT).map { it.id })
        assertEquals(listOf("2", "1", "3", "5", "4"), HomeworkFiltering.sorted(catalogue, HomeworkSort.TITLE).map { it.id })
        assertEquals(listOf("5", "4", "1", "2", "3"), HomeworkFiltering.sorted(catalogue, HomeworkSort.RECENT).map { it.id })
    }

    @Test fun resultSummaryReportsCountsForTheActiveCombination() {
        assertEquals("5 devoirs · 4 matières", HomeworkFiltering.resultSummary(catalogue))
        assertEquals("1 devoir · 1 matière", HomeworkFiltering.resultSummary(catalogue.take(1)))
        assertEquals("Aucun devoir", HomeworkFiltering.resultSummary(emptyList()))
    }

    @Test fun subjectsAreListedOnceAndSorted() {
        assertEquals(listOf("Français", "Histoire", "Maths", "Physique"), HomeworkFiltering.subjectsOf(catalogue))
    }

    private fun rowsFor(grouping: HomeworkGrouping, sort: HomeworkSort, headerOffset: Int = 0) =
        HomeworkFiltering.rows(
            HomeworkFiltering.group(catalogue, grouping, sort, today, zone),
            zone,
            headerOffset,
        )

    /** Grouped by date, every group contributes its dated header then its cards, in order. */
    @Test fun rowsNumberHeadersAndCardsInDisplayOrder() {
        assertEquals(
            listOf(
                HomeworkRow(today.minusDays(3), 0), HomeworkRow(today.minusDays(3), 1),
                HomeworkRow(today, 2), HomeworkRow(today, 3),
                HomeworkRow(today.plusDays(1), 4), HomeworkRow(today.plusDays(1), 5),
                HomeworkRow(today.plusDays(2), 6), HomeworkRow(today.plusDays(2), 7),
                HomeworkRow(today.plusDays(10), 8), HomeworkRow(today.plusDays(10), 9),
            ),
            rowsFor(HomeworkGrouping.DATE, HomeworkSort.DUE_DATE),
        )
    }

    /** A screen drawing rows above the first group shifts every index by that many. */
    @Test fun headerOffsetShiftsEveryRow() {
        val flush = rowsFor(HomeworkGrouping.DATE, HomeworkSort.DUE_DATE)
        val shifted = rowsFor(HomeworkGrouping.DATE, HomeworkSort.DUE_DATE, headerOffset = 2)
        assertEquals(flush.map { it.index + 2 }, shifted.map { it.index })
        assertEquals(flush.map { it.date }, shifted.map { it.date })
    }

    @Test fun jumpingToADateLandsOnItsGroupHeader() {
        val rows = rowsFor(HomeworkGrouping.DATE, HomeworkSort.DUE_DATE)
        assertEquals(2, HomeworkFiltering.indexForDate(rows, today))
        assertEquals(8, HomeworkFiltering.indexForDate(rows, today.plusDays(10)))
    }

    /** A date with no homework moves to the next one that has some, never nowhere. */
    @Test fun jumpingToAnEmptyDateFallsForwardThenBackward() {
        val rows = rowsFor(HomeworkGrouping.DATE, HomeworkSort.DUE_DATE)
        assertEquals(2, HomeworkFiltering.indexForDate(rows, today.minusDays(2)))
        assertEquals(0, HomeworkFiltering.indexForDate(rows, today.minusMonths(1)))
        // Past the last due date there is nothing ahead, so the last day stays reachable.
        assertEquals(8, HomeworkFiltering.indexForDate(rows, today.plusYears(1)))
    }

    /**
     * Regression: grouping by matière or statut leaves every header undated, and "aller à une date"
     * used to look only at headers and therefore did nothing at all.
     */
    @Test fun jumpingToADateWorksWhenGroupingIsNotByDate() {
        val bySubject = rowsFor(HomeworkGrouping.SUBJECT, HomeworkSort.SUBJECT)
        // Français 22/08, Histoire 17/08, Maths 20/08 then 21/08, Physique 30/08.
        assertEquals(
            listOf(
                HomeworkRow(today.plusDays(2), 1), HomeworkRow(today.minusDays(3), 3),
                HomeworkRow(today, 5), HomeworkRow(today.plusDays(1), 6),
                HomeworkRow(today.plusDays(10), 8),
            ),
            bySubject,
        )
        // Non-chronological order, so the nearest date is found across the whole list.
        assertEquals(5, HomeworkFiltering.indexForDate(bySubject, today))
        assertEquals(5, HomeworkFiltering.indexForDate(bySubject, today.minusDays(2)))
        assertEquals(3, HomeworkFiltering.indexForDate(bySubject, today.minusDays(3)))
        assertEquals(8, HomeworkFiltering.indexForDate(bySubject, today.plusDays(30)))

        val byStatus = rowsFor(HomeworkGrouping.STATUS, HomeworkSort.DUE_DATE)
        assertTrue(byStatus.isNotEmpty())
        assertNotNull(HomeworkFiltering.indexForDate(byStatus, today))
    }

    @Test fun jumpingIsANoOpWhenNothingIsListed() {
        assertNull(HomeworkFiltering.indexForDate(emptyList(), today))
        assertEquals(emptyList<HomeworkRow>(), HomeworkFiltering.rows(emptyList(), zone))
    }

    private fun dueAtParis(date: LocalDate, hour: Int, minute: Int = 0) = PlannerHomework(
        id = "$date@$hour:$minute", title = "Devoir", description = "", subject = "Maths",
        dueAt = date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli(),
        status = HomeworkStatus.TODO,
    )

    private fun defaultList(items: List<PlannerHomework>, on: LocalDate) =
        HomeworkFiltering.apply(items, HomeworkFilters(), on, zone).map { it.id }

    /** Regression: the default list kept every past assignment, so last week's work stayed on top. */
    @Test fun defaultListHidesPastSchoolDatesButKeepsTodayUntilMidnight() {
        val yesterdayLate = dueAtParis(today.minusDays(1), 23, 59)
        val todayMidnight = dueAtParis(today, 0, 0)
        val todayLate = dueAtParis(today, 23, 59)
        val tomorrow = dueAtParis(today.plusDays(1), 8)
        assertEquals(
            listOf(todayMidnight.id, todayLate.id, tomorrow.id),
            defaultList(listOf(yesterdayLate, todayMidnight, todayLate, tomorrow), today),
        )
    }

    /** Only the date moves at midnight: no sync is needed for yesterday's work to leave the list. */
    @Test fun defaultListRollsOverWithTheDateWithoutANewSync() {
        val items = listOf(dueAtParis(today, 17), dueAtParis(today.plusDays(1), 8))
        assertEquals(2, defaultList(items, today).size)
        assertEquals(listOf(items[1].id), defaultList(items, today.plusDays(1)))
    }

    @Test fun defaultListCrossesTheYearBoundary() {
        val newYear = LocalDate.of(2027, 1, 1)
        val items = listOf(dueAtParis(LocalDate.of(2026, 12, 31), 23, 30), dueAtParis(newYear, 0, 0))
        assertEquals(listOf(items[1].id), defaultList(items, newYear))
    }

    /** Europe/Paris days are 23 h and 25 h long on DST switches; the cut stays at local midnight. */
    @Test fun defaultListUsesParisMidnightAcrossDaylightSavingSwitches() {
        val spring = LocalDate.of(2026, 3, 29)
        val springItems = listOf(dueAtParis(spring.minusDays(1), 23, 30), dueAtParis(spring, 0, 30), dueAtParis(spring, 23, 30))
        assertEquals(springItems.drop(1).map { it.id }, defaultList(springItems, spring))
        val autumn = LocalDate.of(2026, 10, 25)
        val autumnItems = listOf(dueAtParis(autumn.minusDays(1), 23, 30), dueAtParis(autumn, 0, 30), dueAtParis(autumn, 23, 30))
        assertEquals(autumnItems.drop(1).map { it.id }, defaultList(autumnItems, autumn))
    }

    /** History stays one tap away and still lists past work with its progress intact. */
    @Test fun historyRangeStillListsPastWork() {
        val history = HomeworkFilters(range = DueRange.ALL)
        assertEquals(listOf("1", "2", "3", "4", "5"), filter(history))
        assertFalse(history.isDefault)
        assertEquals(1, history.activeCount)
    }

    /** Filters remembered by earlier versions stored "all"; they must pick up the new default. */
    @Test fun legacyStoredAllKeyAdoptsTheUpcomingDefault() {
        assertEquals(DueRange.UPCOMING, DueRange.fromKey("all"))
        assertEquals(DueRange.UPCOMING, DueRange.fromKey(null))
        assertEquals(DueRange.UPCOMING, DueRange.fromKey("someday"))
        assertEquals(DueRange.ALL, DueRange.fromKey(DueRange.ALL.key))
        assertTrue(DueRange.ALL.key != "all")
        assertEquals(DueRange.UPCOMING, HomeworkFilters().range)
    }

    /** "À faire" on the home screen counted every unfinished assignment, even last month's. */
    @Test fun pendingCountIgnoresPastDatesAndFinishedWork() {
        val items = listOf(
            dueAtParis(today.minusDays(1), 23, 59),
            dueAtParis(today, 0, 0),
            dueAtParis(today.plusDays(3), 8).copy(id = "done", status = HomeworkStatus.DONE),
            dueAtParis(today.plusDays(3), 9).copy(id = "ignored", status = HomeworkStatus.IGNORED),
            dueAtParis(today.plusDays(30), 8),
        )
        assertEquals(2, HomeworkFiltering.pendingCount(items, today, zone))
        assertEquals(1, HomeworkFiltering.pendingCount(items, today.plusDays(1), zone))
    }

    @Test fun defaultListKeepsEveryFutureDateEvenBeyondTwenty() {
        val future = (0L until 40L).map { dueAtParis(today.plusDays(it), 8) }
        assertEquals(future.map { it.id }, defaultList(future, today))
    }

    /** French ordering: an accented initial must not be pushed past "z" like a raw code point. */
    @Test fun accentedSubjectsAndTitlesKeepFrenchOrder() {
        val accented = listOf(
            homework("a", title = "Zeste", subject = "Zoologie"),
            homework("b", title = "Équations", subject = "Éducation civique"),
            homework("c", title = "Exposé", subject = "Espagnol"),
        )
        assertEquals(listOf("Éducation civique", "Espagnol", "Zoologie"), HomeworkFiltering.subjectsOf(accented))
        assertEquals(listOf("b", "c", "a"), HomeworkFiltering.sorted(accented, HomeworkSort.TITLE).map { it.id })
    }
}
