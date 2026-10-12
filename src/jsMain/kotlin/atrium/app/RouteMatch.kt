package atrium.app

/**
 * Path patterns: `/c/:id`, `/workspace/models/new`, `/notes/` + `*` (rest). Pure functions (unit-tested in RouteMatchTest).
 */
object RouteMatch {
    /** Parameters if [path] matches [pattern], else null. A last segment `*` captures the rest as `"*"`. */
    fun match(
        pattern: String,
        path: String,
    ): Map<String, String>? {
        val p = segments(pattern)
        val s = segments(path)
        val splat = p.lastOrNull() == "*"
        val fixed = if (splat) p.dropLast(1) else p
        if (splat) {
            if (s.size < fixed.size) return null
        } else if (s.size != fixed.size) {
            return null
        }
        val params = LinkedHashMap<String, String>()
        for ((i, seg) in fixed.withIndex()) {
            val actual = s[i]
            when {
                seg.startsWith(":") -> params[seg.drop(1)] = decode(actual)
                seg != actual -> return null
            }
        }
        if (splat) params["*"] = s.drop(fixed.size).joinToString("/") { decode(it) }
        return params
    }

    /** Sort key: static segments beat params, params beat splats, longer beats shorter. Lower sorts first. */
    fun specificity(pattern: String): Int {
        val segs = segments(pattern)
        var score = 0
        for (seg in segs) {
            score +=
                when {
                    seg == "*" -> 1
                    seg.startsWith(":") -> 10
                    else -> 100
                }
        }
        return -score
    }

    /** The first pattern (by [specificity]) that matches [path], with its parameters. */
    fun <T> best(
        candidates: List<Pair<String, T>>,
        path: String,
    ): Pair<T, Map<String, String>>? {
        for ((pattern, value) in candidates.sortedBy { specificity(it.first) }) {
            val params = match(pattern, path) ?: continue
            return value to params
        }
        return null
    }

    private fun segments(path: String): List<String> = path.split('/').filter { it.isNotEmpty() }

    private fun decode(s: String): String =
        try {
            decodeURIComponent(s)
        } catch (_: Throwable) {
            s
        }
}

private external fun decodeURIComponent(s: String): String
