package app.storyarc.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.storyarc.core.catalogue.UntrustedCertificate
import app.storyarc.core.designsystem.control.TextButton
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.kosync.KosyncAddress
import app.storyarc.core.kosync.KosyncError
import app.storyarc.core.kosync.KosyncStatus
import app.storyarc.core.kosync.KosyncSync
import app.storyarc.core.model.KosyncAccount
import app.storyarc.core.persistence.KosyncAccountStore
import java.util.UUID
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The one KOReader sync server: address, user name and password, and a test.
 *
 * `reading-progress`, "Sync through a KOReader sync server". The password is turned into
 * KOReader's key at once and only the key is stored, in the secure store. The status line is
 * grey text, never red: an unreachable server is a normal state and reading goes on without it.
 * iOS's `KosyncSettingsSection` is the same section.
 */
@Composable
internal fun KosyncRows(
    store: KosyncAccountStore,
    status: StateFlow<KosyncStatus> = KosyncSync.status,
    modifier: Modifier = Modifier,
) {
    val palette = LocalStoryArcPalette.current
    val scope = rememberCoroutineScope()
    val shown by status.collectAsStateWithLifecycle()
    var account by remember { mutableStateOf(store.load()) }
    var address by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var untrusted by remember { mutableStateOf<UntrustedCertificate?>(null) }
    var confirmingRemoval by remember { mutableStateOf(false) }

    suspend fun test(target: KosyncAccount) {
        untrusted = (KosyncSync.check(target) as? KosyncError.Untrusted)?.certificate
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(StoryArcSpace.xs)) {
        Text(
            text = stringResource(R.string.kosync_title),
            style = MaterialTheme.typography.titleSmall,
            color = palette.textPrimary,
        )
        Text(stringResource(R.string.kosync_about), style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
        val current = account
        if (current == null) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text(stringResource(R.string.kosync_address)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = user,
                onValueChange = { user = it },
                label = { Text(stringResource(R.string.kosync_user)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(stringResource(R.string.kosync_password)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                onClick = {
                    val made = KosyncAccount(address.trim(), user.trim(), KosyncAccount.key(password), UUID.randomUUID().toString())
                    // Nothing happens until all three are typed. Not a disabled button: it would
                    // read as a contrast fault, and a tap with an empty field says nothing useful.
                    if (KosyncAddress.accepts(made.address) && made.user.isNotEmpty() && password.isNotEmpty() && store.save(made)) {
                        account = made
                        password = ""
                        scope.launch { test(made) }
                    }
                },
            ) { Text(stringResource(R.string.kosync_save)) }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(current.address, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
                Text(current.user, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.sm)) {
                TextButton(onClick = { scope.launch { test(current) } }) { Text(stringResource(R.string.kosync_test)) }
                TextButton(onClick = { confirmingRemoval = true }) { Text(stringResource(R.string.kosync_remove)) }
            }
        }
        val certificate = untrusted
        if (certificate != null) {
            Text(
                stringResource(R.string.kosync_untrusted, certificate.host, certificate.fingerprint),
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
            )
            TextButton(onClick = {
                KosyncSync.trust(certificate)
                untrusted = null
                account?.let { scope.launch { test(it) } }
            }) { Text(stringResource(R.string.kosync_trust)) }
        } else {
            kosyncStatusLine(shown)?.let {
                Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
            }
        }
    }
    if (confirmingRemoval) {
        AlertDialog(
            onDismissRequest = { confirmingRemoval = false },
            title = { Text(stringResource(R.string.kosync_remove_confirm)) },
            text = { Text(stringResource(R.string.kosync_remove_body)) },
            confirmButton = {
                TextButton(onClick = {
                    store.clear()
                    account = null
                    untrusted = null
                    confirmingRemoval = false
                }) {
                    Text(text = stringResource(R.string.kosync_remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingRemoval = false }) {
                    Text(stringResource(R.string.settings_cancel))
                }
            },
        )
    }
}

/** The status sentence, or null when there is nothing to say. Lifted out so a test reads each state. */
internal fun kosyncStatusLine(status: KosyncStatus): Int? = when (status) {
    KosyncStatus.IDLE -> null
    KosyncStatus.REACHABLE -> R.string.kosync_status_reachable
    KosyncStatus.UNREACHABLE -> R.string.kosync_status_unreachable
    KosyncStatus.REFUSED -> R.string.kosync_status_refused
}
