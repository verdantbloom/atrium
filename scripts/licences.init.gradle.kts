// Gradle init script used by scripts/licences.mjs: lists the Kotlin libraries the browser bundle is linked from
// (the resolved `jsRuntimeClasspath`) with the licences their POMs declare, as JSON in build/licences/kotlin.json.
//
//   ./gradlew -q -I scripts/licences.init.gradle.kts atriumKotlinLicences
//
// An init script, so the build file stays as the foundation wrote it.
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact
import javax.xml.parsers.DocumentBuilderFactory

rootProject {
    tasks.register("atriumKotlinLicences") {
        val out = layout.buildDirectory.file("licences/kotlin.json")
        outputs.file(out)
        outputs.upToDateWhen { false }
        doLast {
            val config = configurations.getByName("jsRuntimeClasspath")
            val modules =
                config.incoming.resolutionResult.allComponents
                    .map(ResolvedComponentResult::getModuleVersion)
                    .filterNotNull()
                    .filter { it.group.isNotEmpty() }
                    .distinctBy { "${it.group}:${it.name}" }
            val poms =
                dependencies
                    .createArtifactResolutionQuery()
                    .forComponents(config.incoming.resolutionResult.allComponents.map { it.id })
                    .withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java)
                    .execute()
                    .resolvedComponents
                    .associate { c ->
                        val pom = c.getArtifacts(MavenPomArtifact::class.java).filterIsInstance<ResolvedArtifactResult>().firstOrNull()
                        c.id.displayName.substringBeforeLast(':') to pom?.file
                    }
            fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").trim()
            val rows =
                modules.sortedWith(compareBy({ it.group }, { it.name })).map { m ->
                    val key = "${m.group}:${m.name}"
                    val licences = mutableListOf<Pair<String, String>>()
                    var url = ""
                    poms[key]?.let { file ->
                        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                        val ls = doc.getElementsByTagName("license")
                        for (i in 0 until ls.length) {
                            val el = ls.item(i) as org.w3c.dom.Element
                            val name = el.getElementsByTagName("name").item(0)?.textContent ?: ""
                            val lurl = el.getElementsByTagName("url").item(0)?.textContent ?: ""
                            licences += name to lurl
                        }
                        val top = doc.documentElement.childNodes
                        for (i in 0 until top.length) {
                            if (top.item(i).nodeName == "url") url = top.item(i).textContent
                        }
                    }
                    val ls = licences.joinToString(",") { (n, u) -> "{\"name\":\"${esc(n)}\",\"url\":\"${esc(u)}\"}" }
                    "  {\"group\":\"${esc(m.group)}\",\"name\":\"${esc(m.name)}\",\"version\":\"${esc(m.version)}\"," +
                        "\"url\":\"${esc(url)}\",\"licences\":[$ls]}"
                }
            val file = out.get().asFile
            file.parentFile.mkdirs()
            file.writeText("[\n" + rows.joinToString(",\n") + "\n]\n")
            logger.lifecycle("atriumKotlinLicences: ${rows.size} modules -> $file")
        }
    }
}
