package io.github.mateozariquiey.seventv2w.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.mateozariquiey.seventv2w.R
import io.github.mateozariquiey.seventv2w.sticker.BuildResult
import io.github.mateozariquiey.seventv2w.sticker.FailedEmote
import io.github.mateozariquiey.seventv2w.sticker.FailureReason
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
            viewModel.message = context.getString(R.string.whatsapp_rejected, error)
        }
    }
    val addToWhatsApp = { pack: StickerPack ->
        val intent = WhatsApp.addPackIntent(context, pack)
        if (intent == null) {
            viewModel.message = context.getString(R.string.whatsapp_not_installed)
        } else {
            try {
                whatsAppLauncher.launch(intent)
            } catch (e: ActivityNotFoundException) {
                viewModel.message = context.getString(R.string.whatsapp_too_old)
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
                confirmButton = { TextButton(onClick = { viewModel.message = null }) { Text(stringResource(R.string.ok)) } },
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
        confirmButton = { if (!build.saving) TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.creating_pack)) },
        text = {
            Column {
                Text(
                    if (build.saving) {
                        stringResource(R.string.saving_pack)
                    } else {
                        stringResource(R.string.emotes_converted, build.done, build.total)
                    },
                )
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
            if (pack != null) TextButton(onClick = { onAdd(pack) }) { Text(stringResource(R.string.add_to_whatsapp)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(if (pack != null) R.string.pack_created else R.string.pack_not_created)) },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                if (pack != null) {
                    Text(pluralStringResource(R.plurals.pack_created_summary, pack.stickers.size, pack.name, pack.stickers.size))
                } else {
                    Text(stringResource(R.string.not_enough_stickers, MIN_STICKERS))
                }
                if (result.failed.isNotEmpty()) {
                    Text(stringResource(R.string.left_out), Modifier.padding(top = 12.dp))
                    for (failed in result.failed) {
                        Text("• ${failed.name}: ${failureText(failed)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
    )
}

@Composable
private fun failureText(failed: FailedEmote): String =
    // De un fallo inesperado se enseña su mensaje, que es lo único que se sabe de él.
    if (failed.reason == FailureReason.UNKNOWN && failed.detail != null) {
        failed.detail
    } else {
        stringResource(failed.reason.textRes(), failed.detail.orEmpty())
    }

/** El texto de cada motivo de fallo. Los que llevan detalle lo reciben como primer argumento. */
@StringRes
fun FailureReason.textRes(): Int = when (this) {
    FailureReason.DOWNLOAD_FAILED -> R.string.failure_download
    FailureReason.DOWNLOAD_HTTP_ERROR -> R.string.failure_download_http
    FailureReason.DOWNLOAD_TOO_BIG -> R.string.failure_download_too_big
    FailureReason.UNREADABLE_IMAGE -> R.string.failure_unreadable_image
    FailureReason.IMAGE_TOO_LARGE -> R.string.failure_image_too_large
    FailureReason.NOT_ANIMATED -> R.string.failure_not_animated
    FailureReason.ANIMATION_TOO_LONG -> R.string.failure_animation_too_long
    FailureReason.STATIC_TOO_HEAVY -> R.string.failure_static_too_heavy
    FailureReason.ANIMATED_TOO_HEAVY -> R.string.failure_animated_too_heavy
    FailureReason.UNKNOWN -> R.string.failure_unknown
}
