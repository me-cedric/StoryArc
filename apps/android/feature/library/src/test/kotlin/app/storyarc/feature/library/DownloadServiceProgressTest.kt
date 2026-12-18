package app.storyarc.feature.library

import android.app.Notification
import android.app.NotificationManager
import app.storyarc.core.model.Download
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * `offline-downloads`, *Progress outside the app*. Robolectric 4.16 has no API 36 image, so
 * the Live Update branch is a device check (tasks.md 4.4); the older branch is proved here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadServiceProgressTest {

    private val context = RuntimeEnvironment.getApplication()

    private fun download(id: String, state: Download.State, expected: Long?, got: Long) = Download(
        id = id, title = id, remote = "https://example.test/$id", mediaType = "application/epub+zip",
        state = state, expectedBytes = expected, downloadedBytes = got,
    )

    @Test
    fun `bytes add up across the active downloads that state a size`() {
        val downloads = listOf(
            download("a", Download.State.Running, 100, 50),
            download("b", Download.State.Queued, 300, 0),
            download("c", Download.State.Running, null, 900),
            download("d", Download.State.Finished, 1000, 1000),
        )
        assertEquals(12, DownloadService.percent(downloads))
    }

    @Test
    fun `with no size stated anywhere the percent is unknown`() {
        assertEquals(-1, DownloadService.percent(listOf(download("a", Download.State.Running, null, 5))))
        assertEquals(-1, DownloadService.percent(emptyList()))
    }

    private fun shown(percent: Int): Notification {
        DownloadService.follow(context, 2, percent)
        val started = requireNotNull(shadowOf(context).nextStartedService)
        val controller = Robolectric.buildService(DownloadService::class.java, started).create()
        controller.startCommand(0, 0)
        return shadowOf(controller.get().getSystemService(NotificationManager::class.java))
            .allNotifications.single()
    }

    @Test
    fun `below API 36 the ongoing notification carries a real bar`() {
        val notification = shown(40)
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING))
        assertEquals(40, notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertNotNull(notification.extras.getCharSequence(Notification.EXTRA_TITLE))
    }
}
