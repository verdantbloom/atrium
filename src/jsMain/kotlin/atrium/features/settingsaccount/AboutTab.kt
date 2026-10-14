package atrium.features.settingsaccount

import atrium.app.ATRIUM_VERSION
import atrium.core.i18n.t
import atrium.core.nav.Link
import atrium.core.session.Auth
import atrium.core.state.useStore
import atrium.core.ui.Icon
import atrium.core.ui.IconName
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.dd
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.dl
import react.dom.html.ReactHTML.dt

/** Settings › About: versions and the third-party notices. */
val AboutTab =
    FC<Props>("AboutTab") {
        val instance = useStore(Auth).instance
        div {
            className = cx("settings-account-stack")
            Section {
                title = t("settings-account.about.title", "About Atrium")
                description = t("settings-account.about.desc", "A web app for chatting with your models, notes and knowledge.")
                testId = "settings-about"
                div {
                    className = cx("settings-account-about")
                    Icon {
                        name = IconName.Mark
                        size = 28
                    }
                    dl {
                        className = cx("settings-account-facts")
                        div {
                            dt { +t("settings-account.about.app", "Atrium") }
                            dd {
                                asDynamic()["data-testid"] = "settings-about-version"
                                +ATRIUM_VERSION
                            }
                        }
                        div {
                            dt { +t("settings-account.about.server", "Server") }
                            dd {
                                asDynamic()["data-testid"] = "settings-about-server"
                                +(instance?.serverVersion?.takeIf { it.isNotEmpty() } ?: t("settings-account.about.unknown", "unknown"))
                            }
                        }
                        div {
                            dt { +t("settings-account.about.api", "API") }
                            dd {
                                asDynamic()["data-testid"] = "settings-about-api"
                                +(instance?.apiVersion?.takeIf { it.isNotEmpty() } ?: t("settings-account.about.unknown", "unknown"))
                            }
                        }
                        instance?.name?.takeIf { it.isNotBlank() && it != "Atrium" }?.let { name ->
                            div {
                                dt { +t("settings-account.about.instance", "This server") }
                                dd { +name }
                            }
                        }
                    }
                }
            }
            Section {
                title = t("settings-account.about.licences", "Licences")
                description =
                    t(
                        "settings-account.about.licences-desc",
                        "Atrium is built on open-source components: React and Kotlin, markdown-it, DOMPurify, highlight.js, KaTeX, " +
                            "Yjs, CodeMirror, Pyodide and the JetBrains Mono typeface, among others.",
                    )
                testId = "settings-licences"
                div {
                    className = cx("settings-account-links")
                    Link {
                        to = "/licences"
                        testId = "settings-licences-page"
                        +t("settings-account.about.notices", "All notices, including the server's")
                    }
                    a {
                        href = "/licences/third-party.txt"
                        asDynamic().target = "_blank"
                        rel = "noopener"
                        +t("settings-account.about.texts", "Full licence texts")
                    }
                }
            }
        }
    }
