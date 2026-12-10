package com.makeout.app.feature.search

import android.util.Log
import com.makeout.app.BuildConfig

/**
 * Structured, dev-only tracing for profile search.
 *
 * Search problems are hard to attribute: an empty screen can mean an empty
 * server result, a deserialisation failure, a stale response winning a race, or
 * a UI that never rendered the rows it received. Each of those stages logs one
 * line with the same request id, so a single filter in logcat tells the whole
 * story:
 *
 *     adb logcat -s MakeOutSearch
 *
 * Debug builds only. [BuildConfig.DEBUG] is a compile-time constant, so the
 * release build compiles this down to a no-op and never writes member queries
 * to logcat.
 *
 * Deliberately never logs the query text itself, member names, ids, emails or
 * tokens. Only its length, the stage names and counts.
 */
internal object SearchDiagnostics {

    private const val TAG = "MakeOutSearch"

    /**
     * Short process-unique id for one search attempt. The ViewModel generates
     * it before the request and passes it down to the repository.
     */
    fun newRequestId(): String = (System.nanoTime() and 0xFFFFFF).toString(16).padStart(6, '0')

    /**
     * Emits `request=<id> stage=<stage> key=value ...`.
     *
     * Values are flattened with `toString()`; `null` renders as `null` so a
     * missing cursor is visible rather than silently omitted.
     */
    fun event(
        stage: String,
        requestId: String,
        vararg fields: Pair<String, Any?>,
    ) {
        if (!BuildConfig.DEBUG) return
        val detail = if (fields.isEmpty()) {
            ""
        } else {
            fields.joinToString(separator = " ") { (key, value) -> "$key=$value" }
        }
        Log.d(TAG, "request=$requestId stage=$stage $detail".trimEnd())
    }
}
