package atrium.core.js

// Browser timers (global functions). Prefer coroutines (`delay`) in suspend code.

external fun setTimeout(
    handler: () -> Unit,
    timeout: Int = definedExternally,
): Int

external fun clearTimeout(id: Int)

external fun setInterval(
    handler: () -> Unit,
    timeout: Int = definedExternally,
): Int

external fun clearInterval(id: Int)
