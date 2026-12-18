package app.storyarc.feature.library

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.UntrustedCertificate
import app.storyarc.core.catalogue.WebDavAddress
import app.storyarc.core.catalogue.WebDavClient
import app.storyarc.core.catalogue.WebDavError
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceConnectionState
import app.storyarc.core.model.SourceKind
import app.storyarc.core.persistence.CertificatePinStore
import app.storyarc.core.persistence.CredentialStore
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Adding a WebDAV folder, from an address to a saved source.
 *
 * `network-share`'s *WebDAV transport*: the folder is listed before it is saved, and the
 * specific failure is said. The same state machine as [CatalogueConnection], over one
 * `PROPFIND`. iOS's `WebDavConnection` is its twin.
 */
class WebDavConnection(
    private val context: Context,
    private val pins: CertificatePins,
    private val pinStore: CertificatePinStore?,
    private val credentials: CredentialStore?,
) : ViewModel() {

    sealed interface Step {
        data object Entering : Step

        data object Connecting : Step

        /** The server's certificate is not one the system vouches for. */
        data class Untrusted(val certificate: UntrustedCertificate) : Step

        /** The folder listed. [name] is what the source will be called. */
        data class Confirmed(val name: String) : Step

        data class Failed(val message: String) : Step
    }

    private val _step = MutableStateFlow<Step>(Step.Entering)
    val step: StateFlow<Step> = _step.asStateFlow()

    private val readersLanguage: Context get() = context.speakingReaderLanguage()

    val address = MutableStateFlow("")
    val user = MutableStateFlow("")
    val password = MutableStateFlow("")

    /** The source being put back when a refused password is re-entered. See [CatalogueConnection.replacing]. */
    var replacing: Source? = null
        private set

    private var resolved: WebDavAddress? = null

    /** The address comes back, the password does not. */
    fun prefill(source: Source) {
        replacing = source
        val parsed = source.locator?.let { WebDavAddress.fromLocator(it, null) }
        address.value = parsed?.url.orEmpty()
        user.value = parsed?.username.orEmpty()
        password.value = ""
        _step.value = Step.Entering
    }

    fun isReady(): Boolean = address.value.isNotBlank()

    /** Whether [connect] would wait on local network access the reader has not granted. */
    fun waitsOnLocalNetwork(): Boolean =
        parsed()?.let { LocalNetworkPermission.refuses(context, it.url) } == true

    fun connect() {
        val target = parsed()
        if (target == null) {
            _step.value = Step.Failed(readersLanguage.getString(R.string.webdav_error_not_an_address))
            return
        }
        if (LocalNetworkPermission.refuses(context, target.url)) {
            _step.value = Step.Failed(readersLanguage.getString(R.string.catalogue_error_local_network_denied))
            return
        }
        viewModelScope.launch { attempt(target) }
    }

    /** Accepts the one certificate the sheet showed, then tries again. Only reachable from [Step.Untrusted]. */
    fun trustCertificate() {
        val current = _step.value as? Step.Untrusted ?: return
        val target = resolved ?: return
        pins.pin(current.certificate.fingerprint, current.certificate.host)
        pinStore?.save(pins.all)
        viewModelScope.launch { attempt(target) }
    }

    /** The source to save. Null before the folder listed, or when the password cannot be stored. */
    fun source(): Source? {
        val confirmed = _step.value as? Step.Confirmed ?: return null
        val target = resolved ?: return null
        val id = replacing?.id ?: UUID.randomUUID()
        var reference: String? = null
        val credential = target.credential
        if (credential != null) {
            val key = replacing?.credentialReference ?: CredentialStore.reference(id)
            // The form every source's secret is stored in, which the ranged reader and the
            // download queue read back by origin.
            if (credentials == null || !credentials.save(credential.stored, key)) {
                _step.value = Step.Failed(readersLanguage.getString(R.string.webdav_error_secret_not_stored))
                return null
            }
            reference = key
        }
        return Source(
            id = id,
            displayName = confirmed.name,
            kind = SourceKind.NETWORK_SHARE,
            state = SourceConnectionState.Connected,
            credentialReference = reference,
            locator = target.locator,
        )
    }

    fun reset() {
        _step.value = Step.Entering
    }

    private fun parsed() = WebDavAddress.parse(address.value, user.value.ifBlank { null }, password.value.ifBlank { null })

    private suspend fun attempt(target: WebDavAddress) {
        resolved = target
        _step.value = Step.Connecting
        _step.value = try {
            WebDavClient(target, pins).list()
            Step.Confirmed(target.displayName)
        } catch (error: WebDavError.Untrusted) {
            Step.Untrusted(error.certificate)
        } catch (error: WebDavError) {
            Step.Failed(describe(error))
        }
    }

    private fun describe(error: WebDavError): String = readersLanguage.getString(error.messageRes())
}

/** The sentence for a refusal. The folder browser says the same ones. */
internal fun WebDavError.messageRes(): Int = when (this) {
    is WebDavError.Unreachable, is WebDavError.Untrusted -> R.string.webdav_error_host_unreachable
    is WebDavError.Unauthorized -> R.string.webdav_error_authentication
    is WebDavError.NotFound -> R.string.webdav_error_not_found
    is WebDavError.NotWebDav -> R.string.webdav_error_not_webdav
    is WebDavError.ClearTextCredentials -> R.string.webdav_error_clear_text
    is WebDavError.Hostile -> R.string.webdav_error_hostile
}
