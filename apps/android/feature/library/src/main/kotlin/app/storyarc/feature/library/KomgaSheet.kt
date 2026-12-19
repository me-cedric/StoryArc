package app.storyarc.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.storyarc.core.designsystem.control.OutlinedButton
import app.storyarc.core.designsystem.navigation.StoryArcLoadingIndicator
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.model.Source

/** The sheet that adds a Komga server. The Kavita sheet's shape, with a user name field. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun KomgaSheet(
    connection: KomgaConnection,
    onAdd: (Source) -> Unit,
    onDismiss: () -> Unit,
) {
    val step by connection.step.collectAsStateWithLifecycle()
    val address by connection.address.collectAsStateWithLifecycle()
    val username by connection.username.collectAsStateWithLifecycle()
    val secret by connection.secret.collectAsStateWithLifecycle()
    val canConnect = address.isNotBlank() && secret.isNotBlank() && step !is KomgaConnection.Step.Connecting

    val requestLocalNetwork = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { connection.connect() }
    val connect = {
        if (connection.waitsOnLocalNetwork()) {
            requestLocalNetwork.launch(LocalNetworkPermission.PERMISSION)
        } else {
            connection.connect()
        }
    }

    // Hidden and Expanded only: no partial detent, so the result of Connect is not below the fold.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            SheetValue.Hidden,
            setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        KomgaForm(
            step = step,
            address = address,
            username = username,
            secret = secret,
            canConnect = canConnect,
            onAddress = { connection.address.value = it },
            onUser = { connection.username.value = it },
            onSecret = { connection.secret.value = it },
            onConnect = connect,
            onTrust = connection::trustCertificate,
            onAdd = {
                connection.source()?.let(onAdd)
                onDismiss()
            },
        )
    }
}

/** The form itself, stateless, so a snapshot can draw each of its steps. */
@Composable
internal fun KomgaForm(
    step: KomgaConnection.Step,
    address: String,
    username: String,
    secret: String,
    canConnect: Boolean,
    onAddress: (String) -> Unit,
    onUser: (String) -> Unit,
    onSecret: (String) -> Unit,
    onConnect: () -> Unit,
    onTrust: () -> Unit,
    onAdd: () -> Unit,
) {
    val palette = LocalStoryArcPalette.current
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollToEnd(step))
            .padding(horizontal = StoryArcSpace.gutter)
            .padding(bottom = StoryArcSpace.xl),
        verticalArrangement = Arrangement.spacedBy(StoryArcSpace.md),
    ) {
        Text(
            text = stringResource(R.string.komga_title),
            style = MaterialTheme.typography.headlineSmall,
            color = palette.textPrimary,
        )

        OutlinedTextField(
            value = address,
            onValueChange = { onAddress(it) },
            label = { Text(stringResource(R.string.kavita_address_label)) },
            placeholder = { Text(stringResource(R.string.komga_address_prompt)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(R.string.komga_address_hint),
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
        )

        OutlinedTextField(
            value = username,
            onValueChange = { onUser(it) },
            label = { Text(stringResource(R.string.komga_user_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(R.string.komga_user_hint),
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
        )

        OutlinedTextField(
            value = secret,
            onValueChange = { onSecret(it) },
            label = { Text(stringResource(R.string.komga_secret_label)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { if (canConnect) onConnect() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(R.string.komga_secret_hint),
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
        )

        Button(onClick = onConnect, enabled = canConnect, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.kavita_connect))
        }

        when (val current = step) {
            is KomgaConnection.Step.Entering -> Unit

            is KomgaConnection.Step.Connecting -> StoryArcLoadingIndicator(modifier = Modifier.padding(2.dp))

            is KomgaConnection.Step.Untrusted ->
                CatalogueCertificateWarning(current.certificate, onTrust = onTrust)

            is KomgaConnection.Step.Confirmed -> {
                Text(
                    text = stringResource(R.string.kavita_confirmed, current.identity.username),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                )
                Button(
                    onClick = {
                        onAdd()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.kavita_add))
                }
            }

            is KomgaConnection.Step.Failed -> {
                Text(
                    text = current.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary,
                )
                OutlinedButton(onClick = onConnect) {
                    Text(stringResource(R.string.catalogue_retry))
                }
            }
        }
    }

}
