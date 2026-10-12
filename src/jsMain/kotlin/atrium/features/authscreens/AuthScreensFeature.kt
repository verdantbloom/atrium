package atrium.features.authscreens

import atrium.app.Access
import atrium.app.Feature
import atrium.app.Layout
import atrium.app.RouteDef

/**
 * Feature `auth-screens`: sign-in, sign-up, onboarding (first admin), OAuth/LDAP entry points.
 *
 * REFERENCE FEATURE written by the foundation: a working `/auth` sign-in (and first-admin sign-up) that shows how a
 * feature is put together (route, page component, core API, CSS in `features/auth-screens.css`). The
 * `auth-screens` task polishes and extends it.
 */
object AuthScreensFeature : Feature {
    override val id = "auth-screens"

    override val routes =
        listOf(
            RouteDef("/auth", "Sign in", AuthPage, access = Access.Guest, layout = Layout.Bare),
        )
}
