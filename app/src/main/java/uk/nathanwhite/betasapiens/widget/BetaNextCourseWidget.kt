package uk.nathanwhite.betasapiens.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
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
import uk.nathanwhite.betasapiens.MainActivity
import uk.nathanwhite.betasapiens.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class BetaNextCourseWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val course = BetaNextCourseStore.read(context)
        provideContent {
            val compact = LocalSize.current.width < 220.dp
            Column(
                modifier = GlanceModifier.fillMaxSize()
                    .background(ColorProvider(Color(0xFF17324D)))
                    .clickable(actionStartActivity<MainActivity>())
                    .padding(16.dp)
            ) {
                Text(
                    text = "PROCHAIN COURS",
                    style = TextStyle(color = ColorProvider(Color(0xFF9EC5E8)), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                )
                Spacer(GlanceModifier.height(7.dp))
                if (course == null) {
                    Text("Aucun cours à venir", style = primaryStyle(17))
                    Spacer(GlanceModifier.height(3.dp))
                    Text("Ouvrir BetaSapiens pour actualiser", style = secondaryStyle())
                } else {
                    Text(course.subject, style = primaryStyle(if (compact) 18 else 21), maxLines = 1)
                    Spacer(GlanceModifier.height(4.dp))
                    Row {
                        Image(ImageProvider(R.drawable.beta_ic_clock), contentDescription = null)
                        Spacer(GlanceModifier.width(6.dp))
                        Text(timeRange(course), style = secondaryStyle())
                        if (!course.room.isNullOrBlank()) {
                            Spacer(GlanceModifier.width(12.dp))
                            Text("Salle ${course.room}", style = secondaryStyle())
                        }
                    }
                }
            }
        }
    }

    private fun primaryStyle(size: Int) = TextStyle(
        color = ColorProvider(Color.White),
        fontSize = size.sp,
        fontWeight = FontWeight.Bold
    )

    private fun secondaryStyle() = TextStyle(
        color = ColorProvider(Color(0xFFD8E8F5)),
        fontSize = 13.sp
    )

    private fun timeRange(course: BetaWidgetCourse): String {
        val formatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
        return "${formatter.format(Instant.ofEpochMilli(course.startAt))}–${formatter.format(Instant.ofEpochMilli(course.endAt))}"
    }
}

class BetaNextCourseWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BetaNextCourseWidget()
}
