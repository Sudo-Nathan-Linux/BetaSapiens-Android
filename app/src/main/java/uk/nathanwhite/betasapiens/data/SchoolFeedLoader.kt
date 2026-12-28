package uk.nathanwhite.betasapiens.data

import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import org.json.JSONObject

internal data class SchoolFeeds(
    val grades: JSONObject,
    val homework: JSONObject,
    val timetable: JSONObject,
    val schoolLife: JSONObject,
)

/** Independent network failures must reach the caller without cancelling its coroutine.
 * The caller still awaits all successful feeds before committing a single cache transaction. */
internal suspend fun fetchSchoolFeeds(
    grades: suspend () -> JSONObject,
    homework: suspend () -> JSONObject,
    timetable: suspend () -> JSONObject,
    schoolLife: suspend () -> JSONObject,
): SchoolFeeds = supervisorScope {
    val gradesCall = async { grades() }
    val homeworkCall = async { homework() }
    val timetableCall = async { timetable() }
    val schoolLifeCall = async { schoolLife() }
    SchoolFeeds(gradesCall.await(), homeworkCall.await(), timetableCall.await(), schoolLifeCall.await())
}
