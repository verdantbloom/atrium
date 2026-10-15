package atrium.features.images

import atrium.core.realtime.ImageJobChangedData
import atrium.core.server.ApiProblem
import atrium.core.server.FieldError
import atrium.core.server.Image
import atrium.core.server.ImageEngine
import atrium.core.server.ImageJob
import atrium.core.server.ImageJobRequest
import atrium.core.server.ImageMode
import atrium.core.server.JobStatus
import atrium.core.server.Problem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun image(
    id: String,
    createdAt: String = "2026-10-14T08:00:00.000Z",
    prompt: String = "A lighthouse",
) = Image(
    id = id,
    fileId = "f-$id",
    contentUrl = "/api/v1/files/f-$id/content",
    mediaType = "image/png",
    width = 64,
    height = 64,
    sizeBytes = 100,
    mode = ImageMode.Generate,
    prompt = prompt,
    negativePrompt = null,
    revisedPrompt = null,
    model = null,
    engine = ImageEngine.Openai,
    sourceImageIds = emptyList(),
    jobId = null,
    chatId = null,
    messageId = null,
    createdAt = createdAt,
)

private fun job(
    id: String,
    status: JobStatus = JobStatus.Queued,
    images: List<Image> = emptyList(),
    n: Int = 1,
) = ImageJob(
    id = id,
    status = status,
    mode = ImageMode.Generate,
    request = ImageJobRequest("A lighthouse", null, "512x512", n, null, null, null, emptyList(), emptyList(), null),
    engine = ImageEngine.Openai,
    model = null,
    revisedPrompt = null,
    images = images,
    error = null,
    chatId = null,
    messageId = null,
    createdAt = "2026-10-14T08:00:00.000Z",
    updatedAt = "2026-10-14T08:00:00.000Z",
    startedAt = null,
    finishedAt = null,
)

private fun event(
    id: String,
    status: String,
    imageIds: List<String> = emptyList(),
) = ImageJobChangedData(imageJobId = id, status = status, imageIds = imageIds)

class ImagesValidationTest {
    @Test
    fun sizesAreWidthByHeightBetween64And4096() {
        assertNull(ImagesLogic.sizeError("1024x1024", autoAllowed = false))
        assertNull(ImagesLogic.sizeError(" 64x4096 ", autoAllowed = false))
        // IMG-6: the shapes the server refuses are refused here too.
        assertTrue(ImagesLogic.sizeError("1024*1024", autoAllowed = false) != null)
        assertTrue(ImagesLogic.sizeError("10x10", autoAllowed = false) != null)
        assertTrue(ImagesLogic.sizeError("5000x5000", autoAllowed = false) != null)
        assertTrue(ImagesLogic.sizeError("63x512", autoAllowed = false) != null)
        assertTrue(ImagesLogic.sizeError("01024x1024", autoAllowed = false) != null)
        assertTrue(ImagesLogic.sizeError("", autoAllowed = false) != null)
    }

    @Test
    fun autoOnlyWhenTheEngineTakesIt() {
        assertNull(ImagesLogic.sizeError("auto", autoAllowed = true))
        assertTrue(ImagesLogic.sizeError("auto", autoAllowed = false) != null)
        assertTrue(ImagesLogic.sizeChoices("1024x1024", autoSize = true, edit = false).any { it.value == "auto" })
        assertFalse(ImagesLogic.sizeChoices("1024x1024", autoSize = false, edit = false).any { it.value == "auto" })
    }

    @Test
    fun sizeChoicesStartWithTheConfiguredSize() {
        val choices = ImagesLogic.sizeChoices("512x512", autoSize = false, edit = false)
        assertEquals("", choices.first().value)
        assertEquals("Default (512 × 512)", choices.first().label)
        assertEquals(ImagesLogic.CUSTOM, choices.last().value)
        assertEquals("Same as the source", ImagesLogic.sizeChoices(null, autoSize = false, edit = true).first().label)
    }

    @Test
    fun nIsOneToFour() {
        assertNull(ImagesLogic.nError(1))
        assertNull(ImagesLogic.nError(4))
        assertTrue(ImagesLogic.nError(0) != null)
        assertTrue(ImagesLogic.nError(5) != null)
        assertTrue(ImagesLogic.nError(3, maxN = 2) != null)
    }

    @Test
    fun formValidationByField() {
        val empty = ImageForm(prompt = "   ", size = ImagesLogic.CUSTOM, customSize = "10x10", n = 5)
        val errs = ImagesLogic.validate(empty, autoAllowed = false)
        assertEquals(setOf("prompt", "size", "n"), errs.keys)
        assertEquals("Describe the image first.", errs["prompt"])

        val long = ImageForm(prompt = "x".repeat(4001))
        assertTrue(ImagesLogic.validate(long, false).getValue("prompt").contains("4000"))

        val edit = ImageForm(mode = ImageMode.Edit, prompt = "Make it blue")
        assertEquals(setOf("source"), ImagesLogic.validate(edit, false).keys)
        assertTrue(ImagesLogic.validate(edit.copy(sourceImageIds = listOf("a")), false).isEmpty())
        assertEquals(
            setOf("source"),
            ImagesLogic.validate(edit.copy(sourceImageIds = listOf("a", "b", "c"), sourceFileIds = listOf("d", "e")), false).keys,
        )
    }

