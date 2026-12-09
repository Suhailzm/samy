package com.example

import com.example.data.CapturedWipeDoc
import com.example.data.TransactionalWipeExecutor
import com.example.data.WipeTransactionBackend
import com.example.data.WipeTransactionException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionalWipeExecutorTest {

    private fun generateDocs(uid: String, count: Int): List<CapturedWipeDoc<String>> {
        val collections = listOf("projects", "shoots", "payments")
        return (1..count).map { idx ->
            val col = collections[idx % collections.size]
            val path = "users/$uid/$col/doc_$idx"
            CapturedWipeDoc(
                ref = path,
                path = path,
                data = mapOf("userId" to uid, "index" to idx, "collection" to col)
            )
        }
    }

    @Test
    fun singleAtomicTransaction_deletesUpTo500DocsAllOrNothing() = runTest {
        val uid = "user_1"
        val docs = generateDocs(uid, 120)
        val liveStore = docs.associate { it.path to it.data }.toMutableMap()
        var deleteCalls = 0
        var restoreCalls = 0

        val backend = object : WipeTransactionBackend<String> {
            override suspend fun deleteAtomically(docs: List<CapturedWipeDoc<String>>) {
                deleteCalls++
                docs.forEach { liveStore.remove(it.path) }
            }

            override suspend fun restoreAtomically(docs: List<CapturedWipeDoc<String>>) {
                restoreCalls++
                docs.forEach { liveStore[it.path] = it.data }
            }
        }

        TransactionalWipeExecutor.execute(uid, docs, backend, backoffMs = { 0L })
        assertEquals(1, deleteCalls)
        assertEquals(0, restoreCalls)
        assertTrue(liveStore.isEmpty())
    }

    @Test
    fun singleAtomicTransaction_failureDeletesZeroDocs() = runTest {
        val uid = "user_1"
        val docs = generateDocs(uid, 200)
        val liveStore = docs.associate { it.path to it.data }.toMutableMap()
        var deleteAttempts = 0

        val backend = object : WipeTransactionBackend<String> {
            override suspend fun deleteAtomically(docs: List<CapturedWipeDoc<String>>) {
                deleteAttempts++
                throw IllegalStateException("Firestore unavailable")
            }

            override suspend fun restoreAtomically(docs: List<CapturedWipeDoc<String>>) {
                throw AssertionError("Restore should not run when single transaction never committed")
            }
        }

        var caught: WipeTransactionException? = null
        try {
            TransactionalWipeExecutor.execute(uid, docs, backend, backoffMs = { 0L })
        } catch (e: WipeTransactionException) {
            caught = e
        }

        assertTrue(caught != null)
        assertTrue(caught!!.rolledBack)
        assertEquals(TransactionalWipeExecutor.MAX_RETRY_ATTEMPTS + 1, deleteAttempts)
        assertEquals(200, liveStore.size)
    }

    @Test
    fun multiChunkWipe_retriesTransientErrorAndSucceeds() = runTest {
        val uid = "user_large"
        val docs = generateDocs(uid, 1000) // 450 + 450 + 100
        val liveStore = docs.associate { it.path to it.data }.toMutableMap()
        var chunk2FailuresLeft = 1
        var totalDeleteCalls = 0

        val backend = object : WipeTransactionBackend<String> {
            override suspend fun deleteAtomically(docs: List<CapturedWipeDoc<String>>) {
                totalDeleteCalls++
                if (totalDeleteCalls == 2 && chunk2FailuresLeft > 0) {
                    chunk2FailuresLeft--
                    throw IllegalStateException("Transient network glitch")
                }
                docs.forEach { liveStore.remove(it.path) }
            }

            override suspend fun restoreAtomically(docs: List<CapturedWipeDoc<String>>) {
                throw AssertionError("No rollback needed when retry succeeds")
            }
        }

        TransactionalWipeExecutor.execute(uid, docs, backend, backoffMs = { 0L })
        assertTrue(liveStore.isEmpty())
        assertEquals(4, totalDeleteCalls) // chunk1 + chunk2(fail) + chunk2(ok) + chunk3
    }

    @Test
    fun multiChunkWipe_permanentMidFailureRollsBackCommittedChunksAndPreventsPartialDeletion() = runTest {
        val uid = "user_large"
        val docs = generateDocs(uid, 1000) // 450 + 450 + 100
        val originalSnapshot = docs.associate { it.path to it.data }
        val liveStore = originalSnapshot.toMutableMap()
        var succeededChunks = 0
        var restoredChunks = 0

        val backend = object : WipeTransactionBackend<String> {
            override suspend fun deleteAtomically(docs: List<CapturedWipeDoc<String>>) {
                if (succeededChunks >= 1) {
                    throw IllegalStateException("Permanent failure on chunk #2")
                }
                docs.forEach { liveStore.remove(it.path) }
                succeededChunks++
            }

            override suspend fun restoreAtomically(docs: List<CapturedWipeDoc<String>>) {
                docs.forEach { liveStore[it.path] = it.data }
                restoredChunks++
            }
        }

        var caught: WipeTransactionException? = null
        try {
            TransactionalWipeExecutor.execute(uid, docs, backend, backoffMs = { 0L })
        } catch (e: WipeTransactionException) {
            caught = e
        }

        assertTrue("Must throw WipeTransactionException on mid-wipe failure", caught != null)
        assertTrue("Rollback must be reported as complete", caught!!.rolledBack)
        assertEquals(0, caught.unrolledChunksCount)
        assertEquals(1, restoredChunks)
        // ZERO partial deletion: every single one of the 1,000 docs is restored identically!
        assertEquals(originalSnapshot.size, liveStore.size)
        assertEquals(originalSnapshot, liveStore)
    }

    @Test
    fun multiChunkWipe_reportsHonestFailureIfRollbackAlsoCannotReachServer() = runTest {
        val uid = "user_offline_midway"
        val docs = generateDocs(uid, 600) // 450 + 150
        var chunk1Deleted = false

        val backend = object : WipeTransactionBackend<String> {
            override suspend fun deleteAtomically(docs: List<CapturedWipeDoc<String>>) {
                if (!chunk1Deleted) {
                    chunk1Deleted = true
                    return
                }
                throw IllegalStateException("Network completely lost")
            }

            override suspend fun restoreAtomically(docs: List<CapturedWipeDoc<String>>) {
                throw IllegalStateException("Still offline during rollback")
            }
        }

        var caught: WipeTransactionException? = null
        try {
            TransactionalWipeExecutor.execute(uid, docs, backend, backoffMs = { 0L })
        } catch (e: WipeTransactionException) {
            caught = e
        }

        assertTrue(caught != null)
        assertFalse(caught!!.rolledBack)
        assertEquals(1, caught.unrolledChunksCount)
    }

    @Test
    fun pathAllowlistGuard_refusesPrivacySettingsProfileAndOtherUsersBeforeAnyDelete() = runTest {
        val uid = "user_1"
        var deleteCalled = false
        val backend = object : WipeTransactionBackend<String> {
            override suspend fun deleteAtomically(docs: List<CapturedWipeDoc<String>>) {
                deleteCalled = true
            }

            override suspend fun restoreAtomically(docs: List<CapturedWipeDoc<String>>) = Unit
        }

        val forbiddenPaths = listOf(
            "users/$uid/settings/privacy_lock",
            "users/$uid",
            "users/other_user/projects/p1"
        )

        for (badPath in forbiddenPaths) {
            var refused = false
            try {
                TransactionalWipeExecutor.execute(
                    uid = uid,
                    docs = listOf(CapturedWipeDoc(badPath, badPath, emptyMap())),
                    backend = backend,
                    backoffMs = { 0L }
                )
            } catch (_: IllegalStateException) {
                refused = true
            }
            assertTrue("Must refuse out-of-scope path $badPath", refused)
            assertFalse("Must never touch backend when path is out-of-scope", deleteCalled)
        }
    }
}
