package atrium.features.knowledge

import atrium.core.server.ApiProblem
import atrium.core.server.FileKnowledgeLink
import atrium.core.server.FilePurpose
import atrium.core.server.FileStatus
import atrium.core.server.FileUploadResult
import atrium.core.server.UserRef
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.promise
import web.blob.Blob
import kotlin.js.Promise
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(DelicateCoroutinesApi::class)
class UploadQueueTest {
    private fun blob(): Blob = js("new Blob(['hello'])").unsafeCast<Blob>()

    private fun result(
        id: String,
        linked: Boolean = true,
    ) = FileUploadResult(
        id,
        "$id.md",
        "text/markdown",
        5,
        "0".repeat(64),
        FilePurpose.Knowledge,
        FileStatus.Pending,
        null,
        null,
        false,
        null,
        null,
        null,
        UserRef("u", "U", null),
        "2026-10-14T07:45:00.000Z",
        "2026-10-14T07:45:00.000Z",
        if (linked) FileKnowledgeLink("kb", null, FileStatus.Pending) else null,
    )

    /** A queue whose uploads wait until the test releases them. */
    private class Fake {
        val gates = LinkedHashMap<String, CompletableDeferred<FileUploadResult>>()
        val started = ArrayList<String>()
        val deleted = ArrayList<String>()
        val queue =
            UploadQueue(
                upload = { _, req, onProgress ->
                    started += req.name
                    onProgress(0.5)
                    gates.getOrPut(req.name) { CompletableDeferred() }.await()
                },
                deleteFile = { deleted += it },
            )

        fun gate(name: String) = gates.getOrPut(name) { CompletableDeferred() }
    }

    @Test
    fun atMostThreeUploadsRunAtATime(): Promise<Unit> =
        GlobalScope.promise {
            val f = Fake()
            val keys = f.queue.enqueue("kb", (1..5).map { UploadRequest(blob(), "f$it", null) })
            delay(20)
            assertEquals(listOf("f1", "f2", "f3"), f.started)
            assertEquals(3, f.queue.value.count { it.state == UploadState.Uploading })
            assertEquals(5, f.queue.inFlight("kb"))
            f.gate("f1").complete(result("f1"))
            delay(20)
            assertEquals(listOf("f1", "f2", "f3", "f4"), f.started)
            assertEquals(4, f.queue.value.size, "a linked upload leaves the queue")
            assertEquals(1, f.queue.landed.value)
            (2..5).forEach { f.gate("f$it").complete(result("f$it")) }
            val outcomes = f.queue.await(keys)
            assertTrue(outcomes.values.all { it is UploadOutcome.Linked })
            assertEquals(0, f.queue.value.size)
            assertEquals(5, f.queue.landed.value)
        }

    @Test
    fun aDuplicateStaysWithItsMessageAndDismissForgetsIt(): Promise<Unit> =
        GlobalScope.promise {
            val f = Fake()
            val keys = f.queue.enqueue("kb", listOf(UploadRequest(blob(), "dup", "folder1")))
            delay(10)
            f.gate("dup").completeExceptionally(ApiProblem(409, "knowledge.duplicate_file", "Duplicate"))
            val outcome =
                f.queue
                    .await(keys)
                    .values
                    .single()
            assertIs<UploadOutcome.Failed>(outcome)
            assertEquals("knowledge.duplicate_file", outcome.code)
            val item = f.queue.value.single()
            assertEquals(UploadState.Failed, item.state)
            assertEquals("folder1", item.folderId)
            assertEquals("Already in this knowledge base (same content).", item.error)
            f.queue.dismiss(item.key)
            delay(10)
            assertEquals(emptyList(), f.queue.value)
            assertEquals(emptyList(), f.deleted, "nothing was stored, so nothing is deleted")
        }

    @Test
    fun anUnlinkedUploadIsAnOrphanThatDismissDeletes(): Promise<Unit> =
        GlobalScope.promise {
            val f = Fake()
            f.queue.enqueue("kb", listOf(UploadRequest(blob(), "lost", null)))
            delay(10)
            f.gate("lost").complete(result("lost", linked = false))
            delay(10)
            val item = f.queue.value.single()
            assertEquals(UploadState.Failed, item.state)
            assertEquals("lost", item.orphanFileId)
            f.queue.dismiss(item.key)
            delay(10)
            assertEquals(listOf("lost"), f.deleted)
        }

    @Test
    fun retryRunsAFailedUploadAgain(): Promise<Unit> =
        GlobalScope.promise {
            val f = Fake()
            f.queue.enqueue("kb", listOf(UploadRequest(blob(), "flaky", null)))
            delay(10)
            f.gate("flaky").completeExceptionally(ApiProblem(0, ApiProblem.NETWORK_ERROR, "offline"))
            delay(10)
            val key =
                f.queue.value
                    .single()
                    .key
            f.gates.remove("flaky")
            f.queue.retry(key)
            delay(10)
            assertEquals(
                UploadState.Uploading,
                f.queue.value
                    .single()
                    .state,
            )
            f.gate("flaky").complete(result("flaky"))
            delay(10)
            assertEquals(emptyList(), f.queue.value)
            assertEquals(listOf("flaky", "flaky"), f.started)
        }
}
