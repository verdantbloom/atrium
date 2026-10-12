package atrium.features.authscreens

import atrium.app.Access
import atrium.app.Feature
import atrium.app.Layout
import atrium.app.RouteDef
import atrium.core.api.SessionUser
import react.FC
import react.Props

/**
 * Feature `auth-screens`: every way in and out of a session.
 *
 * - `/auth` ([AuthPage]): email/password sign-in and sign-up, first-admin onboarding, LDAP, OAuth/OIDC providers
 *   (and the landing of their round trip), trusted-header and no-account servers, `?redirect=` back to the page the
 *   user wanted.
 * - The waiting screen of unapproved accounts ([PendingPage]).
 * - Administrators' banners above every page ([BannerStrip]).
 * - Tabs stay in step ([SessionSync]): signing out or expiring in one tab signs out the others.
 */
object AuthScreensFeature : Feature {
    override val id = "auth-screens"

    override val routes =
        listOf(
            RouteDef("/auth", "Sign in", AuthPage, access = Access.Guest, layout = Layout.Bare),
        )

    override val pendingScreen: FC<Props> = PendingPage

    override val shellBanner: FC<Props> = BannerStrip

    override fun onSessionStart(user: SessionUser) {
        SessionSync.install()
    }
}
