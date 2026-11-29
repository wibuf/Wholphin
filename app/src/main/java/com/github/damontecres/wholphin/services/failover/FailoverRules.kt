package com.github.damontecres.wholphin.services.failover

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

/**
 * Fork-only (GooseFlix): when to fail over to the backup server and when to come back. Pure, so
 * the timing rules are tested on their own (FailoverRulesTest); [FailoverService] does the I/O.
 *
 * - **Over:** [FAILURES_TO_PROBE] requests to the main server fail in a row (no connection,
 *   timeout, 502–504) within [FAILURE_WINDOW_MS]. That only starts a health check: the main
 *   server must then fail [PROBE_TRIES] checks, [PROBE_GAP_MS] apart, before anything switches.
 * - **Back:** the main server answers [HEALTHY_STREAK] checks in a row, [CHECK_EVERY_MS] apart
 *   (five minutes); one failure starts the count again. Even then the switch waits until nothing
 *   is playing and the user is on Home or the app comes back from the background.
 */
class FailoverRules {
    private var failures = 0
    private var firstFailureAt = 0L
    private var healthy = 0

    /** A request to the main server finished. True when a health check should start. */
    fun onMainRequest(
        ok: Boolean,
        nowMs: Long,
    ): Boolean {
        if (ok) {
            failures = 0
            return false
        }
        if (failures == 0 || nowMs - firstFailureAt > FAILURE_WINDOW_MS) {
            failures = 0
            firstFailureAt = nowMs
        }
        failures++
        return failures >= FAILURES_TO_PROBE
    }

    /** A health check of the main server while on the backup. True once it has been healthy long enough. */
    fun onMainCheck(ok: Boolean): Boolean {
        healthy = if (ok) healthy + 1 else 0
        return healthy >= HEALTHY_STREAK
    }

    fun reset() {
        failures = 0
        healthy = 0
    }

    companion object {
        const val FAILURES_TO_PROBE = 3
        const val FAILURE_WINDOW_MS = 60_000L
        const val PROBE_TRIES = 3
        const val PROBE_GAP_MS = 5_000L
        const val CHECK_EVERY_MS = 30_000L
        const val HEALTHY_STREAK = 10

        /** How long a playing title stays worth resuming after its last progress report */
        const val RESUME_WINDOW_MS = 3 * 60_000L

        /** A response code that counts as the server failing (the proxy in front of it is up) */
        fun isServerFailure(code: Int): Boolean = code == 502 || code == 503 || code == 504

        /** Whether [candidate] on the backup is the same title as [item] from the main server */
        fun sameTitle(
            item: BaseItemDto,
            candidate: BaseItemDto,
        ): Boolean {
            if (item.type != candidate.type) return false
            val ids = item.providerIds.orEmpty().mapKeys { it.key.lowercase() }
            val other = candidate.providerIds.orEmpty().mapKeys { it.key.lowercase() }
            val shared = ids.keys.intersect(other.keys).filter { !ids[it].isNullOrBlank() }
            if (shared.isNotEmpty()) return shared.any { ids[it] == other[it] }
            // No ids in common: the same name and year
            return item.name.equals(candidate.name, ignoreCase = true) &&
                (item.productionYear == null || candidate.productionYear == null || item.productionYear == candidate.productionYear)
        }

        /** What a failover can resume: movies, episodes, videos and live TV channels */
        fun resumable(item: BaseItemDto): Boolean =
            item.type in setOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.TV_CHANNEL)
    }
}
