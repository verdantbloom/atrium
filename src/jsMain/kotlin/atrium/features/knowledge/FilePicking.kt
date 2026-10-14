package atrium.features.knowledge

import atrium.core.js.browser
import kotlinx.coroutines.await
import web.blob.Blob
import kotlin.js.Promise

/** A browser `File` with the path it had inside a picked or dropped folder (`docs/a.md`; just `a.md` for files). */
data class LocalFile(
    val file: dynamic,
    val relativePath: String,
) {
    val name: String get() = file.name.unsafeCast<String>()
    val size: Long get() = (file.size.unsafeCast<Double>()).toLong()
    val blob: Blob get() = file.unsafeCast<Blob>()

    fun picked(): PickedPath = PickedPath(relativePath, size)
}

/** Reading files the user picked or dropped, folders included. */
object FilePicking {
    /** Files of an `<input type=file>` (with `webkitdirectory`, each has a `webkitRelativePath`). */
    fun fromInput(input: dynamic): List<LocalFile> {
        val list = input.files ?: return emptyList()
        val n = list.length.unsafeCast<Int>()
        return (0 until n).map { i ->
            val f = list.item(i)
            val rel = (f.webkitRelativePath as? String)?.takeIf { it.isNotEmpty() } ?: f.name.unsafeCast<String>()
            LocalFile(f, rel)
        }
    }

    /** Whether a drag carries files (not text or a link). */
    fun dragHasFiles(event: dynamic): Boolean {
        val types = event.dataTransfer?.types ?: return false
        val n = types.length.unsafeCast<Int>()
        return (0 until n).any { types[it] == "Files" }
    }

    /**
     * The files of a drop, walking dropped folders (`webkitGetAsEntry`). The entries must be taken synchronously
     * inside the drop handler, so call [entriesOf] there and [walk] afterwards.
     */
    fun entriesOf(dataTransfer: dynamic): List<dynamic> {
        val items = dataTransfer?.items ?: return emptyList()
        val n = items.length.unsafeCast<Int>()
        val out = mutableListOf<dynamic>()
        for (i in 0 until n) {
            val item = items[i]
            if (item.kind != "file") continue
            val entry = if (item.webkitGetAsEntry != undefined) item.webkitGetAsEntry() else null
            if (entry != null) {
                out.add(entry)
            } else {
                val file = item.getAsFile()
                if (file != null) {
                    val wrapper: dynamic = js("({})")
                    wrapper.file0 = file
                    out.add(wrapper)
                }
            }
        }
        return out
    }

    suspend fun walk(entries: List<dynamic>): List<LocalFile> {
        val out = mutableListOf<LocalFile>()
        for (e in entries) walkEntry(e, "", out)
        return out
    }

    private suspend fun walkEntry(
        entry: dynamic,
        prefix: String,
        out: MutableList<LocalFile>,
    ) {
        val name: String = entry.name?.unsafeCast<String>() ?: ""
        if (entry.file0 != undefined) {
            out += LocalFile(entry.file0, entry.file0.name.unsafeCast<String>())
            return
        }
        if (entry.isFile == true) {
            val file =
                Promise<dynamic> { resolve, reject ->
                    entry.file({ f: dynamic -> resolve(f) }, { e: dynamic ->
                        reject(
                            Throwable(e?.message?.toString() ?: "read failed"),
                        )
                    })
                }.await()
            out += LocalFile(file, KnowledgeLogic.joinPath(prefix, name))
        } else if (entry.isDirectory == true) {
            val path = KnowledgeLogic.joinPath(prefix, name)
            val reader = entry.createReader()
            // readEntries returns at most ~100 entries per call: read until it returns none.
            while (true) {
                val batch =
                    Promise<dynamic> { resolve, reject ->
                        reader.readEntries({ list: dynamic -> resolve(list) }, { e: dynamic ->
                            reject(
                                Throwable(e?.message?.toString() ?: "read failed"),
                            )
                        })
                    }.await()
                val n = batch.length.unsafeCast<Int>()
                if (n == 0) break
                for (i in 0 until n) walkEntry(batch[i], path, out)
            }
        }
    }

    /** SHA-256 of a file's bytes as lower-case hex (`crypto.subtle`), as the sync manifest sends it. */
    suspend fun sha256(file: dynamic): String {
        val buffer = (file.arrayBuffer().unsafeCast<Promise<dynamic>>()).await()
        val digest =
            (
                browser.crypto.subtle
                    .digest("SHA-256", buffer)
                    .unsafeCast<Promise<dynamic>>()
            ).await()
        val bytes: dynamic = js("Array.from(new Uint8Array(digest))")
        return KnowledgeLogic.hex(bytes.unsafeCast<Array<Int>>().toIntArray())
    }
}
