package uk.nathanwhite.betasapiens.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.coroutines.cancellation.CancellationException
import uk.nathanwhite.betasapiens.MainActivity
import uk.nathanwhite.betasapiens.data.local.BetaSapiensDatabase
import uk.nathanwhite.betasapiens.domain.Course

object BetaWidgetSnapshotStore {
    private const val PREFS = "beta_widget_snapshot"
    private const val SNAPSHOT = "snapshot"

    fun read(context: Context): WidgetSnapshot? = WidgetSnapshotCodec.decode(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(SNAPSHOT, null),
    )

    suspend fun update(context: Context, snapshot: WidgetSnapshot) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(SNAPSHOT, WidgetSnapshotCodec.encode(snapshot)).apply()
        BetaNextHomeworkWidget().updateAll(context)
        BetaTodaySummaryWidget().updateAll(context)
        BetaGradesWidget().updateAll(context)
        BetaDashboardWidget().updateAll(context)
    }
}

private enum class WidgetKind { HOMEWORK, TODAY, GRADES, DASHBOARD }

private class SnapshotWidget(private val kind: WidgetKind) : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Recomputed from the encrypted database on every render (periodic updates included) so
        // yesterday's courses and homework, or work marked done since the sync, leave the widgets
        // without a new sync. Renders are not guaranteed to happen exactly at midnight.
        val snapshot = BetaWidgetSnapshotStore.read(context)?.let { stored ->
            val rows = try {
                val database = BetaSapiensDatabase.get(context)
                database.courses().snapshot().map { Course(it.id, it.subject, it.startAt, it.endAt, it.room, it.teacher, it.cancelled) } to
                    database.homework().snapshot()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            WidgetProjection.refresh(stored, rows?.first, rows?.second, System.currentTimeMillis(), ZoneId.of("Europe/Paris"))
        }
        provideContent {
            val compact = LocalSize.current.width < 180.dp
            val palette = snapshot?.paletteKey ?: "indigo"
            val background = when (palette) {
                "emerald" -> Color(0xFF0D4E37)
                "coral" -> Color(0xFF713323)
                "lavender" -> Color(0xFF49357A)
                "ocean" -> Color(0xFF0A4864)
                "mono" -> Color(0xFF34363C)
                else -> Color(0xFF263D86)
            }
            Column(
                GlanceModifier.fillMaxSize().background(ColorProvider(background))
                    .clickable(actionStartActivity<MainActivity>()).padding(if (compact) 12.dp else 16.dp),
            ) {
                when (kind) {
                    WidgetKind.HOMEWORK -> HomeworkContent(snapshot)
                    WidgetKind.TODAY -> TodayContent(snapshot)
                    WidgetKind.GRADES -> GradesContent(snapshot)
                    WidgetKind.DASHBOARD -> DashboardContent(snapshot, compact)
                }
            }
        }
    }
}

@Composable
private fun HomeworkContent(snapshot: WidgetSnapshot?) {
    WidgetLabel("PROCHAIN DEVOIR")
    val item = snapshot?.nextHomework
    if (item == null) EmptyWidget("Aucun devoir actif", snapshot) else {
        Spacer(GlanceModifier.height(7.dp)); Text(item.title, style = Primary(18), maxLines = 2)
        Spacer(GlanceModifier.height(4.dp)); Text("${item.subject} · ${date(item.dueAt)}", style = Secondary())
        Spacer(GlanceModifier.height(4.dp)); Text("${snapshot.activeHomeworkCount} devoir(s) actif(s)", style = Secondary())
    }
}

@Composable
private fun TodayContent(snapshot: WidgetSnapshot?) {
    WidgetLabel("AUJOURD’HUI")
    if (snapshot == null) EmptyWidget("Aucune donnée synchronisée", null) else {
        Spacer(GlanceModifier.height(8.dp))
        Text("${snapshot.todayRemainingCourseCount} cours restant(s)", style = Primary(18))
        Spacer(GlanceModifier.height(5.dp))
        Text("${snapshot.dueTodayCount} devoir(s) pour aujourd’hui", style = Secondary())
        Text("${snapshot.dueTomorrowCount} pour demain", style = Secondary())
    }
}

