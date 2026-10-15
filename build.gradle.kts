// Atrium: the Kotlin/JS web frontend. Every dependency the feature tasks need is declared here once.
// Feature tasks never edit this file (see CONVENTIONS.md).
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktlint)
}

group = "atrium"
version = "0.1.0"

kotlin {
    js {
        outputModuleName.set("atrium")
        browser {
            commonWebpackConfig {
                outputFileName = "atrium.js"
                cssSupport { enabled.set(true) }
            }
            testTask {
                useKarma {
                    useChromeHeadless()
                }
            }
        }
        binaries.executable()
    }

    compilerOptions {
        allWarningsAsErrors.set(true)
        optIn.addAll(
            "kotlinx.coroutines.DelicateCoroutinesApi",
            "kotlin.js.ExperimentalJsExport",
            // @EncodeDefault on the discriminators of the generated API models (atrium.core.server).
            "kotlinx.serialization.ExperimentalSerializationApi",
        )
    }

    sourceSets {
        jsMain.dependencies {
            implementation(project.dependencies.platform(libs.kotlin.wrappers.bom))
            implementation(libs.kotlin.react)
            implementation(libs.kotlin.react.dom)
            implementation(libs.kotlin.browser)
            implementation(libs.kotlin.web)
            implementation(libs.kotlin.js)
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)

            implementation(
                npm(
                    "markdown-it",
                    libs.versions.npm.markdown.it
                        .get(),
                ),
            )
            implementation(
                npm(
                    "dompurify",
                    libs.versions.npm.dompurify
                        .get(),
                ),
            )
            implementation(
                npm(
                    "highlight.js",
                    libs.versions.npm.highlight.js
                        .get(),
                ),
            )
            implementation(
                npm(
                    "katex",
                    libs.versions.npm.katex
                        .get(),
                ),
            )
            implementation(
                npm(
                    "yjs",
                    libs.versions.npm.yjs
                        .get(),
                ),
            )
            implementation(
                npm(
                    "y-protocols",
                    libs.versions.npm.y.protocols
                        .get(),
                ),
            )
            implementation(
                npm(
                    "y-codemirror.next",
                    libs.versions.npm.y.codemirror.next
                        .get(),
                ),
            )
            implementation(
                npm(
                    "codemirror",
                    libs.versions.npm.codemirror
                        .asProvider()
                        .get(),
                ),
            )
            implementation(
                npm(
                    "@codemirror/state",
                    libs.versions.npm.codemirror.state
                        .get(),
                ),
            )
            implementation(
                npm(
                    "@codemirror/view",
                    libs.versions.npm.codemirror.view
                        .get(),
                ),
            )
            implementation(
                npm(
                    "@codemirror/commands",
                    libs.versions.npm.codemirror.commands
                        .get(),
                ),
            )
            implementation(
                npm(
                    "@codemirror/language",
                    libs.versions.npm.codemirror.language
                        .get(),
                ),
            )
            implementation(
                npm(
                    "@codemirror/lang-markdown",
                    libs.versions.npm.codemirror.lang.markdown
                        .get(),
                ),
            )
            implementation(
                npm(
                    "@fontsource/jetbrains-mono",
                    libs.versions.npm.fontsource.jetbrains.mono
                        .get(),
                ),
            )
        }
        jsTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

ktlint {
    version.set(libs.versions.ktlint.cli)
}

// The Kotlin libraries the browser bundle is linked from (the resolved `jsRuntimeClasspath`) with the licences their
// POMs declare, as JSON in build/licences/kotlin.json, for the third-party notices (scripts/licences.mjs).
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
                .forComponents(
                    config.incoming.resolutionResult.allComponents
                        .map { it.id },
                ).withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java)
                .execute()
                .resolvedComponents
                .associate { c ->
                    val pom = c.getArtifacts(MavenPomArtifact::class.java).filterIsInstance<ResolvedArtifactResult>().firstOrNull()
                    c.id.displayName.substringBeforeLast(':') to pom?.file
                }

        fun esc(s: String) =
            s
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", " ")
                .trim()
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

// Finish the production build in place: content-hashed entry script and stylesheet, index.html pointing at them, the
// third-party notices, and the size report (scripts/dist.mjs). Runs after every `jsBrowserDistribution`.
val atriumDist =
    tasks.register<Exec>("atriumDist") {
        dependsOn("atriumKotlinLicences")
        val dist = layout.buildDirectory.dir("dist/js/productionExecutable")
        commandLine("node", "scripts/dist.mjs", dist.get().asFile.absolutePath)
        workingDir = rootDir
        outputs.upToDateWhen { false }
    }
tasks.named("jsBrowserDistribution") { finalizedBy(atriumDist) }

// The clean-room check (CLEAN-ROOM.md): no name or term of the origin project, the CSP forms agree, none of the
// retired backend API (scripts/check.sh, which also runs scripts/check-retired.sh). Part of `check`, so of `build`.
val cleanRoomCheck =
    tasks.register<Exec>("cleanRoomCheck") {
        group = "verification"
        description = "Runs scripts/check.sh (clean-room names and terms, CSP, retired API)."
        commandLine("bash", "scripts/check.sh")
        workingDir = rootDir
        outputs.upToDateWhen { false }
    }
tasks.named("check") { dependsOn(cleanRoomCheck) }
