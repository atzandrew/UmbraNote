package net.umbranote.sync

import android.content.Context
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.umbranote.data.NoteStore
import net.umbranote.data.SettingsRepo

/**
 * Decides when sync runs (debounced requests, one run at a time, a queued re-run for requests made
 * during a run), holds the Drive token and publishes [status]. The sync itself is [SyncPass].
 */
class SyncEngine(
    private val context: Context,
    private val store: NoteStore,
    private val settings: SettingsRepo,
    private val scope: CoroutineScope,
) {
    sealed interface Status {
        data object Off : Status
        data object Running : Status
        data class Done(val at: Long) : Status
        data class Failed(val message: String) : Status
        data object NeedsSignIn : Status
    }

    private val _status = MutableStateFlow<Status>(if (settings.value.driveEnabled) Status.Done(store.snapshot().lastSync) else Status.Off)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val mutex = Mutex()
    /** Set when a run is wanted; the next run to take the mutex clears it. */
    private val wanted = AtomicBoolean(false)
    /** The debounce timer only. Runs are launched separately so a new request never cancels one. */
    private var timer: Job? = null
    private var token: String? = null
    private var tokenAt = 0L

    /** Sync soon; repeated calls within [delayMs] collapse into one run. */
    fun requestSync(delayMs: Long = 0) {
        if (!settings.value.driveEnabled) return
        timer?.cancel()
        timer = scope.launch {
            delay(delayMs)
            wanted.set(true)
            // Not a child of the timer: cancelling the timer later must not stop a run midway.
            scope.launch {
                // A request made during a run waits for it, then runs once more to pick up its changes.
                mutex.withLock { if (wanted.getAndSet(false)) run() }
            }
        }
    }

    fun setToken(t: String) { token = t; tokenAt = System.currentTimeMillis() }

    fun disconnect() {
        settings.update { it.copy(driveEnabled = false) }
        val t = token
        token = null
        _status.value = Status.Off
        if (t != null) scope.launch { DriveAuth.clearToken(context, t) }
    }

    private class NeedsSignIn : Exception()

    private suspend fun token(): String {
        token?.let { if (System.currentTimeMillis() - tokenAt < 45 * 60_000) return it }
        when (val o = DriveAuth.authorize(context)) {
            is DriveAuth.Outcome.Token -> { setToken(o.token); return o.token }
            is DriveAuth.Outcome.NeedsUser -> throw NeedsSignIn()
        }
    }

    private suspend fun invalidate() {
        token?.let { DriveAuth.clearToken(context, it) }
        token = null
    }

    private suspend fun run() {
        _status.value = Status.Running
        try {
            SyncPass(store, DriveApi(::token, ::invalidate)).run()
            store.update { it.copy(lastSync = System.currentTimeMillis()) }
            _status.value = Status.Done(System.currentTimeMillis())
        } catch (e: NeedsSignIn) {
            _status.value = Status.NeedsSignIn
        } catch (e: CancellationException) {
            _status.value = Status.Done(store.snapshot().lastSync)
            throw e
        } catch (e: Exception) {
            Log.w("UmbraSync", "sync failed", e)
            _status.value = Status.Failed(e.message ?: e.javaClass.simpleName)
        }
    }
}
