package atrium.app

import atrium.app.pages.BootScreen
import atrium.app.pages.ForbiddenPage
import atrium.app.pages.NotFoundPage
import atrium.app.pages.ServerErrorScreen
import atrium.core.auth.SessionStatus
import atrium.core.js.browser
import atrium.core.nav.Location
import atrium.core.nav.Nav
import atrium.core.nav.safeAppPath
import atrium.core.server.UserRole
import atrium.core.session.Auth
import atrium.core.session.AuthStatus
import atrium.core.state.useStore
import atrium.core.ui.ToastHost
import atrium.core.ui.cx
import atrium.core.ui.listenDocument
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.main
import react.dom.svg.ReactSVG.feColorMatrix
import react.dom.svg.ReactSVG.feTurbulence
import react.dom.svg.ReactSVG.filter
import react.dom.svg.ReactSVG.rect
import react.dom.svg.ReactSVG.svg
import react.useEffect
import react.useEffectOnce

/** What to render for a location: decided from the route table, the session and the route's access rule. */
sealed interface Screen {
    data class Page(
        val route: RouteDef,
        val params: RouteParams,
    ) : Screen

    data class Redirect(
        val to: String,
    ) : Screen

    data object Pending : Screen

    data object NotFound : Screen

    data object Forbidden : Screen
}

/**
 * The routing decision (pure; unit-tested). Route guards: [Access] (signed in, admin, guest), the route's instance
 * `feature` (off: 404, as if it did not exist) and its `permission` (missing: "Not allowed").
 */
fun decideScreen(
    location: Location,
    resolved: Pair<RouteDef, RouteParams>?,
    status: AuthStatus,
    isAdmin: Boolean,
    isPending: Boolean,
    features: Map<String, Boolean> = emptyMap(),
    permissions: Map<String, Boolean> = emptyMap(),
): Screen {
    val signedIn = status == AuthStatus.SignedIn
    val here = location.path + location.search
    val toAuth = if (location.path == "/" && location.search.isEmpty()) "/auth" else "/auth?redirect=${encodeURIComponent(here)}"
    if (resolved == null) return if (signedIn) Screen.NotFound else Screen.Redirect(toAuth)
    val (route, params) = resolved
    return when (route.access) {
        Access.Public -> {
            Screen.Page(route, params)
        }

        Access.Guest -> {
            if (signedIn) {
                val target = safeAppPath(location.query("redirect"))?.takeIf { !it.startsWith("/auth") }
                Screen.Redirect(target ?: "/")
            } else {
                Screen.Page(route, params)
            }
        }

        Access.User, Access.Admin -> {
            when {
                !signedIn -> Screen.Redirect(toAuth)
                isPending -> Screen.Pending
                route.feature != null && features[route.feature] != true -> Screen.NotFound
                route.access == Access.Admin && !isAdmin -> Screen.Forbidden
                route.permission != null && permissions[route.permission] != true -> Screen.Forbidden
                else -> Screen.Page(route, params)
            }
        }
    }
}

/** LEGACY overload (old session status) kept for existing tests. */
fun decideScreen(
    location: Location,
    resolved: Pair<RouteDef, RouteParams>?,
    status: SessionStatus,
    isAdmin: Boolean,
    isPending: Boolean,
): Screen =
    decideScreen(
        location,
        resolved,
        when (status) {
            SessionStatus.Unknown -> AuthStatus.Unknown
            SessionStatus.SignedOut -> AuthStatus.SignedOut
            SessionStatus.SignedIn -> AuthStatus.SignedIn
        },
        isAdmin,
        isPending,
    )

private val notFoundRoute = RouteDef("*", "Not found", FC { NotFoundPage() })
private val forbiddenRoute = RouteDef("*", "Admins only", FC { ForbiddenPage() })

