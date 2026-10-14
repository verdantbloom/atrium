package atrium.features.authscreens

import atrium.app.Access
import atrium.app.Feature
import atrium.app.Layout
import atrium.app.RouteDef
import react.FC
import react.Props

/**
 * Feature `auth-screens`: every way into a session (features/auth.md).
 *
 * - `/auth` ([AuthPage]): first-run setup, email and password sign-in and sign-up, LDAP, single sign-on buttons (and
 *   the errors of their round trip), "Continue" behind an authenticating proxy, `?redirect=` back to the page the user
 *   wanted.
 * - The waiting screen of accounts an admin hasn't approved yet ([PendingPage]).
 *
 * Sessions are cookies; the core's session store ends them everywhere (`session.revoked`, 401) and shows its notice here.
 */
object AuthScreensFeature : Feature {
    override val id = "auth-screens"
    override val usesServerApi = true

    override val routes =
        listOf(
            RouteDef("/auth", "Sign in", AuthPage, access = Access.Guest, layout = Layout.Bare, inPalette = false),
        )

    override val pendingScreen: FC<Props> = PendingPage
}
