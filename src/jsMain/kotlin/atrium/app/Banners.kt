package atrium.app

import atrium.core.js.MarkdownIt
import atrium.core.realtime.Realtime
import atrium.core.realtime.RealtimeEvents
import atrium.core.server.ApiProblem
import atrium.core.server.Banner
import atrium.core.server.BannerKind
import atrium.core.server.Server
import atrium.core.state.AppScope
import atrium.core.state.Store
import atrium.core.state.useStore
import atrium.core.ui.ButtonSize
import atrium.core.ui.Icon
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.SafeHtml
import atrium.core.ui.cx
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
import web.storage.localStorage

/**
 * The administrators' announcements (`GET /banners`, scope `active`) shown above every page of the shell. Loaded
 * after sign-in and again on `banners.changed` (instance topic) and after a reconnect. Closed banners are remembered
 * per banner and edit (`id@updatedAt`) in localStorage, so an edited banner shows again.
 */
object Banners : Store<List<Banner>>(emptyList()) {
    private const val KEY = "atrium.banners.dismissed"
    private val serializer = ListSerializer(String.serializer())
    private var started = false

    /** Keys of the banners this browser closed. */
    val dismissed = Store(loadDismissed())

    fun start() {
        if (started) return
        started = true
        Realtime.on(RealtimeEvents.BannersChanged) { _, _ -> reload() }
        Realtime.onReconnect { reload() }
        reload()
    }

    fun reload() {
        AppScope.launch {
            try {
                set(Server.adminSettings.listBanners().items)
            } catch (_: ApiProblem) {
                // not fatal: keep what is shown (a 401 is handled by the session store)
            }
        }
    }

    fun key(b: Banner): String = "${b.id}@${b.updatedAt}"

    fun dismiss(b: Banner) {
        val next = (dismissed.value + key(b)).toList().takeLast(50)
        localStorage.setItem(KEY, Json.encodeToString(serializer, next))
        dismissed.set(next.toSet())
    }

    /** The banners to show: enabled ones not closed here (the server already applies the schedule). */
    fun visible(
        banners: List<Banner>,
        closed: Set<String>,
    ): List<Banner> = banners.filter { it.enabled && !(it.dismissible && key(it) in closed) }.sortedBy { it.position }

    private fun loadDismissed(): Set<String> =
        try {
            localStorage.getItem(KEY)?.let { Json.decodeFromString(serializer, it).toSet() } ?: emptySet()
        } catch (_: Throwable) {
            emptySet()
        }
}

private val markdown by lazy { MarkdownIt(js("({linkify: true, breaks: true})")) }

val BannerStrip =
    FC<Props>("BannerStrip") {
        val banners = useStore(Banners)
        val closed = useStore(Banners.dismissed)
        useEffectOnce { Banners.start() }
        val shown = Banners.visible(banners, closed)
        if (shown.isEmpty()) return@FC
        section {
            className = cx("shell-banners")
            ariaLabel = "Announcements"
            asDynamic()["data-testid"] = "banners"
            for (b in shown) {
                div {
                    key = react.Key(Banners.key(b))
                    className = cx("shell-banner", "shell-banner--${b.kind.value}")
                    asDynamic()["data-testid"] = "banner-${b.id}"
                    role = atrium.core.ui.role(if (b.kind == BannerKind.Error || b.kind == BannerKind.Warning) "alert" else "status")
                    Icon {
                        name =
                            when (b.kind) {
                                BannerKind.Warning, BannerKind.Error -> IconName.Alert
                                BannerKind.Success -> IconName.Check
                                else -> IconName.Info
                            }
                    }
                    div {
                        className = cx("shell-banner-text")
                        b.title?.takeIf { it.isNotBlank() }?.let { title -> strong { +title } }
                        if (b.content.isNotBlank()) {
                            SafeHtml { html = markdown.render(b.content) }
                        }
                    }
                    if (b.dismissible) {
                        IconButton {
                            icon = IconName.Close
                            label = "Dismiss announcement"
                            size = ButtonSize.Sm
                            testId = "banner-dismiss-${b.id}"
                            onClick = { Banners.dismiss(b) }
                        }
                    }
                }
            }
        }
    }
