package uk.nathanwhite.betasapiens.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Grade
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import uk.nathanwhite.betasapiens.data.local.CourseEntity
import uk.nathanwhite.betasapiens.data.local.HomeworkEntity
import uk.nathanwhite.betasapiens.data.preferences.HomeworkCardSize
import uk.nathanwhite.betasapiens.data.preferences.PlannerSettings
import uk.nathanwhite.betasapiens.data.preferences.SlotDensity
import uk.nathanwhite.betasapiens.data.preferences.TimetableView
import uk.nathanwhite.betasapiens.data.preferences.WeekStart
import uk.nathanwhite.betasapiens.domain.HomeworkFilters
import uk.nathanwhite.betasapiens.domain.HomeworkStatus
import uk.nathanwhite.betasapiens.ui.AppDestination
import uk.nathanwhite.betasapiens.ui.HomeworkScreen
import uk.nathanwhite.betasapiens.ui.PlannerSettingsScreen
import uk.nathanwhite.betasapiens.ui.ShrinkToFitText
import uk.nathanwhite.betasapiens.ui.TimetableScreen
import uk.nathanwhite.betasapiens.ui.theme.AppearanceSettings
import uk.nathanwhite.betasapiens.ui.theme.BetaSapiensTheme
import uk.nathanwhite.betasapiens.ui.theme.TextScale
import uk.nathanwhite.betasapiens.ui.theme.ThemeMode

/**
 * Debug-only harness that renders the planner screens against a realistic sample week, so the
 * layout can be inspected on several screen sizes without an ÉcoleDirecte account. It lives in the
 * `debug` source set and is absent from the release build.
 *
 * `adb shell am start -n uk.nathanwhite.betasapiens/.debug.PlannerPreviewActivity --es screen timetable`
 */
class PlannerPreviewActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val screen = intent.getStringExtra("screen") ?: "timetable"
        val dark = intent.getBooleanExtra("dark", false)
        val largeText = intent.getBooleanExtra("largeText", false)
        val view = TimetableView.fromKey(intent.getStringExtra("view"))
        val density = SlotDensity.fromKey(intent.getStringExtra("density"))
        val weekend = intent.getBooleanExtra("weekend", false)
        setContent {
            BetaSapiensTheme(
                appearance = AppearanceSettings(
                    themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT,
                    textScale = if (largeText) TextScale.LARGE else TextScale.NORMAL,
                ),
            ) {
                var planner by remember {
                    mutableStateOf(
                        PlannerSettings(
                            defaultTimetableView = view,
                            weekStart = WeekStart.MONDAY,
                            showWeekend = weekend,
                            slotDensity = density,
                            homeworkCardSize = HomeworkCardSize.LARGE,
                        ),
                    )
                }
                var filters by remember {
                    mutableStateOf(
                        HomeworkFilters(
                            query = intent.getStringExtra("query").orEmpty(),
                            subjects = intent.getStringExtra("subject")?.let(::setOf) ?: emptySet(),
                            range = uk.nathanwhite.betasapiens.domain.DueRange.fromKey(intent.getStringExtra("range")),
                        ),
                    )
                }
                var statuses by remember { mutableStateOf(SampleData.homework.associate { it.id to it.status }) }
                val destination = when (screen) {
                    "homework" -> AppDestination.HOMEWORK
                    "settings" -> AppDestination.PLANNER_SETTINGS
                    else -> AppDestination.TIMETABLE
                }
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { ShrinkToFitText(destination.label, Modifier.fillMaxWidth()) },
                            actions = {
                                IconButton(onClick = {}) { Icon(Icons.Rounded.Tune, contentDescription = "Réglages du planning") }
                            },
                        )
                    },
                    bottomBar = {
                        NavigationBar {
                            AppDestination.entries.filter { it.inBottomBar }.forEach { entry ->
                                NavigationBarItem(
                                    selected = entry == destination,
                                    onClick = {},
                                    icon = { Icon(entry.previewIcon(), contentDescription = entry.label) },
                                    label = { Text(entry.shortLabel, maxLines = 1) },
                                    alwaysShowLabel = true,
                                )
                            }
                        }
                    },
                ) { padding ->
                    val content = Modifier.padding(padding)
                    when (destination) {
                        AppDestination.HOMEWORK -> androidx.compose.foundation.layout.Box(content) {
                            HomeworkScreen(
                                homework = SampleData.homework.map { it.copy(status = statuses.getValue(it.id)) },
                                planner = planner,
                                filters = filters,
                                onStatus = { id, status -> statuses = statuses + (id to status.name) },
                                onFilters = { filters = it },
                                onPlanner = { planner = it },
                                onOpenDate = {},
                                onOpenSettings = {},
                            )
                        }
                        AppDestination.PLANNER_SETTINGS -> androidx.compose.foundation.layout.Box(content) {
                            PlannerSettingsScreen(planner, { planner = it }, { planner = PlannerSettings() })
                        }
                        else -> androidx.compose.foundation.layout.Box(content) {
                            TimetableScreen(
                                courses = SampleData.courses,
                                homework = SampleData.homework,
                                planner = planner,
                                focusEpochDay = null,
                                onFocusConsumed = {},
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun AppDestination.previewIcon(): ImageVector = when (this) {
    AppDestination.HOME -> Icons.Rounded.Home
    AppDestination.TIMETABLE -> Icons.Rounded.CalendarMonth
    AppDestination.GRADES -> Icons.Rounded.Grade
    AppDestination.HOMEWORK -> Icons.AutoMirrored.Rounded.Assignment
    else -> Icons.Rounded.MoreHoriz
}

/** A deliberately awkward week: overlaps, a very long course, a cancelled one and an empty day. */
private object SampleData {
    private val zone = ZoneId.of("Europe/Paris")
    private val monday: LocalDate = LocalDate.now(zone).with(java.time.DayOfWeek.MONDAY)

    private fun at(day: Long, hour: Int, minute: Int = 0): Long =
        monday.plusDays(day).atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

    private fun course(
        id: String, subject: String, day: Long, from: Int, fromMin: Int, to: Int, toMin: Int,
        room: String? = null, teacher: String? = null, cancelled: Boolean = false,
    ) = CourseEntity(id, subject, at(day, from, fromMin), at(day, to, toMin), room, teacher, cancelled, id, 0L)

    val courses = listOf(
        course("c1", "Mathématiques", 0, 8, 0, 10, 0, "B204", "Mme Lambert"),
        course("c2", "Histoire-Géographie", 0, 10, 15, 12, 15, "A101", "M. Ferrand"),
        course("c3", "Éducation physique et sportive", 0, 14, 0, 16, 0, "Gymnase", "M. Roy"),
        course("c4", "Physique-Chimie", 1, 9, 0, 11, 0, "Labo 3", "Mme Nguyen"),
        // Deliberate overlap: two options run at the same time.
        course("c5", "Espagnol LV2", 1, 11, 0, 12, 0, "C12", "Mme Ortiz"),
        course("c6", "Allemand LV2", 1, 11, 0, 12, 0, "C14", "M. Braun"),
        course("c7", "Philosophie", 1, 13, 30, 15, 30, "A203", "M. Delaunay"),
        // A very long block, plus a short one overlapping its start.
        course("c8", "Travaux pratiques SVT", 2, 8, 30, 16, 30, "Labo 1", "Mme Perrin"),
        course("c9", "Vie de classe", 2, 8, 30, 9, 30, "A101", "Mme Lambert"),
        course("c10", "Français", 3, 8, 0, 10, 0, "A105", "Mme Caron"),
        course("c11", "Mathématiques", 3, 10, 15, 11, 15, "B204", "Mme Lambert", cancelled = true),
        course("c12", "Anglais LV1", 3, 14, 0, 16, 0, "C08", "Mr Hughes"),
        // Thursday evening runs late to exercise the automatic hour widening.
        course("c13", "Atelier théâtre", 3, 18, 0, 20, 0, "Salle polyvalente", "Mme Girard"),
        // Friday is intentionally empty; Saturday carries a single catch-up session.
        course("c14", "Rattrapage Mathématiques", 5, 9, 0, 10, 30, "B204", "Mme Lambert"),
    )

    private fun homeworkItem(
        id: String, title: String, subject: String, day: Long, status: HomeworkStatus,
        description: String = "", attachments: Int = 0, progress: Int = 0,
    ) = HomeworkEntity(
        id = id, title = title, description = description, subjectId = subject,
        dueAt = at(day, 8, 0), status = status.name, progress = progress,
        attachmentCount = attachments, fingerprint = id, addedAt = 1000L - day, updatedAt = 0L,
    )

    val homework = listOf(
        homeworkItem("h1", "Exercices 12 à 18 sur les suites géométriques", "Mathématiques", -3, HomeworkStatus.TODO, "Rédiger les raisonnements complets, la calculatrice est autorisée.", 1),
        homeworkItem("h2", "Lire le chapitre 4 et préparer trois questions", "Français", 0, HomeworkStatus.TODO, "Édition Folio, pages 88 à 121."),
        homeworkItem("h3", "Compte rendu du TP sur les enzymes", "Travaux pratiques SVT", 0, HomeworkStatus.STARTED, "Protocole, résultats et interprétation.", 2, progress = 45),
        homeworkItem("h4", "Fiche de vocabulaire unité 3", "Espagnol LV2", 1, HomeworkStatus.DONE),
        homeworkItem("h5", "Dissertation : la conscience de soi suffit-elle à se connaître ?", "Philosophie", 2, HomeworkStatus.TODO, "Introduction rédigée et plan détaillé attendus.", 1),
        homeworkItem("h6", "Réviser les verbes irréguliers", "Anglais LV1", 3, HomeworkStatus.TODO),
        homeworkItem("h7", "Exposé sur la guerre froide", "Histoire-Géographie", 3, HomeworkStatus.STARTED, "Diaporama de dix minutes, en binôme.", 3, progress = 20),
        homeworkItem("h8", "Exercices sur les forces", "Physique-Chimie", 7, HomeworkStatus.TODO),
        homeworkItem("h9", "Apporter la tenue de sport", "Éducation physique et sportive", 8, HomeworkStatus.TODO),
    )
}
