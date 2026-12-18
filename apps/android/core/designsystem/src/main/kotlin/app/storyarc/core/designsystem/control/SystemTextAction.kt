package app.storyarc.core.designsystem.control

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

/**
 * Hands a selected word or passage to the system's own dictionary or translator.
 *
 * `ebook-reader`: Look Up and Translate on a selection, with no sheet of our own. The text
 * leaves the app only for the handler the reader has installed or picks; this adds no network
 * call and no dictionary.
 */
enum class SystemTextAction(internal val action: String) {
    LOOK_UP(Intent.ACTION_DEFINE),
    TRANSLATE(Intent.ACTION_TRANSLATE),
}

internal fun SystemTextAction.intent(text: String): Intent =
    Intent(action).putExtra(Intent.EXTRA_TEXT, text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** The picker of every app that processes text, read-only, for a phone with no dictionary app. */
internal fun chooserIntent(text: String): Intent = Intent.createChooser(
    Intent(Intent.ACTION_PROCESS_TEXT)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
        .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true),
    null,
).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** Sends [text] to the system handler; when none claims the action, offers the text-processing apps. */
fun Context.sendToSystem(action: SystemTextAction, text: String) {
    if (text.isBlank()) return
    // An intent travels through Binder, which refuses about 1 MB: a whole chapter would crash.
    val sent = text.take(MAX_SENT_CHARACTERS)
    try {
        startActivity(action.intent(sent))
    } catch (_: ActivityNotFoundException) {
        try {
            startActivity(chooserIntent(sent))
        } catch (_: ActivityNotFoundException) {
            // No app on this device processes text; there is nothing to offer.
        }
    }
}

private const val MAX_SENT_CHARACTERS = 4000
