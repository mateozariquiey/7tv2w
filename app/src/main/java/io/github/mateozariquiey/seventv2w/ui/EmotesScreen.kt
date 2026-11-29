package io.github.mateozariquiey.seventv2w.ui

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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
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
                title = { Text(channel?.displayName ?: "Todo 7TV", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = viewModel::closeBrowsing) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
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
                                viewModel.showOnlySelected -> "Ver todos"
                                selected.size < MIN_STICKERS -> "${selected.size} de $MAX_STICKERS elegidos (mínimo $MIN_STICKERS)"
                                else -> "Ver los ${selected.size} elegidos (máximo $MAX_STICKERS)"
                            },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = { askingName = true },
                        enabled = selected.size >= MIN_STICKERS,
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Text("Crear pack")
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
                    text = { Text(if (channel != null) "Estáticos ($staticCount)" else "Estáticos") },
                )
                Tab(
                    selected = viewModel.showAnimated,
                    onClick = { viewModel.selectTab(animated = true) },
                    text = { Text(if (channel != null) "Animados ($animatedCount)" else "Animados") },
                )
            }
            if (!viewModel.showOnlySelected) {
                OutlinedTextField(
                    value = viewModel.filter,
                    onValueChange = viewModel::changeFilter,
                    label = { Text(if (channel != null) "Filtrar por nombre" else "Buscar por nombre o etiqueta (cat, pepe…)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
                if (!viewModel.showAnimated && (viewModel.exploring || animatedCount > 0)) {
                    AnimatedAsStaticSwitch(viewModel.animatedAsStatic, viewModel::showAnimatedAsStatic)
                }
            }
            when {
                viewModel.showOnlySelected -> EmoteGrid(viewModel, visible, selectedIds)
                viewModel.loadingEmotes -> CenteredBox { CircularProgressIndicator() }
                channel != null && viewModel.emotes.isEmpty() -> CenteredBox { Text("Este canal no tiene emotes en 7TV.") }
                visible.isEmpty() -> CenteredBox { Text("No hay emotes que mostrar aquí.") }
                else -> EmoteGrid(viewModel, visible, selectedIds)
            }
        }
    }

    if (askingName) {
        // De nombre se propone el canal o, en todo 7TV, lo que se haya buscado.
        val baseName = channel?.displayName ?: viewModel.filter.trim().ifEmpty { "Mi pack" }
        PackNameDialog(
            initialName = if (viewModel.showAnimated) "$baseName animados" else baseName,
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
                        TextButton(onClick = viewModel::loadMore) { Text("Cargar más") }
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

/** El interruptor que mete los emotes animados, en fijo, en la pestaña de estáticos. */
@Composable
private fun AnimatedAsStaticSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Incluir animados en fijo", modifier = Modifier.weight(1f))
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
                        contentDescription = "Animado, en fijo",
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
        title = { Text("Nombre del pack") },
        text = {
            OutlinedTextField(
                value = name,
                // WhatsApp no admite nombres de más de 128 caracteres.
                onValueChange = { name = it.take(128) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name.trim()) }, enabled = name.isNotBlank()) { Text("Crear") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancelar") } },
    )
}
