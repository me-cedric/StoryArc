package app.storyarc.feature.library

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.storyarc.core.audiobookshelf.AbsAddress
import app.storyarc.core.audiobookshelf.AbsError
import app.storyarc.core.audiobookshelf.AbsSource
import app.storyarc.core.audiobookshelf.AudiobookshelfClient
import app.storyarc.core.catalogue.CertificatePins
import app.storyarc.core.catalogue.UntrustedCertificate
import app.storyarc.core.model.AudiobookshelfAccount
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
 * Adding an Audiobookshelf server: the address, a user name and a password.
 *
 * The password is used once to log in and is never kept. The token goes to the secure store in
 * the catalogue's bearer format, so a download that resumes after a restart still carries it.
 * iOS's `AudiobookshelfConnection` does the same.
 */
class AudiobookshelfConnection(
    private val context: Context,
    private val credentials: CredentialStore?,
    private val pins: CertificatePins = CertificatePins(),
    private val pinStore: CertificatePinStore? = null,
) : ViewModel() {

    sealed interface Step {
        data object Entering : Step
        data object Connecting : Step
        data class Untrusted(val certificate: UntrustedCertificate) : Step
        data class Confirmed(val account: AudiobookshelfAccount) : Step
        data class Failed(val message: String) : Step
    }

    private val _step = MutableStateFlow<Step>(Step.Entering)
    val step: StateFlow<Step> = _step.asStateFlow()

    private val readersLanguage: Context get() = context.speakingReaderLanguage()

    val address = MutableStateFlow("")
    val username = MutableStateFlow("")
    val password = MutableStateFlow("")

    var replacing: Source? = null
        private set

    fun prefill(source: Source) {
        replacing = source
        address.value = source.locator.orEmpty()
        username.value = source.displayName.substringBefore(" \u00b7 ")
        password.value = ""
        _step.value = Step.Entering
    }

    private fun typed(): String {
        val text = address.value.trim()
        return if (text.contains("://")) text else "https://$text"
    }

    fun waitsOnLocalNetwork(): Boolean = LocalNetworkPermission.refuses(context, typed())

    fun connect() {
        val where = typed()
        if (address.value.isBlank() || !AbsAddress.accepts(where)) {
            _step.value = Step.Failed(readersLanguage.getString(R.string.audiobookshelf_error_address))
            return
        }
        if (LocalNetworkPermission.refuses(context, where)) {
            _step.value = Step.Failed(readersLanguage.getString(R.string.kavita_error_local_network_denied))
            return
        }
        _step.value = Step.Connecting
        viewModelScope.launch {
            try {
                val account = AudiobookshelfClient(pins).login(where, username.value.trim(), password.value)
                password.value = ""
                _step.value = Step.Confirmed(account)
            } catch (error: AbsError.Untrusted) {
                _step.value = Step.Untrusted(error.certificate)
            } catch (error: AbsError) {
                _step.value = Step.Failed(describeAudiobookshelf(readersLanguage, error))
            }
        }
    }

    fun trustCertificate() {
        val current = _step.value as? Step.Untrusted ?: return
        pins.pin(current.certificate.fingerprint, current.certificate.host)
        pinStore?.save(pins.all)
        connect()
    }

    /** The source to add, or null when the token could not be stored. Nothing is saved half-finished. */
    fun source(): Source? {
        val confirmed = _step.value as? Step.Confirmed ?: return null
        return audiobookshelfSource(confirmed.account, credentials, replacing) ?: run {
            _step.value = Step.Failed(readersLanguage.getString(R.string.audiobookshelf_error_secret_not_stored))
            null
        }
    }

    fun reset() {
        _step.value = Step.Entering
    }
}

internal fun audiobookshelfSource(
    account: AudiobookshelfAccount,
    credentials: CredentialStore?,
    replacing: Source? = null,
): Source? {
    val id = replacing?.id ?: UUID.randomUUID()
    val reference = replacing?.credentialReference ?: CredentialStore.reference(id)
    if (credentials == null || !credentials.save(AbsSource.stored(account), reference)) return null
    return Source(
        id = id,
        displayName = "${account.user} \u00b7 ${hostOf(account.address)}",
        kind = SourceKind.AUDIOBOOKSHELF_SERVER,
        state = SourceConnectionState.Connected,
        credentialReference = reference,
        // The address only: the registry is preferences, and a token never goes there.
        locator = account.address,
    )
}

internal fun describeAudiobookshelf(context: Context, error: AbsError): String = when (error) {
    is AbsError.Refused -> context.getString(R.string.audiobookshelf_error_rejected)
    is AbsError.Untrusted -> context.getString(R.string.catalogue_untrusted_title)
    is AbsError.NotFound, is AbsError.BadId -> context.getString(R.string.audiobookshelf_error_not_abs)
    is AbsError.Unreachable -> context.getString(R.string.catalogue_error_unreachable)
}

/** A saved Audiobookshelf source with its account, ready to browse. Null for another kind, or without a token. */
data class AudiobookshelfSourcePage(val id: String, val title: String, val account: AudiobookshelfAccount) {
    companion object {
        fun of(source: Source, credentials: CredentialStore?): AudiobookshelfSourcePage? =
            AbsSource.account(source, credentials)?.let { AudiobookshelfSourcePage(source.id.toString(), source.displayName, it) }
    }
}
