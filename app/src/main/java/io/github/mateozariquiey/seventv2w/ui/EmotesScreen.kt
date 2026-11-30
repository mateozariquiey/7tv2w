package io.github.mateozariquiey.seventv2w.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.mateozariquiey.seventv2w.R
import io.github.mateozariquiey.seventv2w.seventv.Emote
import io.github.mateozariquiey.seventv2w.sticker.MAX_STICKERS
import io.github.mateozariquiey.seventv2w.sticker.MIN_STICKERS

/** Los emotes de un canal o de la búsqueda en todo 7TV, para elegir los que van al pack. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmotesScreen(viewModel: AppViewModel) {
    val channel = viewModel.channel
    val animatedCount = viewModel.emotes.count { it.animated }
    val staticCount = viewModel.emotes.size - animatedCount
    val visible = viewModel.visibleEmotes
    val selected = viewModel.selected
    val selectedIds = selected.map { it.id }.toSet()
    var askingName by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(channel?.displayName ?: stringResource(R.string.all_7tv), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = viewModel::closeBrowsing) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Los elegidos pueden venir de otros canales o búsquedas, así que se pueden repasar aparte.
                    TextButton(onClick = viewModel::toggleShowOnlySelected, enabled = selected.isNotEmpty()) {
                        Text(
                            when {
                                viewModel.showOnlySelected -> stringResource(R.string.show_all)
                                selected.size < MIN_STICKERS ->
                                    stringResource(R.string.selected_below_min, selected.size, MAX_STICKERS, MIN_STICKERS)
                                else -> stringResource(R.string.show_selected, selected.size, MAX_STICKERS)
                            },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = { askingName = true },
                        enabled = selected.size >= MIN_STICKERS,
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Text(stringResource(R.string.create_pack))
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // Dos pestañas, porque WhatsApp no deja mezclar estáticos y animados en un pack.
            PrimaryTabRow(selectedTabIndex = if (viewModel.showAnimated) 1 else 0) {
                Tab(
                    selected = !viewModel.showAnimated,
                    onClick = { viewModel.selectTab(animated = false) },
                    // En un canal se sabe cuántos hay. En todo 7TV son demasiados para contarlos.
                    text = { Text(if (channel != null) stringResource(R.string.tab_static_count, staticCount) else stringResource(R.string.tab_static)) },
                )
                Tab(
                    selected = viewModel.showAnimated,
                    onClick = { viewModel.selectTab(animated = true) },
                    text = { Text(if (channel != null) stringResource(R.string.tab_animated_count, animatedCount) else stringResource(R.string.tab_animated)) },
                )
            }
            if (!viewModel.showOnlySelected) {
                OutlinedTextField(
                    value = viewModel.filter,
                    onValueChange = viewModel::changeFilter,
                    label = { Text(stringResource(if (channel != null) R.string.filter_by_name else R.string.search_by_name_or_tag)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
                if (!viewModel.showAnimated && (viewModel.exploring || animatedCount > 0)) {
                    MixSwitch(R.string.animated_as_static, viewModel.animatedAsStatic, viewModel::showAnimatedAsStatic)
                }
                if (viewModel.showAnimated && (viewModel.exploring || staticCount > 0)) {
                    MixSwitch(R.string.static_in_animated, viewModel.staticInAnimated, viewModel::showStaticInAnimated)
                }
            }
            when {
                viewModel.showOnlySelected -> EmoteGrid(viewModel, visible, selectedIds)
                viewModel.loadingEmotes -> CenteredBox { CircularProgressIndicator() }
                channel != null && viewModel.emotes.isEmpty() -> CenteredBox { Text(stringResource(R.string.channel_has_no_emotes)) }
                visible.isEmpty() -> CenteredBox { Text(stringResource(R.string.no_emotes_here)) }
                else -> EmoteGrid(viewModel, visible, selectedIds)
            }
        }
    }

    if (askingName) {
        // De nombre se propone el canal o, en todo 7TV, lo que se haya buscado.
        val baseName = channel?.displayName ?: viewModel.filter.trim().ifEmpty { stringResource(R.string.default_pack_name) }
        PackNameDialog(
            initialName = if (viewModel.showAnimated) stringResource(R.string.animated_pack_name, baseName) else baseName,
            onCreate = { name ->
                askingName = false
                viewModel.createPack(name)
            },
            onCancel = { askingName = false },
        )
    }
}

@Composable
private fun EmoteGrid(viewModel: AppViewModel, emotes: List<Emote>, selectedIds: Set<String>) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 84.dp),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(emotes, key = { it.id }) { emote ->
            EmoteCell(
                emote,
                // En la pestaña de estáticos, un animado se ve como quedará: quieto.
                frozen = !viewModel.showAnimated,
                selected = emote.id in selectedIds,
                onClick = { viewModel.toggle(emote) },
            )
        }
        if (viewModel.canLoadMore && !viewModel.showOnlySelected) {
            // Ocupa la fila entera, debajo del último emote.
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                    if (viewModel.loadingMore) {
                        CircularProgressIndicator()
                    } else {
                        TextButton(onClick = viewModel::loadMore) { Text(stringResource(R.string.load_more)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CenteredBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { content() }
}

/**
 * El interruptor que mete en una pestaña los emotes de la otra: los animados, en fijo, en la de
 * estáticos, o los estáticos, como animación quieta, en la de animados.
 */
@Composable
private fun MixSwitch(@StringRes label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), modifier = Modifier.weight(1f))
        // El toque lo recoge la fila entera, para que también valga pulsar el texto.
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun EmoteCell(emote: Emote, frozen: Boolean, selected: Boolean, onClick: () -> Unit) {
    Surface(
        selected = selected,
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                AsyncImage(
                    model = if (frozen) emote.staticUrl else emote.thumbnailUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).padding(4.dp),
                )
                if (frozen && emote.animated) {
                    // Marca los que en origen se mueven, para distinguirlos de los estáticos.
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.animated_shown_still),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.TopEnd).size(16.dp),
                    )
                }
            }
            Text(
                emote.name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PackNameDialog(initialName: String, onCreate: (String) -> Unit, onCancel: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.pack_name)) },
        text = {
            OutlinedTextField(
                value = name,
                // WhatsApp no admite nombres de más de 128 caracteres.
                onValueChange = { name = it.take(128) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.create)) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
