# Backend gaps found by ar-account-voice

Server: the prebuilt atrium-server (`/mnt/nebula/excal/dev0/atrium-worktrees/_server/build/install/atrium-server`,
built from atrium-server `main`), started by `scripts/backend.sh` with `owc mock-llm` as the only connection.

## ar-account-voice-1: sessions made by single sign-on (and LDAP) are stored as password sessions

- **Endpoints:** `GET /api/v1/auth/oauth/{providerId}/callback` (the sign-in), then `GET /api/v1/me`,
  `GET /api/v1/me/sessions`, `POST /api/v1/auth/sign-out`.
- **Request:** the generic OIDC provider configured by environment (`ATRIUM_OAUTH_OIDC_CLIENT_ID`, `_CLIENT_SECRET`,
  `_DISCOVERY_URL`; a provider with an `end_session_endpoint`), `oauth.providerSignOut` at its default `true`. The
  browser goes through `GET /auth/oauth/oidc/start?returnTo=/settings/about` and the provider's callback; the round
  trip itself works (the cookie session is created and the browser lands on `/settings/about`).
- **Expected:**
  - `GET /me` of that session: `authMethod: "oauth"` (`openapi.yaml` `Me.authMethod`: "How this request was
    authenticated"; enum `password`, `ldap`, `oauth`, `trusted_header`, `api_key`).
  - `GET /me/sessions`: the session with `method: "oauth"`, `provider: "oidc"`, `tokenDelivery: "cookie"`
    (`features/auth.md` rule 17: "a cookie session (method `oauth`, `provider`, `idp_sid` from the `sid` claim)").
  - `POST /auth/sign-out` of that session returns `idpLogoutUrl` with `id_token_hint`, `client_id` and
    `post_logout_redirect_uri=<public URL>/auth` (rule 20, **AUTH-45**).
- **Actual:** `GET /me` answers `authMethod: "password"`; `GET /me/sessions` lists the session as
  `{"current":true,"method":"password","provider":null,"tokenDelivery":"body",…}` although it is a cookie session;
  `POST /auth/sign-out` answers `200 {"idpLogoutUrl":null}`, so the provider never sees a sign-out. The cause is
  visible in the server source: `auth-federation` issues its sessions through
  `atrium.authfederation.defaults.StubSessionBridge`, whose `SessionStore.issue(userId, userAgent, ipAddress)` takes no
  method, provider, IdP `sid` or token delivery. LDAP sessions are affected the same way (`method: "password"` instead
  of `ldap` in the sessions list), and back-channel logout by `sid` (AUTH-46) cannot find these sessions either.
- **Test:** `e2e/auth-screens/4-oidc.mjs`, step "AUTH-45: signing out also signs out at the provider, then back to
  /auth" — marked `// BACKEND-GAP ar-account-voice-1` and skipped; a plain "signing out of an SSO session returns to
  /auth" step runs instead. The client side is in place: `Auth.signOut` sends the browser to `idpLogoutUrl` when the
  server returns one, and Settings › Account › Sessions labels sessions by `method` and `provider`
  ("Single sign-on (oidc)", "Directory (LDAP)"; unit test `AccountRulesTest.sessionsPutThisDeviceFirstThenTheNewest`).