    @Test
    fun requestLeavesDefaultsOut() {
        val r = ImagesLogic.request(ImageForm(prompt = "  A kite  ", n = 2, negativePrompt = " "))
        assertEquals("A kite", r.prompt)
        assertNull(r.size)
        assertNull(r.negativePrompt)
        assertNull(r.sourceImageIds)
        assertEquals(2, r.n)
        val custom = ImagesLogic.request(ImageForm(prompt = "x", size = ImagesLogic.CUSTOM, customSize = " 640x480 "))
        assertEquals("640x480", custom.size)
        val edit = ImagesLogic.request(ImageForm(mode = ImageMode.Edit, prompt = "x", negativePrompt = "blur", sourceFileIds = listOf("f1")))
        assertEquals(listOf("f1"), edit.sourceFileIds)
        assertNull(edit.sourceImageIds)
        assertNull(edit.negativePrompt)
    }

    @Test
    fun sourceFiles() {
        assertNull(ImagesLogic.sourceFileError("image/png", 1000.0))
        assertTrue(ImagesLogic.sourceFileError("application/pdf", 1000.0) != null)
        assertTrue(ImagesLogic.sourceFileError("image/svg+xml", 1000.0) != null)
        assertTrue(ImagesLogic.sourceFileError("image/jpeg", 21.0 * 1024 * 1024) != null)
    }

    @Test
    fun availabilityFromMe() {
        val features = mapOf("image_generation" to true, "image_edit" to false)
        val perms = mapOf("features.image_generation" to true, "features.image_edit" to true)
        assertEquals(Availability.On, ImagesLogic.availability(features, perms, edit = false))
        assertEquals(Availability.Off, ImagesLogic.availability(features, perms, edit = true))
        assertEquals(Availability.NotAllowed, ImagesLogic.availability(features, mapOf("features.image_generation" to false), edit = false))
        assertEquals(Availability.Off, ImagesLogic.availability(null, null, edit = false))
    }
}

class ImageJobsLogicTest {
    @Test
    fun eventsMoveATrackedJobAndAskForTheResultWhenFinished() {
        val jobs = listOf(job("j1"), job("j2", JobStatus.Succeeded))
        val (running, fetch1) = ImagesLogic.apply(jobs, event("j1", "running"))
        assertEquals(JobStatus.Running, running[0].status)
        assertFalse(fetch1)
        val (done, fetch2) = ImagesLogic.apply(running, event("j1", "succeeded", listOf("i1")))
        assertEquals(JobStatus.Succeeded, done[0].status)
        assertTrue(fetch2)
    }

    @Test
    fun untrackedJobsAndLateEventsChangeNothing() {
        val jobs = listOf(job("j1", JobStatus.Cancelled))
        assertEquals(jobs to false, ImagesLogic.apply(jobs, event("other", "succeeded")))
        // A "running" event that arrives after the cancel answer doesn't bring the job back.
        assertEquals(jobs to false, ImagesLogic.apply(jobs, event("j1", "running")))
    }

    @Test
    fun eventsThatBeatTheCreateAnswerAreApplied() {
        // The job started (and finished) while its POST answer was on the way: the answer says "queued".
        val created = job("j9", JobStatus.Queued)
        val (running, fetchRunning) = ImagesLogic.addWithEarly(emptyList(), created, listOf(event("j9", "running")))
        assertEquals(JobStatus.Running, running.single().status)
        assertFalse(fetchRunning)
        val (done, fetchDone) =
            ImagesLogic.addWithEarly(emptyList(), created, listOf(event("j9", "running"), event("j9", "succeeded", listOf("i1"))))
        assertEquals(JobStatus.Succeeded, done.single().status)
        assertTrue(fetchDone)
    }

    @Test
    fun aJobNeverMovesBackToQueued() {
        // The server can publish a job's "queued" after its "running" (seen with one job at a time).
        val (running, _) = ImagesLogic.addWithEarly(emptyList(), job("j9", JobStatus.Queued), listOf(event("j9", "running"), event("j9", "queued")))
        assertEquals(JobStatus.Running, running.single().status)
        assertEquals(running to false, ImagesLogic.apply(running, event("j9", "queued")))
        assertEquals(running, ImagesLogic.replace(running, job("j9", JobStatus.Queued)))
    }

    @Test
    fun replaceNeverGoesBackToUnfinished() {
        val finished = job("j1", JobStatus.Succeeded, listOf(image("i1")))
        val stale = job("j1", JobStatus.Running)
        assertEquals(listOf(finished), ImagesLogic.replace(listOf(finished), stale))
        // the fetched result (with its images) replaces a status-only update
        val statusOnly = job("j1", JobStatus.Succeeded)
        assertEquals(listOf(finished), ImagesLogic.replace(listOf(statusOnly), finished))
        assertEquals(listOf(finished), ImagesLogic.replace(listOf(finished), statusOnly))
    }