@Composable
private fun GradesContent(snapshot: WidgetSnapshot?) {
    WidgetLabel("NOTES")
    if (snapshot?.averageText == null) EmptyWidget("Aucune note disponible", snapshot) else {
        Spacer(GlanceModifier.height(7.dp)); Text("${snapshot.averageText} / 20", style = Primary(24))
        Spacer(GlanceModifier.height(4.dp)); Text("Moyenne générale · ${snapshot.subjectCount} matière(s)", style = Secondary())
        snapshot.lastGradeText?.let { Text("Dernière : $it · ${snapshot.lastGradeSubject.orEmpty()}", style = Secondary(), maxLines = 1) }
    }
}

@Composable
private fun DashboardContent(snapshot: WidgetSnapshot?, compact: Boolean) {
    WidgetLabel("BETASAPIENS")
    if (snapshot == null) EmptyWidget("Ouvre l’app pour synchroniser", null) else {
        Spacer(GlanceModifier.height(7.dp))
        Row {
            Text("${snapshot.todayRemainingCourseCount} cours", style = Primary(if (compact) 16 else 19))
            Spacer(GlanceModifier.width(14.dp))
            Text("${snapshot.activeHomeworkCount} devoirs", style = Primary(if (compact) 16 else 19))
        }
        Spacer(GlanceModifier.height(5.dp))
        Text(snapshot.averageText?.let { "Moyenne $it / 20" } ?: "Aucune moyenne disponible", style = Secondary())
        snapshot.nextCourse?.let { Text("Prochain : ${it.subject} à ${time(it.startAt)}", style = Secondary(), maxLines = 1) }
    }
}

@Composable
private fun EmptyWidget(message: String, snapshot: WidgetSnapshot?) {
    Spacer(GlanceModifier.height(8.dp)); Text(message, style = Primary(17), maxLines = 2)
    Spacer(GlanceModifier.height(4.dp))
    Text(if (snapshot == null) "Pas encore synchronisé" else "Aucune donnée pour le moment (vacances possibles)", style = Secondary(), maxLines = 2)
}

@Composable
private fun WidgetLabel(text: String) = Text(text, style = TextStyle(ColorProvider(Color(0xFFCAD6FF)), 11.sp, fontWeight = FontWeight.Bold))
private fun Primary(size: Int) = TextStyle(ColorProvider(Color.White), size.sp, fontWeight = FontWeight.Bold)
private fun Secondary() = TextStyle(ColorProvider(Color(0xFFE1E7FF)), 12.sp)
private val widgetTime = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
private val widgetDate = DateTimeFormatter.ofPattern("EEE d MMM · HH:mm").withZone(ZoneId.systemDefault())
private fun time(epoch: Long) = widgetTime.format(Instant.ofEpochMilli(epoch))
private fun date(epoch: Long) = widgetDate.format(Instant.ofEpochMilli(epoch))

class BetaNextHomeworkWidget : GlanceAppWidget() {
    private val delegate = SnapshotWidget(WidgetKind.HOMEWORK)
    override suspend fun provideGlance(context: Context, id: GlanceId) = delegate.provideGlance(context, id)
}
class BetaTodaySummaryWidget : GlanceAppWidget() {
    private val delegate = SnapshotWidget(WidgetKind.TODAY)
    override suspend fun provideGlance(context: Context, id: GlanceId) = delegate.provideGlance(context, id)
}
class BetaGradesWidget : GlanceAppWidget() {
    private val delegate = SnapshotWidget(WidgetKind.GRADES)
    override suspend fun provideGlance(context: Context, id: GlanceId) = delegate.provideGlance(context, id)
}
class BetaDashboardWidget : GlanceAppWidget() {
    private val delegate = SnapshotWidget(WidgetKind.DASHBOARD)
    override suspend fun provideGlance(context: Context, id: GlanceId) = delegate.provideGlance(context, id)
}

class BetaNextHomeworkWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = BetaNextHomeworkWidget() }
class BetaTodaySummaryWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = BetaTodaySummaryWidget() }
class BetaGradesWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = BetaGradesWidget() }
class BetaDashboardWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = BetaDashboardWidget() }
