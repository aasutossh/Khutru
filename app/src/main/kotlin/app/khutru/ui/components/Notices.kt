package app.khutru.ui.components

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Short messages shown at the bottom of the app ("Saved", "Deleted") with an optional action, usually Undo. Any screen
 * or view model posts one; the app's frame shows it as a snackbar. The action runs in the app's own scope, so it still
 * works after the screen that posted it has closed (e.g. Undo after the editor has gone back).
 */
object Notices {
    data class Notice(val text: String, val actionLabel: String? = null, val action: (suspend () -> Unit)? = null)

    private val _events = MutableSharedFlow<Notice>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<Notice> = _events

    fun post(text: String, actionLabel: String? = null, action: (suspend () -> Unit)? = null) {
        _events.tryEmit(Notice(text, actionLabel, action))
    }

    /** A message with Undo. */
    fun undoable(text: String, undo: suspend () -> Unit) = post(text, app.khutru.ui.i18n.t("Undo"), undo)
}