    @Test
    fun addPutsNewJobsFirst() {
        val list = ImagesLogic.add(listOf(job("j1")), job("j2"))
        assertEquals(listOf("j2", "j1"), list.map { it.id })
        assertEquals(listOf("j2", "j1"), ImagesLogic.add(list, job("j1", JobStatus.Running)).map { it.id })
        assertEquals(listOf("j2"), ImagesLogic.unfinished(ImagesLogic.add(list, job("j1", JobStatus.Failed))).map { it.id })
    }

    @Test
    fun deletedImagesLeaveTheJobs() {
        val jobs = listOf(job("j1", JobStatus.Succeeded, listOf(image("a"), image("b"))))
        assertEquals(listOf("b"), ImagesLogic.withoutImage(jobs, "a")[0].images.map { it.id })
    }
}

class ImagesGalleryTest {
    @Test
    fun mergeKeepsEveryImageOnceNewestFirst() {
        val current = listOf(image("c", "2026-10-14T08:00:03.000Z"), image("a", "2026-10-14T08:00:01.000Z"))
        val incoming = listOf(image("d1", "2026-10-14T08:00:05.000Z"), image("d2", "2026-10-14T08:00:05.000Z"), image("c", "2026-10-14T08:00:03.000Z"))
        val merged = ImagesLogic.mergeGallery(current, incoming)
        assertEquals(listOf("d2", "d1", "c", "a"), merged.map { it.id })
    }

    @Test
    fun mergeOfAPageAppendsOlderImages() {
        val first = listOf(image("b", "2026-10-14T08:00:02.000Z"))
        val older = listOf(image("a", "2026-10-14T08:00:01.000Z"))
        assertEquals(listOf("b", "a"), ImagesLogic.mergeGallery(first, older).map { it.id })
    }
}

class ImagesWordsTest {
    private fun problem(
        status: Int,
        code: String,
        errors: List<FieldError> = emptyList(),
    ) = ApiProblem(status, code, "title", "detail", errors = errors)

    @Test
    fun refusedRequests() {
        assertEquals("You can't edit images. Ask an admin for access.", ImagesLogic.errorText(problem(403, "permission_denied"), edit = true))
        assertTrue(ImagesLogic.errorText(problem(403, "feature_disabled"), edit = true).startsWith("You can't edit images"))
        assertEquals("You can't create images. Ask an admin for access.", ImagesLogic.errorText(problem(403, "permission_denied"), edit = false))
        assertEquals("Image creation is switched off on this server.", ImagesLogic.errorText(problem(403, "feature_disabled"), edit = false))
        assertTrue(ImagesLogic.errorText(problem(409, "images.queue_full"), edit = false).contains("10 images"))
        assertEquals(
            "Size is wrong",
            ImagesLogic.errorText(problem(422, "validation_failed", listOf(FieldError("size", "format", "Size is wrong"))), edit = false),
        )
        assertEquals("detail", ImagesLogic.errorText(problem(500, "internal_error"), edit = false))
    }

    @Test
    fun failedJobs() {
        fun p(
            code: String,
            detail: String? = null,
        ) = Problem("t", "Title", 500, code, detail, "r", emptyList())
        assertTrue(ImagesLogic.jobErrorText(p("images.empty_result")).startsWith("The image service sent nothing back"))
        assertEquals("The image service failed: boom", ImagesLogic.jobErrorText(p("upstream_error", "boom")))
        assertEquals("The image service took too long to answer.", ImagesLogic.jobErrorText(p("upstream_timeout")))
        assertEquals("Title", ImagesLogic.jobErrorText(p("other")))
        assertEquals("The image couldn't be created.", ImagesLogic.jobErrorText(null))
    }

    @Test
    fun namesAndHelpers() {
        assertEquals("atrium-a-lighthouse-at-dusk.png", ImagesLogic.downloadName("A lighthouse at dusk!"))
        assertEquals("atrium-a-lighthouse-2.jpg", ImagesLogic.downloadName("A lighthouse", 1, "image/jpeg"))
        assertEquals("atrium-image.png", ImagesLogic.downloadName(null))
        assertEquals("abc", ImagesLogic.fileIdOf("/api/v1/files/abc/content"))
        assertEquals("abc", ImagesLogic.fileIdOf("http://x/api/v1/files/abc/content?disposition=inline"))
        assertNull(ImagesLogic.fileIdOf("/api/v1/images/abc"))
        assertEquals(0, ImagesLogic.step(2, 1, 3))
        assertEquals(2, ImagesLogic.step(0, -1, 3))
        assertEquals("OpenAI · dall-e-2 · 512 × 512", ImagesLogic.engineSummary(ImageEngine.Openai, "dall-e-2", "512x512"))
        assertEquals("", ImagesLogic.engineSummary(null, null, null))
    }
}
