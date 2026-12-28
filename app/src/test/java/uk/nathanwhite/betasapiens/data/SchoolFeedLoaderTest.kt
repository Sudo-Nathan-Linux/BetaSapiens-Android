package uk.nathanwhite.betasapiens.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.nathanwhite.betasapiens.data.remote.ApiException

class SchoolFeedLoaderTest {
    @Test fun rejectedFeedDoesNotCancelTheSyncOwner() = runBlocking {
        var siblingCancelled = false
        val error = runCatching {
            fetchSchoolFeeds(
                grades = { delay(10); throw ApiException(401, "Session expirée") },
                homework = { try { delay(2_000); JSONObject() } finally { siblingCancelled = true } },
                timetable = { JSONObject() },
                schoolLife = { JSONObject() },
            )
        }.exceptionOrNull()
        assertTrue("The owner must receive the original 401", error is ApiException && error.statusCode == 401)
        assertTrue("The owner must remain active to persist the error and show login", currentCoroutineContext().isActive)
        assertTrue("Other in-flight feeds must stop", siblingCancelled)
    }
}
