package atrium.app

import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.EmptyState
import atrium.core.ui.IconName
import react.Component
import react.PropsWithChildren
import react.ReactNode
import react.State
import react.create
import react.useState

external interface ErrorBoundaryState : State {
    var error: Throwable?
}

/**
 * Catches render errors in a page so the shell stays usable. The shell keys it by path, so navigating away resets
 * it. (A class component: React's error boundaries can't be function components.)
 */
class ErrorBoundaryComponent(
    props: PropsWithChildren,
) : Component<PropsWithChildren, ErrorBoundaryState>(props) {
    init {
        state = js("({error: null})").unsafeCast<ErrorBoundaryState>()
    }

    override fun render(): ReactNode? {
        val error = state.error ?: return props.children
        return PageError.create {
            message = error.message ?: error.toString()
            onRetry = { setState(js("({error: null})").unsafeCast<ErrorBoundaryState>()) }
        }
    }
}

/** The boundary as a component type (`ErrorBoundary { ... }`), with React's static `getDerivedStateFromError`. */
val ErrorBoundary: react.ComponentType<PropsWithChildren> =
    run {
        val cls = ErrorBoundaryComponent::class.js
        cls.asDynamic().getDerivedStateFromError = { e: Throwable ->
            val s = js("({})")
            s.error = e
            s
        }
        cls.unsafeCast<react.ComponentType<PropsWithChildren>>()
    }

external interface PageErrorProps : react.Props {
    var message: String
    var onRetry: () -> Unit
}

private val PageError =
    react.FC<PageErrorProps>("PageError") { props ->
        val (details, setDetails) = useState(false)
        EmptyState {
            icon = IconName.Alert
            title = "This page ran into a problem"
            body = if (details) props.message else "Try again, or go back to the start."
            Button {
                variant = ButtonVariant.Primary
                onClick = props.onRetry
                +"Try again"
            }
            if (!details) {
                Button {
                    variant = ButtonVariant.Ghost
                    onClick = { setDetails(true) }
                    +"Show details"
                }
            }
        }
    }
