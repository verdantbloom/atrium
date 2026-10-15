package atrium.app.pages

import atrium.app.RouteProps
import atrium.core.js.browser
import atrium.core.ui.LoadFailed
import atrium.core.ui.Skeleton
import atrium.core.ui.cx
import kotlinx.coroutines.await
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import kotlin.js.Promise

/** One third-party component in `/licences/third-party.json`. */
@Serializable
data class LicensedComponent(
    val name: String,
    val version: String,
    val licence: String,
    val homepage: String = "",
    /** What it is used for (components loaded at run time). */
    val use: String? = null,
)

/**
 * The build's third-party list (`/licences/third-party.json`, written with the full texts in `third-party.txt` by
 * `scripts/dist.mjs` on every build): the npm packages in the bundle, the Kotlin libraries, what is loaded at run
 * time from this server (Pyodide), and work adapted in Atrium's own code (Feather's icon geometry).
 */
@Serializable
data class ThirdParty(
    val npm: List<LicensedComponent>,
    val kotlin: List<LicensedComponent>,
    val runtime: List<LicensedComponent>,
    val adapted: List<LicensedComponent> = emptyList(),
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): ThirdParty = json.decodeFromString(serializer(), text)
    }
}

private suspend fun loadThirdParty(): ThirdParty {
    val response: dynamic =
        browser.window
            .fetch("/licences/third-party.json")
            .unsafeCast<Promise<dynamic>>()
            .await()
    if (response.ok != true) error("HTTP ${response.status}")
    return ThirdParty.parse(response.text().unsafeCast<Promise<String>>().await())
}

private external interface ComponentListProps : Props {
    var items: List<LicensedComponent>
    var testId: String
}

private val ComponentList =
    FC<ComponentListProps>("LicencesList") { props ->
        ul {
            className = cx("licences-list")
            asDynamic()["data-testid"] = props.testId
            for (c in props.items) {
                li {
                    key = react.Key("${c.name}@${c.version}")
                    span {
                        className = cx("licences-name")
                        if (c.homepage.startsWith("https://") || c.homepage.startsWith("http://")) {
                            a {
                                href = c.homepage
                                asDynamic().target = "_blank"
                                rel = "noopener noreferrer"
                                +c.name
                            }
                        } else {
                            +c.name
                        }
                        span {
                            className = cx("licences-version")
                            +" ${c.version}"
                        }
                    }
                    span {
                        className = cx("licences-meta")
                        +listOfNotNull(c.licence, c.use).joinToString(" · ")
                    }
                }
            }
        }
    }

/** `/licences`: third-party notices, from the list the build generates. */
val LicencesPage =
    FC<RouteProps>("LicencesPage") {
        val (data, setData) = useState<ThirdParty?>(null)
        val (error, setError) = useState<String?>(null)
        val (attempt, setAttempt) = useState(0)
        useEffect(attempt) {
            try {
                setData(loadThirdParty())
                setError(null)
            } catch (e: Throwable) {
                setError("Couldn't load the list of components: ${e.message}")
            }
        }
        div {
            className = cx("ui-page")
            div {
                className = cx("ui-page-head")
                h1 {
                    className = cx("ui-page-title")
                    +"Licences"
                }
            }
            p {
                className = cx("ui-page-sub")
                +"Atrium is built with these open-source components. Thank you to their authors."
            }
            when {
                error != null -> {
                    LoadFailed {
                        message = error
                        onRetry = { setAttempt { it + 1 } }
                    }
                }

                data == null -> {
                    Skeleton { lines = 6 }
                }

                else -> {
                    h2 {
                        className = cx("ui-section-label")
                        +"In this app (${data.npm.size} packages)"
                    }
                    ComponentList {
                        items = data.npm
                        testId = "licences-npm"
                    }
                    h2 {
                        className = cx("ui-section-label")
                        +"Kotlin libraries (${data.kotlin.size})"
                    }
                    ComponentList {
                        items = data.kotlin
                        testId = "licences-kotlin"
                    }
                    h2 {
                        className = cx("ui-section-label")
                        +"Loaded when needed"
                    }
                    ComponentList {
                        items = data.runtime
                        testId = "licences-runtime"
                    }
                    if (data.adapted.isNotEmpty()) {
                        h2 {
                            className = cx("ui-section-label")
                            +"Adapted in Atrium's code"
                        }
                        ComponentList {
                            items = data.adapted
                            testId = "licences-adapted"
                        }
                    }
                }
            }
            h2 {
                className = cx("ui-section-label")
                +"Server"
            }
            ul {
                className = cx("licences-list")
                li {
                    span {
                        className = cx("licences-name")
                        +"atrium-server"
                    }
                    span {
                        className = cx("licences-meta")
                        +"Atrium's own backend (Atrium API v1) · its third-party notices ship with the server"
                    }
                }
            }
            p {
                className = cx("licences-full")
                a {
                    href = "/licences/third-party.txt"
                    asDynamic().target = "_blank"
                    rel = "noopener"
                    +"Full licence texts"
                }
            }
        }
    }
