package io.github.mateozariquiey.seventv2w.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.mateozariquiey.seventv2w.sticker.BuildResult
import io.github.mateozariquiey.seventv2w.sticker.MIN_STICKERS
import io.github.mateozariquiey.seventv2w.sticker.StickerPack
import io.github.mateozariquiey.seventv2w.whatsapp.WhatsApp

/** La app entera: el tema, la pantalla que toque y los diálogos que van por encima. */
@Composable
fun App(viewModel: AppViewModel = viewModel()) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    // Desde Android 12, los colores salen del fondo de pantalla del teléfono.
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }

    // WhatsApp enseña su pantalla de confirmación y vuelve aquí con el resultado.
    val whatsAppLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val error = WhatsApp.validationError(result.data)
        if (result.resultCode == Activity.RESULT_CANCELED && error != null) {
            viewModel.message = "WhatsApp ha rechazado el pack: $error"
        }
    }
    val addToWhatsApp = { pack: StickerPack ->
        val intent = WhatsApp.addPackIntent(context, pack)
        if (intent == null) {
            viewModel.message = "WhatsApp no está instalado en este teléfono."
        } else {
            try {
                whatsAppLauncher.launch(intent)
            } catch (e: ActivityNotFoundException) {
                viewModel.message = "Esta versión de WhatsApp no admite añadir packs de stickers."
            }
        }
    }

    MaterialTheme(colorScheme = colors) {
        if (viewModel.browsing) {
            // Atrás sale primero del repaso de los elegidos y después de la pantalla.
            BackHandler {
                if (viewModel.showOnlySelected) viewModel.toggleShowOnlySelected() else viewModel.closeBrowsing()
            }
            EmotesScreen(viewModel)
        } else {
            HomeScreen(viewModel, addToWhatsApp)
        }

        when (val build = viewModel.build) {
            is BuildState.Running -> BuildProgressDialog(build, onCancel = viewModel::cancelBuild)
            is BuildState.Finished -> BuildResultDialog(
                result = build.result,
                onAdd = { pack ->
                    viewModel.dismissBuildResult()
                    viewModel.closeBrowsing()
                    addToWhatsApp(pack)
                },
                onClose = {
                    viewModel.dismissBuildResult()
                    // Con el pack creado se vuelve al inicio, que es donde aparece.
                    if (build.result.pack != null) viewModel.closeBrowsing()
                },
            )
            null -> {}
        }

        viewModel.message?.let { message ->
            AlertDialog(
                onDismissRequest = { viewModel.message = null },
                confirmButton = { TextButton(onClick = { viewModel.message = null }) { Text("Vale") } },
                text = { Text(message) },
            )
        }
    }
}

@Composable
private fun BuildProgressDialog(build: BuildState.Running, onCancel: () -> Unit) {
    AlertDialog(
        // No se cierra tocando fuera: solo con Cancelar, y mientras se guarda, de ninguna forma.
        onDismissRequest = {},
        confirmButton = { if (!build.saving) TextButton(onClick = onCancel) { Text("Cancelar") } },
        title = { Text("Creando el pack") },
        text = {
            Column {
                Text(if (build.saving) "Guardando el pack…" else "${build.done} de ${build.total} emotes convertidos")
                LinearProgressIndicator(
                    progress = { if (build.total == 0) 0f else build.done.toFloat() / build.total },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
            }
        },
    )
}

@Composable
private fun BuildResultDialog(result: BuildResult, onAdd: (StickerPack) -> Unit, onClose: () -> Unit) {
    val pack = result.pack
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = {
            if (pack != null) TextButton(onClick = { onAdd(pack) }) { Text("Añadir a WhatsApp") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cerrar") } },
        title = { Text(if (pack != null) "Pack creado" else "No se ha creado el pack") },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                if (pack != null) {
                    Text("«${pack.name}» tiene ${pack.stickers.size} stickers.")
                } else {
                    Text("Hacen falta al menos $MIN_STICKERS stickers y no han salido suficientes.")
                }
                if (result.failed.isNotEmpty()) {
                    Text("Se han quedado fuera:", Modifier.padding(top = 12.dp))
                    for (failed in result.failed) {
                        Text("• ${failed.name}: ${failed.reason}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
    )
}
