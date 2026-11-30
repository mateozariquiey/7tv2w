package io.github.mateozariquiey.seventv2w.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.mateozariquiey.seventv2w.R
import io.github.mateozariquiey.seventv2w.seventv.Channel
import io.github.mateozariquiey.seventv2w.sticker.StickerPack

/** Pantalla de inicio: buscar un canal o entrar a buscar en todo 7TV y, debajo, los packs ya creados. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(viewModel: AppViewModel, onAddToWhatsApp: (StickerPack) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    // Se guarda el identificador y no el pack, para que el diálogo sobreviva a un giro de pantalla.
    var packToDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val search = {
        keyboard?.hide()
        viewModel.search()
    }

    Scaffold(topBar = { TopAppBar(title = { Text("7tv2w") }) }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                OutlinedTextField(
                    value = viewModel.query,
                    onValueChange = { viewModel.query = it },
                    label = { Text(stringResource(R.string.twitch_channel)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    trailingIcon = {
                        if (viewModel.searching) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(onClick = search) { Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search)) }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                // Para packs por tema (gatos, pepes…), que juntan emotes de muchos canales.
                OutlinedButton(onClick = viewModel::explore, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.search_all_7tv))
                }
            }

            val results = viewModel.searchResults
            if (results != null) {
                if (results.isEmpty()) {
                    item { Text(stringResource(R.string.no_channels_found)) }
                }
                items(results, key = { "canal-" + it.twitchId }) { channel ->
                    ChannelRow(channel, onClick = { viewModel.openChannel(channel) })
                }
            }

            item { Text(stringResource(R.string.your_packs), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp)) }
            if (viewModel.packs.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.no_packs_yet),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(viewModel.packs, key = { it.id }) { pack ->
                PackCard(
                    pack = pack,
                    trayIcon = viewModel.trayIconFile(pack),
                    onAdd = { onAddToWhatsApp(pack) },
                    onDelete = { packToDeleteId = pack.id },
                )
            }
        }
    }

    viewModel.packs.firstOrNull { it.id == packToDeleteId }?.let { pack ->
        AlertDialog(
            onDismissRequest = { packToDeleteId = null },
            title = { Text(stringResource(R.string.delete_pack_title, pack.name)) },
            text = { Text(stringResource(R.string.delete_pack_message)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deletePack(pack)
                    packToDeleteId = null
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { packToDeleteId = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ChannelRow(channel: Channel, onClick: () -> Unit) {
    Card(onClick = onClick) {
        ListItem(
            headlineContent = { Text(channel.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = { Text("twitch.tv/${channel.login}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingContent = {
                AsyncImage(
                    model = channel.avatarUrl,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp).clip(CircleShape),
                )
            },
        )
    }
}

@Composable
private fun PackCard(pack: StickerPack, trayIcon: Any, onAdd: () -> Unit, onDelete: () -> Unit) {
    Card {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(model = trayIcon, contentDescription = null, modifier = Modifier.size(48.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(pack.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        pluralStringResource(
                            if (pack.animated) R.plurals.pack_animated_stickers else R.plurals.pack_static_stickers,
                            pack.stickers.size,
                            pack.stickers.size,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete_pack)) }
            }
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.CenterEnd) {
                Button(onClick = onAdd) { Text(stringResource(R.string.add_to_whatsapp)) }
            }
        }
    }
}
