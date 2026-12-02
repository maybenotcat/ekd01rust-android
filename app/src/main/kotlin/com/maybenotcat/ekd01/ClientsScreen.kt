package com.maybenotcat.ekd01

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.maybenotcat.ekd01.protocol.BondIdentity
import com.maybenotcat.ekd01.protocol.BondList

@Composable
fun ClientsScreen(list: BondList?, busy: Boolean, error: String?, onReload: () -> Unit,
                  onRevoke: (BondIdentity) -> Unit, onClose: () -> Unit) {
    var selected by remember { mutableStateOf<BondIdentity?>(null) }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.remembered_clients), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        Text(stringResource(R.string.clients_policy))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TextButton(enabled = !busy, onClick = onReload) { Text(stringResource(R.string.reload)) }
        if (list != null) LazyColumn {
            items(list.clients.size) { index ->
                val client = list.clients[index]
                ListItem(headlineContent = { Text(client.displayAddress) }, trailingContent = {
                    TextButton(enabled = !busy, onClick = { selected = client }) { Text(stringResource(R.string.revoke_client)) }
                })
            }
        }
    }
    selected?.let { client ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(client.displayAddress) },
            text = { Text(stringResource(R.string.revoke_client_warning)) },
            confirmButton = { TextButton(enabled = !busy, onClick = { onRevoke(client); selected = null }) { Text(stringResource(R.string.revoke_client)) } },
            dismissButton = { TextButton(onClick = { selected = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
}
