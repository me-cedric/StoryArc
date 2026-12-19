package app.storyarc.feature.library

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.emptyFlow
import app.storyarc.core.designsystem.navigation.StoryArcLoadingIndicator
import app.storyarc.core.designsystem.control.MIN_TOUCH_TARGET
import app.storyarc.core.designsystem.theme.LocalStoryArcPalette
import app.storyarc.core.designsystem.tokens.StoryArcSpace
import app.storyarc.core.smb.SmbDiscovery
import app.storyarc.core.smb.SmbAddress
import app.storyarc.core.model.Source

/**
 * Adding a network share.
 *
 * Two steps in one sheet: what to connect to, then which folder to read. `network-share`
 * asks for both -- the connection "validated before saving" with the specific failure named,
 * and the reader able to "browse the share's directory tree and pick the folder to use as
 * the library root".
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SmbSheet(
    connection: SmbConnection,
    onAdd: (Source) -> Unit,
    onDismiss: () -> Unit,
    /** Switches to the WebDAV sheet, the other transport of a network share. Absent when re-entering a password. */
    onWebDav: (() -> Unit)? = null,
) {
    val palette = LocalStoryArcPalette.current
    val step by connection.step.collectAsStateWithLifecycle()

    // Hidden and Expanded only: no partial detent, so the result of Connect is not below the fold.
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            SheetValue.Hidden,
            setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollToEnd(step))
                .padding(horizontal = StoryArcSpace.gutter)
                .padding(bottom = StoryArcSpace.xl),
            verticalArrangement = Arrangement.spacedBy(StoryArcSpace.md),
        ) {
            Text(
                text = stringResource(R.string.smb_title),
                style = MaterialTheme.typography.headlineSmall,
                color = palette.textPrimary,
            )

            when (val current = step) {
                is SmbConnection.Step.Browsing -> Chooser(connection, current, onAdd, onDismiss)
                else -> {
                    Details(connection, current)
                    onWebDav?.let { TextButton(onClick = it) { Text(stringResource(R.string.webdav_use_instead)) } }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Details(connection: SmbConnection, step: SmbConnection.Step) {
    val palette = LocalStoryArcPalette.current
    val context = LocalContext.current

    // D25 / `network-share` "Local network permission denied": SDK 37 gates discovery, and
    // the first connection to a share, behind a runtime permission. Requested here because
    // opening this sheet is the first moment either is needed.
    var localNetworkGranted by remember { mutableStateOf(LocalNetworkPermission.isGranted(context)) }
    val requestLocalNetwork = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> localNetworkGranted = granted }
    LaunchedEffect(Unit) {
        if (LocalNetworkPermission.blocks(Build.VERSION.SDK_INT, localNetworkGranted)) {
            requestLocalNetwork.launch(LocalNetworkPermission.PERMISSION)
        }
    }
    val discoveryBlocked = LocalNetworkPermission.blocks(Build.VERSION.SDK_INT, localNetworkGranted)

    // `network-share` marks discovery a SHOULD and is firm that "manual entry is always
    // available and never gated behind discovery". So the list sits above the form and an
    // empty one shows nothing at all -- no spinner, no "searching", no reason to wait.
    val discovery = remember(context, discoveryBlocked) {
        if (discoveryBlocked) emptyFlow() else SmbDiscovery.hosts(context)
    }
    val hosts by discovery.collectAsStateWithLifecycle(initialValue = emptyList())

    if (discoveryBlocked) {
        Text(
            text = stringResource(R.string.smb_discovery_local_network_denied),
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
        )
    } else if (hosts.isNotEmpty()) {
        Text(
            text = stringResource(R.string.smb_found),
            style = MaterialTheme.typography.labelLarge,
            color = palette.textSecondary,
        )
        val useHost = stringResource(R.string.smb_use_host)
        hosts.forEach { host ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.sm),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClickLabel = useHost) {
                        connection.host.value =
                            if (host.port == SmbAddress.DEFAULT_PORT) {
                                host.address
                            } else {
                                "${host.address}:${host.port}"
                            }
                    }
                    .defaultMinSize(minHeight = MIN_TOUCH_TARGET)
                    .padding(vertical = StoryArcSpace.xs),
            ) {
                Icon(
                    imageVector = Icons.Filled.Dns,
                    contentDescription = null,
                    tint = palette.textSecondary,
                )
                Text(
                    text = "${host.name} · ${host.address}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.textPrimary,
                )
            }
        }
    }

    val host by connection.host.collectAsStateWithLifecycle()
    val share by connection.share.collectAsStateWithLifecycle()
    val username by connection.username.collectAsStateWithLifecycle()
    val password by connection.password.collectAsStateWithLifecycle()
    val canConnect = connection.isReady() && step !is SmbConnection.Step.Connecting

    OutlinedTextField(
        value = host,
        onValueChange = { connection.host.value = it },
        label = { Text(stringResource(R.string.smb_host_label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        text = stringResource(R.string.smb_host_hint),
        style = MaterialTheme.typography.bodySmall,
        color = palette.textSecondary,
    )

    OutlinedTextField(
        value = share,
        onValueChange = { connection.share.value = it },
        label = { Text(stringResource(R.string.smb_share_label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )

    OutlinedTextField(
        value = username,
        onValueChange = { connection.username.value = it },
        label = { Text(stringResource(R.string.smb_user_label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        text = stringResource(R.string.smb_user_hint),
        style = MaterialTheme.typography.bodySmall,
        color = palette.textSecondary,
    )

    OutlinedTextField(
        value = password,
        onValueChange = { connection.password.value = it },
        label = { Text(stringResource(R.string.smb_password_label)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { if (canConnect) connection.connect() }),
        modifier = Modifier.fillMaxWidth(),
    )

    Button(
        onClick = { connection.connect() },
        enabled = canConnect,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.smb_connect))
    }

    when (step) {
        is SmbConnection.Step.Connecting ->
            StoryArcLoadingIndicator(modifier = Modifier.padding(2.dp))

        // `network-share` wants the specific failure, and the four the client separates are
        // four different sentences here.
        is SmbConnection.Step.Failed -> Text(
            text = step.message,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textPrimary,
        )

        else -> Unit
    }
}

@Composable
private fun ColumnScope.Chooser(
    connection: SmbConnection,
    step: SmbConnection.Step.Browsing,
    onAdd: (Source) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalStoryArcPalette.current
    val folders = step.entries.filter { it.isDirectory }

    // `network-share`: the detail screen states whether the connection is encrypted. Said
    // here too, because this is the moment a reader decides whether to trust it.
    //
    // Signing is said in the same breath, and it is the half that is usually true: neither
    // client encrypts (ADR-0010), but a server that can sign now signs, and an unsigned
    // session is one an attacker on the same network can rewrite. Composed rather than
    // concatenated, so the separator stays inside the translated string.
    val transport = stringResource(
        if (step.identity.isEncrypted) R.string.smb_encrypted else R.string.smb_not_encrypted,
        step.identity.dialect,
    )
    Text(
        text = stringResource(
            if (step.identity.isSigned) R.string.smb_signed else R.string.smb_not_signed,
            transport,
        ),
        style = MaterialTheme.typography.bodySmall,
        color = palette.textSecondary,
    )

    Text(
        text = step.path.ifEmpty { stringResource(R.string.smb_root) },
        style = MaterialTheme.typography.titleMedium,
        color = palette.textPrimary,
    )

    LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
        connection.parentOf(step.path)?.let { parent ->
            item(key = "up") {
                FolderRow(name = stringResource(R.string.catalogue_back), isUp = true) {
                    connection.enter(parent)
                }
            }
        }
        items(folders, key = { it.path }) { folder ->
            FolderRow(name = folder.name, isUp = false) { connection.enter(folder.path) }
        }
    }

    Button(
        onClick = {
            connection.source()?.let(onAdd)
            onDismiss()
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.smb_use_folder))
    }
}

@Composable
private fun FolderRow(name: String, isUp: Boolean, onOpen: () -> Unit) {
    val palette = LocalStoryArcPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StoryArcSpace.sm),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .defaultMinSize(minHeight = MIN_TOUCH_TARGET)
            .padding(vertical = StoryArcSpace.xs),
    ) {
        Icon(
            imageVector = if (isUp) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.Folder,
            contentDescription = null,
            tint = palette.textSecondary,
        )
        Text(name, style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
    }
}
