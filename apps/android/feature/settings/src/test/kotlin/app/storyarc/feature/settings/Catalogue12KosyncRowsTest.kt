package app.storyarc.feature.settings

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.storyarc.core.kosync.KosyncStatus
import app.storyarc.core.model.KosyncAccount
import app.storyarc.core.persistence.KosyncAccountStore
import app.storyarc.core.persistence.SourceSecretStore
import app.storyarc.core.snapshots.CATALOGUE_QUALIFIERS
import app.storyarc.core.snapshots.Look
import app.storyarc.core.snapshots.catalogue
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * `reading-progress`, "Sync through a KOReader sync server": the Settings rows, empty and with
 * an unreachable server shown in the grey style. iOS's `KosyncSettingsSectionTests` mirrors the
 * sentence table.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = CATALOGUE_QUALIFIERS)
class Catalogue12KosyncRowsTest {

    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private class Secrets : SourceSecretStore {
        private val held = mutableMapOf<String, String>()
        override fun save(secret: String, reference: String) = held.put(reference, secret).let { true }
        override fun secret(reference: String) = held[reference]
        override fun remove(reference: String) = held.remove(reference) != null
    }

    private fun store(configured: Boolean): KosyncAccountStore {
        val preferences = context.getSharedPreferences("kosync-rows-test-$configured", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        return KosyncAccountStore(preferences, Secrets()).also {
            if (configured) it.save(KosyncAccount("https://sync.example.test", "ada", "key", "device"))
        }
    }

    private fun draw(entry: String, look: Look, configured: Boolean, status: KosyncStatus) =
        compose.catalogue(entry, look) {
            KosyncRows(store(configured), MutableStateFlow(status), Modifier.padding(16.dp))
        }

    @Test fun `empty form light`() = draw("kosync-rows-form", Look.Light, false, KosyncStatus.IDLE)

    @Test fun `empty form dark`() = draw("kosync-rows-form", Look.Dark, false, KosyncStatus.IDLE)

    @Test fun `empty form largest`() = draw("kosync-rows-form", Look.Largest, false, KosyncStatus.IDLE)

    @Test fun `unreachable light`() = draw("kosync-rows-unreachable", Look.Light, true, KosyncStatus.UNREACHABLE)

    @Test fun `unreachable dark`() = draw("kosync-rows-unreachable", Look.Dark, true, KosyncStatus.UNREACHABLE)

    @Test fun `unreachable largest`() = draw("kosync-rows-unreachable", Look.Largest, true, KosyncStatus.UNREACHABLE)

    @Test
    fun `each state says its own sentence, and idle says nothing`() {
        assertNull(kosyncStatusLine(KosyncStatus.IDLE))
        assertEquals(R.string.kosync_status_reachable, kosyncStatusLine(KosyncStatus.REACHABLE))
        assertEquals(R.string.kosync_status_unreachable, kosyncStatusLine(KosyncStatus.UNREACHABLE))
        assertEquals(R.string.kosync_status_refused, kosyncStatusLine(KosyncStatus.REFUSED))
    }
}