/** The root component: boot states, routing and the global overlays. */
val App =
    FC<Props>("App") {
        val boot = useStore(Boot)
        val session = useStore(Auth)
        val location = useStore(Nav)
        val dim = useStore(Backdrop)

        useEffectOnce {
            listenDocument("keydown") { e ->
                if (Auth.value.status == AuthStatus.SignedIn && Shortcuts.dispatch(e, Registry.shortcuts)) e.preventDefault()
            }
        }

        val user = session.me
        val ready = boot.started && (session.status != AuthStatus.SignedIn || boot.userReady)
        val screen =
            if (!ready) {
                null
            } else {
                decideScreen(
                    location,
                    Registry.resolve(location.path),
                    session.status,
                    user?.role == UserRole.Admin,
                    user?.pending == true,
                    user?.features ?: emptyMap(),
                    user?.permissions ?: emptyMap(),
                )
            }

        useEffect(screen) {
            if (screen is Screen.Redirect) Nav.go(screen.to, replace = true)
        }
        useEffect(screen) {
            val title =
                when (screen) {
                    is Screen.Page -> screen.route.title
                    Screen.NotFound -> "Not found"
                    else -> null
                }
            browser.document.title = if (title == null) "Atrium" else "$title · Atrium"
        }

        a {
            className = cx("skip-link")
            href = "#main"
            +"Skip to content"
        }
        Water { this.dim = dim || (screen is Screen.Page && screen.route.layout == Layout.Shell && screen.route.fill.not()) }
        when {
            boot.error != null -> {
                ServerErrorScreen {
                    message = boot.error.text
                    onRetry = { Boot.retry() }
                }
            }

            screen == null || screen is Screen.Redirect -> {
                BootScreen()
            }

            screen == Screen.Pending -> {
                main {
                    id = atrium.core.ui.id("main")
                    className = cx("shell-bare")
                    Seams.pendingScreen()
                }
            }

            else -> {
                val (route, params) =
                    when (screen) {
                        is Screen.Page -> screen.route to screen.params
                        Screen.Forbidden -> forbiddenRoute to RouteParams(emptyMap())
                        else -> notFoundRoute to RouteParams(emptyMap())
                    }
                if (route.layout == Layout.Shell && user != null && session.status == AuthStatus.SignedIn) {
                    Shell {
                        this.route = route
                        this.params = params
                        this.location = location
                        this.user = user
                    }
                    CommandPalette()
                    ShortcutsDialog()
                } else {
                    main {
                        id = atrium.core.ui.id("main")
                        className = cx("shell-bare")
                        ErrorBoundary {
                            key = react.Key(location.path)
                            route.component {
                                this.params = params
                                this.location = location
                            }
                        }
                    }
                }
            }
        }
        ToastHost()
    }

private external interface WaterProps : Props {
    var dim: Boolean
}

/** The mockup's procedural water backdrop (an SVG turbulence filter; no image). */
private val Water =
    FC<WaterProps>("Water") { props ->
        div {
            className = cx("backdrop")
            ariaHidden = true
            asDynamic()["data-dim"] = props.dim.toString()
            svg {
                asDynamic().preserveAspectRatio = "none"
                filter {
                    id = atrium.core.ui.id("water")
                    asDynamic().x = "0"
                    asDynamic().y = "0"
                    asDynamic().width = "100%"
                    asDynamic().height = "100%"
                    feTurbulence {
                        asDynamic().type = "fractalNoise"
                        asDynamic().baseFrequency = "0.0025 0.028"
                        asDynamic().numOctaves = "3"
                        asDynamic().seed = "7"
                        asDynamic().result = "n"
                    }
                    feColorMatrix {
                        asDynamic()["in"] = "n"
                        asDynamic().type = "matrix"
                        asDynamic().values = "0 0 0 0 0.45  0 0 0 0 0.72  0 0 0 0 0.80  0 0 0 4.2 -2.55"
                    }
                }
                rect {
                    asDynamic().width = "100%"
                    asDynamic().height = "100%"
                    asDynamic().filter = "url(#water)"
                }
            }
        }
    }

private external fun encodeURIComponent(s: String): String
