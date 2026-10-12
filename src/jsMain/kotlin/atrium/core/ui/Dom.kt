package atrium.core.ui

import react.dom.aria.AriaChecked
import react.dom.aria.AriaCurrent
import react.dom.aria.AriaHasPopup
import react.dom.aria.AriaPressed
import react.dom.aria.AriaRole
import web.cssom.ClassName
import web.dom.ElementId

// Small helpers that keep component code short.

/** `cx("ui-btn", "ui-btn--primary".takeIf { primary })` → ClassName of the non-blank parts. */
fun cx(vararg names: String?): ClassName = ClassName(names.filterNot { it.isNullOrBlank() }.joinToString(" "))

fun id(value: String): ElementId = ElementId(value)

fun ariaPressed(value: Boolean): AriaPressed = value.toString().unsafeCast<AriaPressed>()

fun ariaChecked(value: Boolean): AriaChecked = value.toString().unsafeCast<AriaChecked>()

fun ariaCurrent(value: Boolean): AriaCurrent? = if (value) "page".unsafeCast<AriaCurrent>() else null

val popupMenu: AriaHasPopup get() = "menu".unsafeCast<AriaHasPopup>()
val popupDialog: AriaHasPopup get() = "dialog".unsafeCast<AriaHasPopup>()

fun role(name: String): AriaRole = name.unsafeCast<AriaRole>()

private var idCounter = 0

/** A unique element id for label/aria wiring outside React's `useId`. */
fun uniqueId(prefix: String): String = "$prefix-${++idCounter}"
