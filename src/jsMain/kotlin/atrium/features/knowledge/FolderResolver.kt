package atrium.features.knowledge

import atrium.core.server.ApiProblem
import atrium.core.server.KnowledgeFolder
import atrium.core.server.KnowledgeFolderCreate
import atrium.core.server.Server

/**
 * Turns folder paths (`docs/api`, relative to the folder [baseId]; null = the root) into folder ids of a base,
 * creating the folders that don't exist yet, parents first (Rules 12 and 19). Existing folders match by name
 * ignoring case, as the server compares them. One resolver per batch: it remembers what it created.
 */
class FolderResolver(
    private val kbId: String,
    private val baseId: String?,
    folders: List<KnowledgeFolder>,
    known: Map<String, String> = emptyMap(),
) {
    private var tree = FolderTree(folders)
    private val created = ArrayList<KnowledgeFolder>(folders)
    private val ids = HashMap<String, String?>().apply { put("", baseId) }

    init {
        for ((path, id) in known) ids[path.trim('/')] = id
    }

    /** Folders this resolver made (to refresh the view). */
    var made: Int = 0
        private set

    suspend fun resolve(path: String): String? {
        val key = FolderTree.segments(path).joinToString("/")
        if (ids.containsKey(key)) return ids[key]
        val parentPath = key.substringBeforeLast('/', "")
        val name = key.substringAfterLast('/')
        val parentId = resolve(parentPath)
        val existing = tree.children(parentId).firstOrNull { it.name.equals(name, ignoreCase = true) }
        val folder =
            existing ?: try {
                Server.knowledge.createKnowledgeFolder(kbId, KnowledgeFolderCreate(name = name, parentId = parentId)).also {
                    made++
                }
            } catch (e: ApiProblem) {
                // Someone else made it in the meantime: read the folders again and use theirs.
                if (e.code != "knowledge.folder_name_taken") throw e
                val fresh = Server.knowledge.listKnowledgeFolders(kbId).items
                created.clear()
                created += fresh
                tree = FolderTree(created)
                tree.children(parentId).firstOrNull { it.name.equals(name, ignoreCase = true) } ?: throw e
            }
        if (existing == null) {
            created += folder
            tree = FolderTree(created)
        }
        ids[key] = folder.id
        return folder.id
    }

    /** Resolve every path (parents first). */
    suspend fun resolveAll(paths: List<String>): Map<String, String?> {
        for (p in KnowledgeLogic.foldersNeeded(paths)) resolve(p)
        return paths.associateWith { ids[FolderTree.segments(it).joinToString("/")] } + ("" to baseId)
    }
}
