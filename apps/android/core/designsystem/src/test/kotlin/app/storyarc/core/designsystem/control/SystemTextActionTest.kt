package app.storyarc.core.designsystem.control

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SystemTextActionTest {
    @Test
    fun lookUpIsTheSystemDefineAction() {
        val intent = SystemTextAction.LOOK_UP.intent("serendipity")
        assertEquals(Intent.ACTION_DEFINE, intent.action)
        assertEquals("serendipity", intent.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun translateIsTheSystemTranslateAction() {
        val intent = SystemTextAction.TRANSLATE.intent("Weltschmerz")
        assertEquals(Intent.ACTION_TRANSLATE, intent.action)
        assertEquals("Weltschmerz", intent.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun theFallbackOffersTextProcessorsReadOnly() {
        val inner = chooserIntent("word").getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_PROCESS_TEXT, inner.action)
        assertEquals("word", inner.getStringExtra(Intent.EXTRA_PROCESS_TEXT))
        assertTrue(inner.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false))
    }
}
