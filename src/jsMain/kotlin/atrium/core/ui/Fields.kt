package atrium.core.ui

import react.FC
import react.Props
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.option
import react.dom.html.ReactHTML.select
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.textarea
import react.useId
import web.html.InputType

external interface TextFieldProps : Props {
    var label: String
    var value: String
    var onChange: (String) -> Unit

    /** `text` (default), `email`, `password`, `search`, `url`, `number`. */
    var type: String?
    var placeholder: String?
    var hint: String?
    var error: String?
    var required: Boolean?
    var disabled: Boolean?
    var autoFocus: Boolean?

    /** `autocomplete` attribute (`email`, `current-password`, `off`, ...). */
    var autoComplete: String?

    /** The input's DOM id (default: generated). */
    var inputId: String?
    var name: String?

    /** Visually hide the label (it stays the accessible name). */
    var hideLabel: Boolean?
}

/** A labelled single-line input with hint and error text. */
val TextField =
    FC<TextFieldProps>("TextField") { props ->
        val generated = useId()
        val fieldId = props.inputId ?: "f$generated"
        val describedBy = listOfNotNull("$fieldId-hint".takeIf { props.hint != null }, "$fieldId-err".takeIf { props.error != null })
        div {
            className = cx("ui-field")
            label {
                htmlFor = id(fieldId)
                className = cx(if (props.hideLabel == true) "sr-only" else "ui-field-label")
                +props.label
            }
            input {
                id = id(fieldId)
                className = cx("ui-input")
                type = (props.type ?: "text").unsafeCast<InputType>()
                value = props.value
                props.name?.let { name = it }
                props.placeholder?.let { placeholder = it }
                props.autoComplete?.let { asDynamic().autoComplete = it }
                required = props.required == true
                disabled = props.disabled == true
                autoFocus = props.autoFocus == true
                // React's autoFocus renders no attribute; this one is what Modal looks for when it opens.
                if (props.autoFocus == true) asDynamic()["data-autofocus"] = "true"
                if (props.error != null) ariaInvalid = "true".unsafeCast<react.dom.aria.AriaInvalid>()
                if (describedBy.isNotEmpty()) asDynamic()["aria-describedby"] = describedBy.joinToString(" ")
                onChange = { e -> props.onChange(e.target.value) }
            }
            props.hint?.let {
                span {
                    id = id("$fieldId-hint")
                    className = cx("ui-field-hint")
                    +it
                }
            }
            props.error?.let {
                span {
                    id = id("$fieldId-err")
                    className = cx("ui-field-error")
                    +it
                }
            }
        }
    }

external interface TextAreaProps : Props {
    var label: String
    var value: String
    var onChange: (String) -> Unit
    var placeholder: String?
    var hint: String?
    var error: String?
    var rows: Int?
    var disabled: Boolean?
    var hideLabel: Boolean?
    var inputId: String?
}

val TextArea =
    FC<TextAreaProps>("TextArea") { props ->
        val generated = useId()
        val fieldId = props.inputId ?: "f$generated"
        val describedBy = listOfNotNull("$fieldId-hint".takeIf { props.hint != null }, "$fieldId-err".takeIf { props.error != null })
        div {
            className = cx("ui-field")
            label {
                htmlFor = id(fieldId)
                className = cx(if (props.hideLabel == true) "sr-only" else "ui-field-label")
                +props.label
            }
            textarea {
                id = id(fieldId)
                className = cx("ui-textarea")
                value = props.value
                rows = props.rows ?: 4
                disabled = props.disabled == true
                props.placeholder?.let { placeholder = it }
                if (props.error != null) ariaInvalid = "true".unsafeCast<react.dom.aria.AriaInvalid>()
                if (describedBy.isNotEmpty()) asDynamic()["aria-describedby"] = describedBy.joinToString(" ")
                onChange = { e -> props.onChange(e.target.value) }
            }
            props.hint?.let {
                span {
                    id = id("$fieldId-hint")
                    className = cx("ui-field-hint")
                    +it
                }
            }
            props.error?.let {
                span {
                    id = id("$fieldId-err")
                    className = cx("ui-field-error")
                    +it
                }
            }
        }
    }

/** One choice of a [SelectField]. */
data class SelectOption(
    val value: String,
    val label: String,
)

external interface SelectFieldProps : Props {
    var label: String
    var value: String
    var options: List<SelectOption>
    var onChange: (String) -> Unit
    var hint: String?
    var error: String?
    var disabled: Boolean?
    var hideLabel: Boolean?

    /** The select's DOM id (default: generated). */
    var inputId: String?
}

/** A native `<select>` in our style (native = keyboard and screen-reader support for free). */
val SelectField =
    FC<SelectFieldProps>("SelectField") { props ->
        val generated = useId()
        val fieldId = props.inputId ?: "f$generated"
        val describedBy = listOfNotNull("$fieldId-hint".takeIf { props.hint != null }, "$fieldId-err".takeIf { props.error != null })
        div {
            className = cx("ui-field")
            label {
                htmlFor = id(fieldId)
                className = cx(if (props.hideLabel == true) "sr-only" else "ui-field-label")
                +props.label
            }
            select {
                id = id(fieldId)
                className = cx("ui-select")
                value = props.value
                disabled = props.disabled == true
                if (props.error != null) ariaInvalid = "true".unsafeCast<react.dom.aria.AriaInvalid>()
                if (describedBy.isNotEmpty()) asDynamic()["aria-describedby"] = describedBy.joinToString(" ")
                onChange = { e -> props.onChange(e.target.value) }
                for (o in props.options) {
                    option {
                        key = react.Key(o.value)
                        value = o.value
                        +o.label
                    }
                }
            }
            props.hint?.let {
                span {
                    id = id("$fieldId-hint")
                    className = cx("ui-field-hint")
                    +it
                }
            }
            props.error?.let {
                span {
                    id = id("$fieldId-err")
                    className = cx("ui-field-error")
                    +it
                }
            }
        }
    }

external interface ToggleProps : Props {
    var label: String
    var checked: Boolean
    var onChange: (Boolean) -> Unit
    var disabled: Boolean?

    /** Hide the visible label text (keep it as the accessible name). */
    var hideLabel: Boolean?
}

/** An on/off switch (`role="switch"`). */
val Toggle =
    FC<ToggleProps>("Toggle") { props ->
        button {
            type = "button".unsafeCast<web.html.ButtonType>()
            role = role("switch")
            className = cx("ui-toggle")
            ariaChecked = ariaChecked(props.checked)
            if (props.disabled == true) ariaDisabled = true
            if (props.hideLabel == true) ariaLabel = props.label
            onClick = { if (props.disabled != true) props.onChange(!props.checked) }
            span { className = cx("ui-toggle-track") }
            if (props.hideLabel != true) span { +props.label }
        }
    }
