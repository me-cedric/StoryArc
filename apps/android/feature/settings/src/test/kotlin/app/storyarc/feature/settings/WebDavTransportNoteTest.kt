package app.storyarc.feature.settings

import app.storyarc.core.model.ShareTransport
import app.storyarc.core.model.SourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * A WebDAV folder is a network share reached over HTTP, and its detail sentence follows its
 * address: `https` is encrypted, `http` is not. It never claims SMB. iOS's
 * `WebDavTransportNoteTests` holds the same table.
 */
class WebDavTransportNoteTest {

    private val smbSession = ShareTransport("SMB 3.1.1", isEncrypted = true)

    @Test
    fun `an https folder says it is encrypted and names no SMB dialect`() {
        val note = transportNote(SourceKind.NETWORK_SHARE, null, "https://ann@nas.example.com/dav")
        assertEquals(R.string.sources_detail_transport_webdav_encrypted, note?.text)
        assertEquals(null, note?.dialect)
    }

    @Test
    fun `an http folder says it is not encrypted`() {
        assertEquals(
            R.string.sources_detail_transport_webdav_plain,
            transportNote(SourceKind.NETWORK_SHARE, null, "http://nas.local/dav")?.text,
        )
    }

    @Test
    fun `an smb share is unchanged by the address rule`() {
        assertEquals(
            R.string.sources_detail_transport_encrypted,
            transportNote(SourceKind.NETWORK_SHARE, smbSession, "smb://nas/comics")?.text,
        )
        assertNotEquals(
            R.string.sources_detail_transport_webdav_encrypted,
            transportNote(SourceKind.NETWORK_SHARE, null, "smb://nas/comics")?.text,
        )
    }

    @Test
    fun `another kind of source states no transport whatever its address`() {
        assertEquals(null, transportNote(SourceKind.OPDS_CATALOG, null, "https://opds.example.com"))
    }
}
