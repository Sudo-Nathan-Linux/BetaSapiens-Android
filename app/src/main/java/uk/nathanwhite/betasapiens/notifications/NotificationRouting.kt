package uk.nathanwhite.betasapiens.notifications

import uk.nathanwhite.betasapiens.ui.AppDestination

/** Tab opened by a tap on a notification, from the stable id it was published with. */
object NotificationRouting {
    fun destination(stableId: String?): AppDestination? = when (stableId?.substringBefore(':')) {
        "grade" -> AppDestination.GRADES
        "homework", "reminder" -> AppDestination.HOMEWORK
        "course" -> AppDestination.TIMETABLE
        "summary" -> AppDestination.HOME
        else -> null
    }
}
