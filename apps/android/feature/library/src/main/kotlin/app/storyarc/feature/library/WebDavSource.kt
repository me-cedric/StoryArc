package app.storyarc.feature.library

import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.OpdsCredential
import app.storyarc.core.catalogue.WebDavAddress
import app.storyarc.core.catalogue.WebDavClient
import app.storyarc.core.catalogue.WebDavEntry
import app.storyarc.core.catalogue.WebDavError
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceConnectionState
import app.storyarc.core.model.SourceKind
import app.storyarc.core.model.reachesOnlyAnotherDevice
import app.storyarc.core.persistence.CredentialStore
import app.storyarc.core.smb.SmbEntry
import java.util.UUID

/**
 * What is needed to open a saved WebDAV folder: the same source kind as a share, told apart by
 * its locator (`http(s)://` here, `smb://` for [SmbPage]). iOS's `WebDavPage` is its twin.
 */
data class WebDavPage(val id: String, val title: String, val address: WebDavAddress) {
    companion object {
        /** Null when the source is not a WebDAV folder, has no address, or has lost its password. */
        fun of(source: Source, credentials: CredentialStore?): WebDavPage? =
            of(source) { credentials?.secret(it) }

        /** [of], with the secure store replaced by [secret], which a JVM test can supply. */
        internal fun of(source: Source, secret: (String) -> String?): WebDavPage? {
            if (source.kind != SourceKind.NETWORK_SHARE || source.reachesOnlyAnotherDevice) return null
            val locator = source.locator ?: return null
            if (!WebDavAddress.isWebDavLocator(locator)) return null
            // Stored as `OpdsCredential` is, so that `SourceRangeTransport` and the download queue,
            // which read every source's secret that way, send this folder's credential too.
            val stored = source.credentialReference?.let(secret)
            val basic = stored?.let(OpdsCredential::of) as? OpdsCredential.Basic
            if (source.credentialReference != null && basic == null) return null
            val address = WebDavAddress.fromLocator(locator, basic?.password) ?: return null
            return WebDavPage(source.id.toString(), source.displayName, address.copy(username = basic?.user ?: address.username))
        }
    }

    /** The bounded walk of [SmbContributor], over this folder. */
    internal suspend fun walk(sourceId: UUID, pins: CertificatePins, queue: List<String> = listOf(address.rootPath)): SmbContributor.Page {
        val client = WebDavClient(address, pins)
        return SmbContributor.page(
            sourceId,
            queue,
            list = { folder -> client.list(folder).map(WebDavEntry::asShareEntry) },
            locate = { address.url(it.path) },
        )
    }
}

private fun WebDavEntry.asShareEntry() = SmbEntry(name = name, path = path, isDirectory = isDirectory, length = length)

/**
 * What a WebDAV refusal means for the source that named it. Only a refused password is
 * `Unauthorized`; a server that does not answer is offline, which is grey.
 */
object WebDavSourceState {
    fun of(error: Exception, now: Long, unauthorizedReason: String): SourceConnectionState =
        if (error is WebDavError.Unauthorized) {
            SourceConnectionState.Unauthorized(unauthorizedReason)
        } else {
            SourceConnectionState.Unreachable(now)
        }
}
