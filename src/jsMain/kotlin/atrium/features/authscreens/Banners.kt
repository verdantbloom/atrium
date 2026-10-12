package atrium.features.authscreens

import atrium.core.api.ApiError
import atrium.core.api.Banner
import atrium.core.api.ConfigApi
import atrium.core.i18n.t
import atrium.core.js.MarkdownIt
import atrium.core.js.browser
import atrium.core.state.AppScope
import atrium.core.ui.ButtonSize
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.SafeHtml
import atrium.core.ui.cx
import atrium.core.ui.listenDocument
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.strong
import react.useEffectOnce
import react.useState
import web.storage.localStorage

/** Banners the user closed, by [bannerKey], kept in localStorage. */
object DismissedBanners {
    private const val KEY = "atrium.banners.dismissed"
    private val serializer = ListSerializer(String.serializer())

    fun load(): Set<String> =
        try {
            localStorage.getItem(KEY)?.let { Json.decodeFromString(serializer, it).toSet() } ?: emptySet()
        } catch (_: Throwable) {
            emptySet()
        }

    fun add(key: String): Set<String> {
        // Keep the list short: only the most recent dismissals matter.
        val next = (load() + key).toList().takeLast(50)
        localStorage.setItem(KEY, Json.encodeToString(serializer, next))
        return next.toSet()
    }
}

private val markdown by lazy { MarkdownIt(js("({linkify: true, breaks: true})")) }

/**
 * The administrators' announcements (`GET /api/v1/configs/banners`) above every page of the shell. Loaded when the
 * shell opens and again whenever the tab comes back into view (the server sends no event when they change).
 */
val BannerStrip =
    FC<Props>("BannerStrip") {
        val (banners, setBanners) = useState<List<Banner>>(emptyList())
        val (dismissed, setDismissed) = useState { DismissedBanners.load() }

        useEffectOnce {
            suspend fun load() {
                try {
                    setBanners(ConfigApi.banners())
                } catch (_: ApiError) {
                    // Not fatal: keep what is shown (a 401 is handled by the session store).
                }
            }
            load()
            listenDocument("visibilitychange") {
                if (browser.document.visibilityState == "visible") AppScope.launch { load() }
            }
        }

        val shown = visibleBanners(banners, dismissed)
        if (shown.isEmpty()) return@FC
        section {
            className = cx("auth-screens-banners")
            ariaLabel = t("auth.banners.label", "Announcements")
            asDynamic()["data-testid"] = "banners"
            for (b in shown) {
                val tone = bannerTone(b.type)
                div {
                    key = react.Key(bannerKey(b))
                    className = cx("auth-screens-banner", "auth-screens-banner--${tone.name.lowercase()}")
                    asDynamic()["data-testid"] = "banner-${b.id}"
                    Icon {
                        name =
                            when (tone) {
                                BannerTone.Warning, BannerTone.Error -> IconName.Alert
                                BannerTone.Success -> IconName.Check
                                BannerTone.Info -> IconName.Info
                            }
                    }
                    div {
                        className = cx("auth-screens-banner-text")
                        b.title?.takeIf { it.isNotBlank() }?.let { title -> strong { +title } }
                        if (b.content.isNotBlank()) {
                            SafeHtml {
                                html = markdown.render(b.content)
                                extraClass = "auth-screens-md"
                            }
                        }
                    }
                    if (b.dismissible) {
                        IconButton {
                            icon = IconName.Close
                            label = t("auth.banners.dismiss", "Dismiss announcement")
                            size = ButtonSize.Sm
                            testId = "banner-dismiss-${b.id}"
                            onClick = { setDismissed(DismissedBanners.add(bannerKey(b))) }
                        }
                    }
                }
            }
        }
    }
