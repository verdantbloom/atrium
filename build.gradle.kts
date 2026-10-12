// Atrium: the Kotlin/JS web frontend. Every dependency the feature tasks need is declared here once.
// Feature tasks never edit this file (see CONVENTIONS.md).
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
                    "socket.io-client",
                    libs.versions.npm.socket.io.client
                        .get(),
                ),
            )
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
