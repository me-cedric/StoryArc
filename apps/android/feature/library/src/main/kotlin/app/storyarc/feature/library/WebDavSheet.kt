package app.storyarc.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.storyarc.core.designsystem.control.OutlinedButton
import app.storyarc.core.designsystem.navigation.StoryArcLoadingIndicator
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcRadius
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.model.Source

/**
 * Adding a WebDAV folder: an address, and a user name and password when the server wants them.
 * The certificate warning is [CatalogueCertificateWarning], the one an OPDS catalogue shows.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun WebDavSheet(
    connection: WebDavConnection,
    onAdd: (Source) -> Unit,
    onDismiss: () -> Unit,
) {
    val step by connection.step.collectAsStateWithLifecycle()
    val address by connection.address.collectAsStateWithLifecycle()
    val user by connection.user.collectAsStateWithLifecycle()
    val password by connection.password.collectAsStateWithLifecycle()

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
        WebDavForm(
            step = step,
            address = address,
            user = user,
            password = password,
            canConnect = connection.isReady(),
            onAddress = { connection.address.value = it },
            onUser = { connection.user.value = it },
            onPassword = { connection.password.value = it },
            onConnect = connect,
            onTrust = { connection.trustCertificate() },
            onAdd = {
                connection.source()?.let(onAdd)
                onDismiss()
            },
        )
    }
}

/** The sheet's content, with no connection behind it, so a snapshot can draw each step. */
@Composable
internal fun WebDavForm(
    step: WebDavConnection.Step,
    address: String,
    user: String,
    password: String,
    canConnect: Boolean,
    onAddress: (String) -> Unit,
    onUser: (String) -> Unit,
    onPassword: (String) -> Unit,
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
            text = stringResource(R.string.webdav_title),
            style = MaterialTheme.typography.headlineSmall,
            color = palette.textPrimary,
        )
        OutlinedTextField(
            value = address,
            onValueChange = onAddress,
            label = { Text(stringResource(R.string.webdav_address_label)) },
            placeholder = { Text(stringResource(R.string.webdav_address_prompt)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(R.string.webdav_address_hint),
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
        )
        OutlinedTextField(
            value = user,
            onValueChange = onUser,
            label = { Text(stringResource(R.string.webdav_user)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = onPassword,
            label = { Text(stringResource(R.string.catalogue_sign_in_password)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(R.string.catalogue_sign_in_stored),
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
        )
        Button(
            onClick = onConnect,
            enabled = canConnect && step !is WebDavConnection.Step.Connecting,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.catalogue_connect))
        }

        when (val current = step) {
            is WebDavConnection.Step.Entering -> Unit

            is WebDavConnection.Step.Connecting -> androidx.compose.foundation.layout.Row(
                horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.sm),
            ) {
                StoryArcLoadingIndicator(modifier = Modifier.padding(StoryArcSpace.xs))
                Text(
                    text = stringResource(R.string.catalogue_connecting),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary,
                )
            }

            is WebDavConnection.Step.Untrusted ->
                CatalogueCertificateWarning(current.certificate, onTrust)

            is WebDavConnection.Step.Confirmed -> {
                Text(
                    text = stringResource(R.string.catalogue_confirmed, current.name),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                )
                Button(
                    onClick = onAdd,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.catalogue_add))
                }
            }

            is WebDavConnection.Step.Failed -> Surface(
                color = palette.surfaceRaised,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(StoryArcRadius.md),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(StoryArcSpace.md),
                    verticalArrangement = Arrangement.spacedBy(StoryArcSpace.sm),
                ) {
                    Text(
                        text = current.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                    )
                    OutlinedButton(onClick = onConnect) { Text(stringResource(R.string.catalogue_retry)) }
                }
            }
        }
    }
}
