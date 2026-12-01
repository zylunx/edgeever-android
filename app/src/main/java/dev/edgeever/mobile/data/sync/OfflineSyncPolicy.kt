package dev.edgeever.mobile.data.sync

/** Pure decisions shared by the outbox and JVM tests; never rebase to an unrelated remote head. */
object OfflineSyncPolicy {
    fun baseMatches(
        baseRevision: Long?,
        baseHash: String?,
        sessionRevision: Long,
        sessionHash: String,
    ): Boolean = baseRevision != null && !baseHash.isNullOrBlank() &&
        baseRevision == sessionRevision && baseHash == sessionHash

    fun mayCleanSnapshot(nextCursor: String?, fetchedIds: Int, reportedTotal: Int?, validBody: Boolean = true): Boolean =
        validBody && nextCursor == null && (reportedTotal == null || fetchedIds >= reportedTotal)

    fun retryable(httpStatus: Int): Boolean = httpStatus == 0 || httpStatus == 408 || httpStatus == 425 ||
        httpStatus == 429 || httpStatus >= 500

    /** POST create has no confirmed upstream idempotency key. An unknown outcome needs human review. */
    fun recoveryState(type: String): String =
        if (type == "CREATE_MEMO" || type == "CREATE_NOTEBOOK") "CONFLICT" else "RETRY_WAIT"

    fun predecessorAllowsUpload(state: String?): Boolean = state == null || state == "SUCCEEDED" || state == "SUPERSEDED"
}
