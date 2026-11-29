package io.github.mateozariquiey.seventv2w.whatsapp

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import io.github.mateozariquiey.seventv2w.sticker.PackStore
import io.github.mateozariquiey.seventv2w.sticker.StickerPack
import java.io.File
import java.io.FileNotFoundException

/**
 * La puerta por la que WhatsApp lee los packs. WhatsApp no recibe los archivos: cuando se le pide
 * añadir un pack, y después cada vez que lo necesita, pregunta a este ContentProvider. Las
 * direcciones y los nombres de las columnas los fija WhatsApp
 * (https://github.com/WhatsApp/stickers/tree/main/Android):
 *
 * - `metadata` y `metadata/<pack>`: los datos de todos los packs o de uno.
 * - `stickers/<pack>`: la lista de stickers de un pack.
 * - `stickers_asset/<pack>/<archivo>`: el contenido de un sticker o del icono.
 *
 * Solo sirve para leer.
 */
class StickerContentProvider : ContentProvider() {
    private lateinit var store: PackStore
    private lateinit var matcher: UriMatcher

    override fun onCreate(): Boolean {
        val context = context ?: return false
        store = PackStore(packsFolder(context))
        // Android crea el ContentProvider una vez, al arrancar el proceso y antes que las
        // pantallas, así que aquí todavía no puede haber ningún pack creándose.
        store.deleteLeftovers()
        val authority = authority(context)
        matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(authority, "metadata", ALL_PACKS)
            addURI(authority, "metadata/*", ONE_PACK)
            addURI(authority, "stickers/*", STICKERS)
            addURI(authority, "stickers_asset/*/*", FILE)
        }
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor {
        val cursor = when (matcher.match(uri)) {
            ALL_PACKS -> packsCursor(store.list())
            ONE_PACK -> packsCursor(listOfNotNull(store.find(uri.lastPathSegment.orEmpty())))
            STICKERS -> stickersCursor(store.find(uri.lastPathSegment.orEmpty()))
            else -> throw IllegalArgumentException("Dirección desconocida: $uri")
        }
        cursor.setNotificationUri(context?.contentResolver, uri)
        return cursor
    }

    /**
     * Entrega un sticker o un icono. Android usa esta función tanto si quien lee pide un archivo
     * como si pide un flujo de datos, que es lo que hace el ejemplo oficial de WhatsApp.
     */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        // Android solo exige el permiso de lectura cuando se abre para leer. Si se abre para
        // escribir comprueba el de escritura, que este proveedor no tiene, así que sin esta línea
        // cualquier app podría pedir "w" y llevarse el archivo sin permiso.
        if (mode != "r") throw SecurityException("Solo lectura")
        if (matcher.match(uri) != FILE) throw FileNotFoundException("Dirección desconocida: $uri")
        val (packId, fileName) = uri.pathSegments.takeLast(2)
        // El almacén solo entrega archivos que el pack declara, así que una dirección
        // manipulada no puede sacar otros archivos de la app.
        val file = store.file(packId, fileName) ?: throw FileNotFoundException("No existe: $uri")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String {
        val authority = authority(context!!)
        return when (matcher.match(uri)) {
            ALL_PACKS -> "vnd.android.cursor.dir/vnd.$authority.metadata"
            ONE_PACK -> "vnd.android.cursor.item/vnd.$authority.metadata"
            STICKERS -> "vnd.android.cursor.dir/vnd.$authority.stickers"
            FILE -> if (uri.lastPathSegment.orEmpty().endsWith(".png")) "image/png" else "image/webp"
            else -> throw IllegalArgumentException("Dirección desconocida: $uri")
        }
    }

    private fun packsCursor(packs: List<StickerPack>): Cursor {
        val cursor = MatrixCursor(
            arrayOf(
                "sticker_pack_identifier",
                "sticker_pack_name",
                "sticker_pack_publisher",
                "sticker_pack_icon",
                "android_play_store_link",
                "ios_app_download_link",
                "sticker_pack_publisher_email",
                "sticker_pack_publisher_website",
                "sticker_pack_privacy_policy_website",
                "sticker_pack_license_agreement_website",
                "image_data_version",
                "whatsapp_will_not_cache_stickers",
                "animated_sticker_pack",
            ),
        )
        for (pack in packs) {
            cursor.addRow(
                arrayOf<Any>(
                    pack.id,
                    pack.name,
                    PUBLISHER,
                    pack.trayIconFileName,
                    "", "", "", "", "", "",
                    // Un pack no cambia después de crearse, así que su versión es siempre la misma.
                    "1",
                    0,
                    if (pack.animated) 1 else 0,
                ),
            )
        }
        return cursor
    }

    private fun stickersCursor(pack: StickerPack?): Cursor {
        val cursor = MatrixCursor(arrayOf("sticker_file_name", "sticker_emoji", "sticker_accessibility_text"))
        for (sticker in pack?.stickers.orEmpty()) {
            cursor.addRow(arrayOf<Any>(sticker.fileName, EMOJI, sticker.emoteName.take(MAX_ACCESSIBILITY_TEXT)))
        }
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException("Solo lectura")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int =
        throw UnsupportedOperationException("Solo lectura")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int =
        throw UnsupportedOperationException("Solo lectura")

    companion object {
        const val PUBLISHER = "7tv2w"

        /** WhatsApp pide al menos un emoji por sticker. Un emote no tiene uno propio, así que es fijo. */
        private const val EMOJI = "🙂"
        private const val MAX_ACCESSIBILITY_TEXT = 125

        private const val ALL_PACKS = 1
        private const val ONE_PACK = 2
        private const val STICKERS = 3
        private const val FILE = 4

        /** El nombre con el que Android identifica a este ContentProvider (el del manifiesto). */
        fun authority(context: Context) = "${context.packageName}.stickercontentprovider"

        fun packsFolder(context: Context) = File(context.filesDir, "packs")
    }
}
