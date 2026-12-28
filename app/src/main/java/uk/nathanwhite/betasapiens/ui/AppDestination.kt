package uk.nathanwhite.betasapiens.ui

enum class AppDestination(
    val route: String,
    val label: String,
    val inBottomBar: Boolean = false,
    val showBack: Boolean = true,
    /**
     * Label used inside the bottom bar, where a five-item row leaves roughly ten characters per
     * item: "Emploi du temps" used to render as "Emploi du". The full [label] stays on the top bar.
     */
    val shortLabel: String = label,
) {
    HOME("home", "Accueil", inBottomBar = true, showBack = false),
    TIMETABLE("timetable", "Emploi du temps", inBottomBar = true, showBack = false, shortLabel = "Planning"),
    GRADES("grades", "Notes", inBottomBar = true, showBack = false),
    HOMEWORK("homework", "Devoirs", inBottomBar = true, showBack = false),
    MORE("more", "Plus", inBottomBar = true, showBack = false),
    SUBJECT("subject", "Matière"),
    ANALYSIS("analysis", "Analyse des notes"),
    ORGANIZATION("organization", "Mon planning"),
    SIMULATOR("simulator", "Simulateur"),
    OBJECTIVES("objectives", "Objectifs"),
    CHANGES("changes", "Changements"),
    NOTIFICATIONS("notifications", "Notifications"),
    DIAGNOSTIC("diagnostic", "Diagnostic"),
    PROFILE("profile", "Profil"),
    SETTINGS("settings", "Réglages"),
    APPEARANCE("settings/appearance", "Apparence"),
    PLANNER_SETTINGS("settings/planner", "Planning et devoirs"),
    NOTIFICATION_SETTINGS("settings/notifications", "Notifications"),
    SYNC_SETTINGS("settings/sync", "Synchronisation"),
    AI_SETTINGS("settings/ai", "Intelligence artificielle"),
    ACCOUNT_SETTINGS("settings/account", "Compte ÉcoleDirecte"),
    WIDGETS_SETTINGS("settings/widgets", "Widgets"),
    ABOUT("settings/about", "À propos"),
    ;

    /** Bottom-bar labels must stay short enough to render whole on a 320 dp screen. */
    companion object { const val MAX_BOTTOM_LABEL_CHARS = 10 }
}

object MoreMenuDestinations {
    val tools = listOf(AppDestination.SIMULATOR, AppDestination.OBJECTIVES)
    val activity = listOf(AppDestination.CHANGES)
    val application = listOf(AppDestination.SETTINGS)
    val all = tools + activity + application
}

object SettingsMenuDestinations {
    val all = listOf(
        AppDestination.APPEARANCE,
        AppDestination.PLANNER_SETTINGS,
        AppDestination.NOTIFICATION_SETTINGS,
        AppDestination.SYNC_SETTINGS,
        AppDestination.AI_SETTINGS,
        AppDestination.ACCOUNT_SETTINGS,
        AppDestination.WIDGETS_SETTINGS,
        AppDestination.DIAGNOSTIC,
        AppDestination.ABOUT,
    )
}
