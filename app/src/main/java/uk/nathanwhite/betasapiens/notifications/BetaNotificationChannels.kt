package uk.nathanwhite.betasapiens.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

object BetaNotificationChannels {
    const val TIMETABLE = "beta_timetable"
    const val GRADES = "beta_grades"
    const val HOMEWORK = "beta_homework"
    const val SUMMARY = "beta_summary"

    fun create(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(TIMETABLE, "Emploi du temps", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Annulations et changements de salle ou d’horaire"
                },
                NotificationChannel(GRADES, "Notes", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Nouvelles notes et modifications"
                },
                NotificationChannel(HOMEWORK, "Devoirs", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Rappels d’échéance des devoirs"
                },
                NotificationChannel(SUMMARY, "Résumés", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Résumés quotidiens du matin et du soir"
                }
            )
        )
    }
}
