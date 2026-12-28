package uk.nathanwhite.betasapiens.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import uk.nathanwhite.betasapiens.data.BetaSapiensRepository
import uk.nathanwhite.betasapiens.data.remote.ApiException
import uk.nathanwhite.betasapiens.startup.StartupGuard

class BetaSyncWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = try {
        BetaSapiensRepository(applicationContext).sync()
        Result.success()
    } catch (_: CancellationException) {
        // Rethrows when WorkManager really stopped this work. Otherwise the user signed in or out
        // while it ran: its result is obsolete and there is nothing left to retry.
        currentCoroutineContext().ensureActive()
        Result.success()
    } catch (error: ApiException) {
        if (error.retryable && runAttemptCount < 3) Result.retry() else Result.failure()
    } catch (_: Exception) {
        if (runAttemptCount < 3) Result.retry() else Result.failure()
    } catch (error: Throwable) {
        if (StartupGuard.isFatal(error)) throw error
        Result.failure()
    }
}
