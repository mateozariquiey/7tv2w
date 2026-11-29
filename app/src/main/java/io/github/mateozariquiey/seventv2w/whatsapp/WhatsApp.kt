package io.github.mateozariquiey.seventv2w.whatsapp

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import io.github.mateozariquiey.seventv2w.sticker.StickerPack

/** Lo necesario para pedirle a WhatsApp que añada un pack. */
object WhatsApp {
    private val PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")

    /**
     * La petición para añadir [pack], o null si WhatsApp no está instalado. WhatsApp enseña su
     * propia pantalla de confirmación y devuelve el resultado a quien lanzó la petición.
     */
    fun addPackIntent(context: Context, pack: StickerPack): Intent? {
        val whatsapp = PACKAGES.firstOrNull { isInstalled(context, it) } ?: return null
        return Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK")
            .setPackage(whatsapp)
            .putExtra("sticker_pack_id", pack.id)
            .putExtra("sticker_pack_authority", StickerContentProvider.authority(context))
            .putExtra("sticker_pack_name", pack.name)
    }

    /** Si WhatsApp rechaza el pack, explica el motivo en este dato del resultado. */
    fun validationError(result: Intent?): String? = result?.getStringExtra("validation_error")

    private fun isInstalled(context: Context, packageName: String) = try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }
}
