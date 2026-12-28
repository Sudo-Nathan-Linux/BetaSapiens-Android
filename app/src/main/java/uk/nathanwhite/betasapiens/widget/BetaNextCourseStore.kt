package uk.nathanwhite.betasapiens.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import uk.nathanwhite.betasapiens.domain.Course

/** Small persisted projection that keeps the widget independent from the app database. */
data class BetaWidgetCourse(
    val id: String,
    val subject: String,
    val startAt: Long,
    val endAt: Long,
    val room: String?
)

object BetaNextCourseStore {
    private const val PREFS = "beta_next_course_widget"

    suspend fun update(context: Context, courses: List<Course>, now: Long = System.currentTimeMillis()) {
        val next = courses.asSequence()
            .filter { !it.cancelled && it.endAt > now }
            .minByOrNull { it.startAt }
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear()
        if (next != null) {
            editor.putString("id", next.id)
                .putString("subject", next.subject)
                .putLong("start", next.startAt)
                .putLong("end", next.endAt)
                .putString("room", next.room)
        }
        editor.apply()
        BetaNextCourseWidget().updateAll(context)
    }

    internal fun read(context: Context): BetaWidgetCourse? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = prefs.getString("id", null) ?: return null
        val subject = prefs.getString("subject", null) ?: return null
        return BetaWidgetCourse(
            id = id,
            subject = subject,
            startAt = prefs.getLong("start", 0L),
            endAt = prefs.getLong("end", 0L),
            room = prefs.getString("room", null)
        )
    }
}
