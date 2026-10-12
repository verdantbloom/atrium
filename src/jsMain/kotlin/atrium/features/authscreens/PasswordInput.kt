package atrium.features.authscreens

import atrium.core.i18n.t
import atrium.core.ui.ButtonSize
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.cx
import atrium.core.ui.id
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.span
import react.useState
import web.html.InputType

external interface PasswordInputProps : Props {
    var label: String
    var value: String
    var onChange: (String) -> Unit
    var inputId: String
    var autoComplete: String
    var error: String?
}

/** A password field (the kit's field look) with a button that shows what was typed. */
val PasswordInput =
    FC<PasswordInputProps>("PasswordInput") { props ->
        val (shown, setShown) = useState(false)
        val errId = "${props.inputId}-err"
        div {
            className = cx("ui-field")
            label {
                htmlFor = id(props.inputId)
                className = cx("ui-field-label")
                +props.label
            }
            div {
                className = cx("auth-screens-pw")
                input {
                    id = id(props.inputId)
                    className = cx("ui-input")
                    type = (if (shown) "text" else "password").unsafeCast<InputType>()
                    value = props.value
                    asDynamic().autoComplete = props.autoComplete
                    asDynamic().autoCapitalize = "off"
                    asDynamic().spellCheck = false
                    required = true
                    if (props.error != null) {
                        ariaInvalid = "true".unsafeCast<react.dom.aria.AriaInvalid>()
                        asDynamic()["aria-describedby"] = errId
                    }
                    onChange = { e -> props.onChange(e.target.value) }
                }
                IconButton {
                    icon = if (shown) IconName.EyeOff else IconName.Eye
                    label = t("auth.show-password", "Show password")
                    pressed = shown
                    size = ButtonSize.Sm
                    noTooltip = true
                    extraClass = "auth-screens-pw-toggle"
                    testId = "${props.inputId}-toggle"
                    onClick = { setShown(!shown) }
                }
            }
            props.error?.let {
                span {
                    id = id(errId)
                    className = cx("ui-field-error")
                    +it
                }
            }
        }
    }
