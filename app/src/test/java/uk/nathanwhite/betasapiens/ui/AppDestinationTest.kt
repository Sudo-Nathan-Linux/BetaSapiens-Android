package uk.nathanwhite.betasapiens.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDestinationTest {
    @Test
    fun catalogueContainsUniqueScreens() {
        assertEquals(23, AppDestination.entries.size)
        assertEquals(23, AppDestination.entries.map { it.route }.toSet().size)
    }

    @Test
    fun settingsSectionsAreNestedUnderSettings() {
        val nested = AppDestination.entries.filter { it.route.startsWith("settings/") }
        assertEquals(
            setOf(
                AppDestination.APPEARANCE, AppDestination.PLANNER_SETTINGS, AppDestination.NOTIFICATION_SETTINGS,
                AppDestination.SYNC_SETTINGS, AppDestination.AI_SETTINGS, AppDestination.ACCOUNT_SETTINGS,
                AppDestination.WIDGETS_SETTINGS, AppDestination.ABOUT,
            ),
            nested.toSet(),
        )
        assertTrue(nested.none { it.inBottomBar })
    }

    @Test
    fun bottomNavigationKeepsPrimaryActionsThumbReachable() {
        val bottomRoutes = AppDestination.entries.filter { it.inBottomBar }.map { it.route }
        assertEquals(listOf("home", "timetable", "grades", "homework", "more"), bottomRoutes)
        assertTrue(AppDestination.entries.first { it.route == "simulator" }.showBack)
    }

    /** Regression: "Emploi du temps" used to be cut to "Emploi du" inside the five-item bar. */
    @Test
    fun bottomLabelsAreShortEnoughToRenderWhole() {
        val bottom = AppDestination.entries.filter { it.inBottomBar }
        bottom.forEach { destination ->
            assertTrue(
                "${destination.shortLabel} is too long for the bottom bar",
                destination.shortLabel.length <= AppDestination.MAX_BOTTOM_LABEL_CHARS,
            )
            assertTrue(destination.shortLabel.isNotBlank())
        }
        assertEquals("Planning", AppDestination.TIMETABLE.shortLabel)
    }

    @Test
    fun fullLabelsStayAvailableForTheTopBar() {
        assertEquals("Emploi du temps", AppDestination.TIMETABLE.label)
        assertEquals("Planning et devoirs", AppDestination.PLANNER_SETTINGS.label)
        // Screens outside the bottom bar keep one label for both uses.
        assertTrue(AppDestination.entries.filterNot { it.inBottomBar }.all { it.shortLabel == it.label })
    }

    @Test
    fun moreContainsFeaturesWhileSettingsOwnsConfigurationWithoutDuplicates() {
        assertEquals(listOf(AppDestination.SIMULATOR, AppDestination.OBJECTIVES), MoreMenuDestinations.tools)
        assertEquals(listOf(AppDestination.CHANGES), MoreMenuDestinations.activity)
        assertEquals(listOf(AppDestination.SETTINGS), MoreMenuDestinations.application)
        assertEquals(
            setOf(
                AppDestination.APPEARANCE, AppDestination.PLANNER_SETTINGS, AppDestination.NOTIFICATION_SETTINGS,
                AppDestination.SYNC_SETTINGS, AppDestination.AI_SETTINGS, AppDestination.ACCOUNT_SETTINGS,
                AppDestination.WIDGETS_SETTINGS, AppDestination.DIAGNOSTIC, AppDestination.ABOUT,
            ),
            SettingsMenuDestinations.all.toSet(),
        )
        assertTrue(MoreMenuDestinations.all.intersect(SettingsMenuDestinations.all.toSet()).isEmpty())
    }
}
