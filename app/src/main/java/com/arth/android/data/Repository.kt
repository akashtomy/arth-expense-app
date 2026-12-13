package com.arth.android.data

import android.util.Log
import com.arth.core.LedgerState
import com.arth.core.RawEvent
import com.arth.core.engine.LedgerOps
import com.arth.core.engine.Pipeline
import com.arth.core.io.LedgerCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Single source of truth for the app process. Capture services and screens all go through here;
 * every change is saved (debounced) to the encrypted store.
 */
class Repository(private val store: SecureStore) {
    private val _state = MutableStateFlow(LedgerState())
    val state: StateFlow<LedgerState> = _state

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null

    var loadError: String? = null
        private set

    fun load() {
        try {
            val text = store.read() ?: return
            _state.value = LedgerOps.fillSubcategories(LedgerOps.purgeExpiredRawText(LedgerCodec.decode(text), System.currentTimeMillis()))
        } catch (e: Exception) {
            Log.e("Arth", "Could not open the ledger", e)
            loadError = "Could not open your saved data (${e.javaClass.simpleName})."
        }
    }

    fun update(f: (LedgerState) -> LedgerState) {
        synchronized(lock) {
            val next = f(_state.value)
            com.arth.core.Categories.register(next.customCategories)
            com.arth.core.Subcategories.register(next.customSubcategories)
            // Payments added by hand or re-filed by the transfer matcher get their sub-category here.
            _state.value = LedgerOps.fillSubcategories(next)
        }
        scheduleSave()
    }

    fun ingest(e: RawEvent): Pipeline.Outcome {
        val outcome = synchronized(lock) {
            val r = Pipeline.ingest(_state.value, e)
            _state.value = r.state
            r.outcome
        }
        if (outcome !is Pipeline.Outcome.Ignored) scheduleSave()
        return outcome
    }

    /** Many events at once (SMS history, statements): one save at the end. */
    fun ingestAll(events: List<RawEvent>): List<Pipeline.Outcome> {
        val outcomes = ArrayList<Pipeline.Outcome>()
        synchronized(lock) {
            var s = _state.value
            for (e in events.sortedBy { it.receivedAt }) {
                val r = Pipeline.ingest(s, e)
                s = r.state
                outcomes += r.outcome
            }
            _state.value = s
        }
        scheduleSave()
        return outcomes
    }

    fun replace(s: LedgerState) {
        synchronized(lock) { _state.value = s }
        scheduleSave()
    }

    private fun scheduleSave() {
        synchronized(lock) {
            saveJob?.cancel()
            saveJob = scope.launch {
                delay(400)
                saveNow()
            }
        }
    }

    fun saveNow() {
        val text = LedgerCodec.encode(_state.value)
        try {
            store.write(text)
        } catch (e: Exception) {
            Log.e("Arth", "Save failed", e)
        }
    }

    fun storedBytes(): Long = store.sizeBytes()

    fun wipeEverything() {
        synchronized(lock) {
            saveJob?.cancel()
            _state.value = LedgerState()
            store.wipe()
        }
    }
}
