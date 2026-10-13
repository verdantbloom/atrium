package atrium.core.ui

import react.FC
import react.Props
import react.PropsWithChildren
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.span
import react.useState
import web.cssom.ClassName

external interface SpinnerProps : Props {
    var small: Boolean?
    var large: Boolean?

    /** Read by screen readers (default "Loading"). */
    var label: String?
}

val Spinner =
    FC<SpinnerProps>("Spinner") { props ->
        span {
            className = cx("ui-spinner", "ui-spinner--lg".takeIf { props.large == true })
            role = role("status")
            ariaLabel = props.label ?: "Loading"
            if (props.small == true) {
                style = js("({width: '14px', height: '14px'})").unsafeCast<react.CSSProperties>()
            }
        }
    }

external interface SkeletonProps : Props {
    /** Number of lines (default 1). */
    var lines: Int?

    /** CSS width of each line, e.g. "60%" (default varies per line). */
    var width: String?
    var height: Int?
}

/** Placeholder bars while content loads. */
val Skeleton =
    FC<SkeletonProps>("Skeleton") { props ->
        val n = props.lines ?: 1
        div {
            className = cx("stack")
            ariaHidden = true
            asDynamic().style = js("({gap: '8px'})")
            for (i in 0 until n) {
                span {
                    className = ClassName("ui-skeleton")
                    val w = props.width ?: listOf("92%", "78%", "64%", "85%")[i % 4]
                    val h = props.height ?: 12
                    asDynamic().style = js("({})")
                    asDynamic().style.width = w
                    asDynamic().style.height = "${h}px"
                }
            }
        }
    }

external interface EmptyStateProps : PropsWithChildren {
    var icon: IconName?
    var title: String
    var body: String?

    /** Render the title as a heading of this level (1 when the empty state is the whole page); default plain text. */
    var heading: Int?
}

/** An empty or "nothing here yet" state; children go below (usually an action button). */
val EmptyState =
    FC<EmptyStateProps>("EmptyState") { props ->
        div {
            className = cx("ui-empty")
            props.icon?.let { Icon { name = it } }
            val titleTag =
                when (props.heading) {
                    1 -> react.dom.html.ReactHTML.h1
                    2 -> react.dom.html.ReactHTML.h2
                    3 -> react.dom.html.ReactHTML.h3
                    else -> div
                }
            titleTag {
                className = cx("ui-empty-title")
                +props.title
            }
            props.body?.let {
                div {
                    className = cx("ui-empty-body")
                    +it
                }
            }
            +props.children
        }
    }

enum class NoticeKind(
    val css: String,
    val icon: IconName,
) {
    Info("ui-notice--info", IconName.Info),
    Warn("ui-notice--warn", IconName.Alert),
    Error("ui-notice--error", IconName.Alert),
    Plain("", IconName.Info),
}

external interface NoticeProps : PropsWithChildren {
    var kind: NoticeKind?
}

/** An inline message box (errors in forms, warnings on a page). Errors are announced (`role="alert"`). */
val Notice =
    FC<NoticeProps>("Notice") { props ->
        val kind = props.kind ?: NoticeKind.Info
        div {
            className = cx("ui-notice", kind.css)
            role = role(if (kind == NoticeKind.Error) "alert" else "status")
            Icon { name = kind.icon }
            div { +props.children }
        }
    }

external interface DelayedProps : PropsWithChildren {
    /** Milliseconds before the children appear (default 300): avoids spinner flashes on fast loads. */
    var ms: Int?
}

val Delayed =
    FC<DelayedProps>("Delayed") { props ->
        val (show, setShow) = useState(false)
        react.useEffectOnce {
            kotlinx.coroutines.delay((props.ms ?: 300).toLong())
            setShow(true)
        }
        if (show) +props.children
    }

external interface LoadFailedProps : Props {
    /** What went wrong, display-ready ("Couldn't load models: …"). */
    var message: String

    /** Load again; null hides the button. */
    var onRetry: (() -> Unit)?
}

/** A page or panel that failed to load: the error and a "Try again" button. */
val LoadFailed =
    FC<LoadFailedProps>("LoadFailed") { props ->
        div {
            className = ClassName("ui-load-failed")
            Notice {
                kind = NoticeKind.Error
                +props.message
            }
            props.onRetry?.let { retry ->
                Button {
                    variant = ButtonVariant.Secondary
                    size = ButtonSize.Sm
                    icon = IconName.Refresh
                    testId = "load-retry"
                    onClick = { retry() }
                    +"Try again"
                }
            }
        }
    }
