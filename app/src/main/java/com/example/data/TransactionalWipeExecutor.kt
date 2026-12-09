package com.example.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Snapshot of a Firestore document captured before deletion so it can be restored
 * at its exact original document path if a multi-chunk wipe fails mid-way.
 */
data class CapturedWipeDoc<Ref>(
    val ref: Ref,
    val path: String,
    val data: Map<String, Any>
)

/**
 * Thrown when transactional deletion fails. Indicates whether all previously committed
 * chunks were cleanly rolled back (zero partial deletion left behind).
 */
class WipeTransactionException(
    val rolledBack: Boolean,
    val unrolledChunksCount: Int,
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)

interface WipeTransactionBackend<Ref> {
    suspend fun deleteAtomically(docs: List<CapturedWipeDoc<Ref>>)
    suspend fun restoreAtomically(docs: List<CapturedWipeDoc<Ref>>)
}

/**
 * Executes Wipe All Data safely with atomic Firestore server transactions:
 * - Strictly validates every document path belongs ONLY to users/{uid}/{projects,shoots,payments}/.
 * - For <= 500 documents: executes inside a SINGLE atomic server transaction (all-or-nothing).
 * - For > 500 documents: commits 450-doc transactional chunks with retry; if any chunk fails,
 *   automatically runs compensating transactional rollback in reverse order to restore previously
 *   deleted chunks and prevent partial deletion.
 */
object TransactionalWipeExecutor {
    const val SINGLE_TRANSACTION_LIMIT = 500
    const val CHUNK_SIZE = 450
    const val MAX_RETRY_ATTEMPTS = 2

    fun validateAllowedPaths(uid: String, paths: Iterable<String>) {
        require(uid.isNotBlank()) { "Authentication required to wipe data." }
        val userPrefix = "users/$uid/"
        for (path in paths) {
            val allowed = path.startsWith("${userPrefix}projects/") ||
                path.startsWith("${userPrefix}shoots/") ||
                path.startsWith("${userPrefix}payments/")
            check(allowed) { "Refusing to delete out-of-scope document: $path" }
        }
    }

    suspend fun <Ref> execute(
        uid: String,
        docs: List<CapturedWipeDoc<Ref>>,
        backend: WipeTransactionBackend<Ref>,
        backoffMs: (Int) -> Long = { attempt -> 300L * (attempt + 1) }
    ) {
        validateAllowedPaths(uid, docs.map { it.path })
        if (docs.isEmpty()) return

        if (docs.size <= SINGLE_TRANSACTION_LIMIT) {
            try {
                runWithRetry(backoffMs) { backend.deleteAtomically(docs) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw WipeTransactionException(
                    rolledBack = true,
                    unrolledChunksCount = 0,
                    message = "Data delete nahi ho saka; aapka saara data surakshit hai. Internet check karke dobara try karein.",
                    cause = e
                )
            }
            return
        }

        val chunks = docs.chunked(CHUNK_SIZE)
        val committedChunks = ArrayList<List<CapturedWipeDoc<Ref>>>(chunks.size)

        for (chunk in chunks) {
            try {
                runWithRetry(backoffMs) { backend.deleteAtomically(chunk) }
                committedChunks.add(chunk)
            } catch (failure: Throwable) {
                if (committedChunks.isEmpty()) {
                    if (failure is CancellationException) throw failure
                    throw WipeTransactionException(
                        rolledBack = true,
                        unrolledChunksCount = 0,
                        message = "Data delete nahi ho saka; aapka saara data surakshit hai. Internet check karke dobara try karein.",
                        cause = failure
                    )
                }

                // Compensating rollback in NonCancellable context to prevent partial deletion
                val unrolledCount = withContext(NonCancellable) {
                    rollbackCommittedChunks(committedChunks, backend, backoffMs)
                }

                if (failure is CancellationException) throw failure

                if (unrolledCount == 0) {
                    throw WipeTransactionException(
                        rolledBack = true,
                        unrolledChunksCount = 0,
                        message = "Deletion beech mein fail ho gayi, isliye aapka saara data surakshit wapas restore kar diya gaya hai. Internet check karke dobara try karein.",
                        cause = failure
                    )
                } else {
                    throw WipeTransactionException(
                        rolledBack = false,
                        unrolledChunksCount = unrolledCount,
                        message = "Network tootne ke kaaran deletion aur automatic rollback poora nahi ho saka. Internet judne par dobara try karein.",
                        cause = failure
                    )
                }
            }
        }
    }

    private suspend fun <Ref> rollbackCommittedChunks(
        committedChunks: List<List<CapturedWipeDoc<Ref>>>,
        backend: WipeTransactionBackend<Ref>,
        backoffMs: (Int) -> Long
    ): Int {
        var failedRollbacks = 0
        for (chunk in committedChunks.asReversed()) {
            try {
                runWithRetry(backoffMs) { backend.restoreAtomically(chunk) }
            } catch (_: Exception) {
                failedRollbacks++
            }
        }
        return failedRollbacks
    }

    private suspend fun runWithRetry(
        backoffMs: (Int) -> Long,
        block: suspend () -> Unit
    ) {
        var lastError: Exception? = null
        for (attempt in 0..MAX_RETRY_ATTEMPTS) {
            try {
                block()
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (attempt < MAX_RETRY_ATTEMPTS) {
                    val wait = backoffMs(attempt)
                    if (wait > 0L) delay(wait)
                }
            }
        }
        throw checkNotNull(lastError)
    }
}
