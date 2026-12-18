package app.storyarc.feature.library

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.UntrustedCertificate
import app.storyarc.core.komga.KomgaAddress
import app.storyarc.core.komga.KomgaClient
import app.storyarc.core.komga.KomgaError
import app.storyarc.core.komga.KomgaIdentity
import app.storyarc.core.model.Source
import app.storyarc.core.model.SourceConnectionState
import app.storyarc.core.model.SourceKind
import app.storyarc.core.model.reachesOnlyAnotherDevice
import app.storyarc.core.persistence.CertificatePinStore
import app.storyarc.core.persistence.CredentialStore
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Adding a Komga server: the address, who is asking, and the secret.
 *
 * Follows [KavitaConnection] step for step. The secret is written to the secure store in the
 * catalogue's credential format, so a download that resumes after a restart still carries it.
 * iOS's `KomgaConnection` does the same.
 */
class KomgaConnection(
    private val context: Context,
    private val credentials: CredentialStore?,
    private val pins: CertificatePins = CertificatePins(),
    private val pinStore: CertificatePinStore? = null,
) : ViewModel() {

    sealed interface Step {
        data object Entering : Step
        data object Connecting : Step
        data class Untrusted(val certificate: UntrustedCertificate) : Step
        data class Confirmed(val identity: KomgaIdentity) : Step
        data class Failed(val message: String) : Step
    }

    private val _step = MutableStateFlow<Step>(Step.Entering)
    val step: StateFlow<Step> = _step.asStateFlow()

    private val readersLanguage: Context get() = context.speakingReaderLanguage()

    val address = MutableStateFlow("")
    val username = MutableStateFlow("")
    val secret = MutableStateFlow("")

    var replacing: Source? = null
        private set

    private var resolved: KomgaAddress? = null

    fun prefill(source: Source) {
        replacing = source
        address.value = source.locator.orEmpty()
        username.value = ""
        secret.value = ""
        _step.value = Step.Entering
    }

    private fun target(): KomgaAddress? = KomgaAddress.from(address.value, secret.value, username.value)

    fun waitsOnLocalNetwork(): Boolean =
        target()?.let { LocalNetworkPermission.refuses(context, it.base) } == true

    fun connect() {
        val target = target()
        if (target == null) {
            _step.value = Step.Failed(readersLanguage.getString(R.string.kavita_error_not_an_address))
            return
        }
        if (LocalNetworkPermission.refuses(context, target.base)) {
            _step.value = Step.Failed(readersLanguage.getString(R.string.kavita_error_local_network_denied))
            return
        }

        _step.value = Step.Connecting
        viewModelScope.launch {
            try {
                val identity = KomgaClient(target, pins).connect()
                resolved = target
                _step.value = Step.Confirmed(identity)
            } catch (error: KomgaError.Untrusted) {
                _step.value = Step.Untrusted(error.certificate)
            } catch (error: KomgaError) {
                _step.value = Step.Failed(describeKomga(readersLanguage, error))
            } catch (error: IOException) {
                _step.value = Step.Failed(CatalogueMessages.reachability(readersLanguage, error))
            }
        }
    }

    fun trustCertificate() {
        val current = _step.value as? Step.Untrusted ?: return
        pins.pin(current.certificate.fingerprint, current.certificate.host)
        pinStore?.save(pins.all)
        connect()
    }

    /** The source to add, or null when the secret could not be stored. Nothing is saved half-finished. */
    fun source(): Source? {
        val confirmed = _step.value as? Step.Confirmed ?: return null
        val target = resolved ?: return null
        return komgaSource(target, confirmed.identity, credentials, replacing) ?: run {
            _step.value = Step.Failed(readersLanguage.getString(R.string.komga_error_secret_not_stored))
            null
        }
    }

    fun reset() {
        _step.value = Step.Entering
    }
}

internal fun komgaSource(
    address: KomgaAddress,
    identity: KomgaIdentity,
    credentials: CredentialStore?,
    replacing: Source? = null,
): Source? {
    val id = replacing?.id ?: UUID.randomUUID()
    val reference = replacing?.credentialReference ?: CredentialStore.reference(id)
    if (credentials == null || !credentials.save(address.stored, reference)) return null

    return Source(
        id = id,
        displayName = "${identity.username} \u00b7 ${hostOf(address.base)}",
        kind = SourceKind.KOMGA_SERVER,
        state = SourceConnectionState.Connected,
        credentialReference = reference,
        // The base only: the registry is preferences, and a secret never goes there.
        locator = address.base,
    )
}

internal fun describeKomga(context: Context, error: KomgaError): String = when (error) {
    is KomgaError.Unauthorized -> context.getString(R.string.komga_error_rejected)
    is KomgaError.ClearTextCredentials -> context.getString(R.string.komga_error_clear_text)
    is KomgaError.BadAddress -> context.getString(R.string.kavita_error_not_an_address)
    is KomgaError.UnexpectedResponse, is KomgaError.RouteMissing -> context.getString(R.string.komga_error_not_komga)
    is KomgaError.Unreachable -> context.getString(R.string.catalogue_error_unreachable)
    is KomgaError.Http -> context.getString(R.string.catalogue_error_http, error.status)
    is KomgaError.Untrusted -> context.getString(R.string.catalogue_untrusted_title)
}

/** A Komga source with its address and secret, ready to browse. Null for another kind, or without a secret. */
data class KomgaSourcePage(val id: String, val title: String, val address: KomgaAddress) {
    companion object {
        fun of(source: Source, credentials: CredentialStore?): KomgaSourcePage? {
            if (source.kind != SourceKind.KOMGA_SERVER || source.reachesOnlyAnotherDevice) return null
            val base = source.locator ?: return null
            val reference = source.credentialReference ?: return null
            val address = credentials?.secret(reference)?.let { KomgaAddress.fromStored(base, it) } ?: return null
            return KomgaSourcePage(source.id.toString(), source.displayName, address)
        }
    }
}
