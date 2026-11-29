package io.github.mateozariquiey.seventv2w.sticker

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale

class Sticker(
    val fileName: String,
    /** Nombre del emote, que WhatsApp usa como texto alternativo. */
    val emoteName: String,
)

class StickerPack(
    /** Identificador con el que WhatsApp reconoce el pack. También es el nombre de su carpeta. */
    val id: String,
    val name: String,
    val animated: Boolean,
    val stickers: List<Sticker>,
) {
    val trayIconFileName: String get() = TRAY_ICON_FILE
}

const val TRAY_ICON_FILE = "tray.png"
const val MIN_STICKERS = 3
const val MAX_STICKERS = 30

/**
 * Guarda los packs en disco. Cada pack es una carpeta dentro de [root] con sus stickers, el icono y
 * un pack.json que lo describe. No guarda nada en memoria, así que la app y el ContentProvider
 * pueden usar cada uno el suyo.
 */
class PackStore(private val root: File) {

    fun list(): List<StickerPack> =
        (root.listFiles() ?: emptyArray())
            .filter { it.isDirectory && !it.name.startsWith(TEMP_PREFIX) }
            .mapNotNull { read(it) }
            .sortedByDescending { it.id }

    fun find(id: String): StickerPack? = list().firstOrNull { it.id == id }

    /**
     * El archivo [fileName] del pack [packId], o null si el pack no tiene ese archivo. Solo
     * devuelve archivos que el pack declara, para que nadie pueda pedir otra ruta del disco.
     */
    fun file(packId: String, fileName: String): File? {
        val pack = find(packId) ?: return null
        val known = fileName == pack.trayIconFileName || pack.stickers.any { it.fileName == fileName }
        return if (known) File(File(root, pack.id), fileName) else null
    }

    /** El icono de un pack de la lista. */
    fun trayIconFile(pack: StickerPack) = File(File(root, pack.id), TRAY_ICON_FILE)

    /**
     * Crea un pack. [stickers] lleva el nombre de cada emote con su sticker ya convertido. Se
     * escribe en una carpeta temporal y se renombra al final, para que WhatsApp nunca vea un pack
     * a medias.
     */
    fun create(name: String, animated: Boolean, stickers: List<Pair<String, ByteArray>>, trayIcon: ByteArray): StickerPack {
        // El identificador es la hora, así que los packs se ordenan por fecha de creación.
        val id = "pack_" + System.currentTimeMillis()
        val pack = StickerPack(
            id = id,
            name = name,
            animated = animated,
            stickers = stickers.mapIndexed { index, (emoteName, _) ->
                Sticker("%02d.webp".format(Locale.ROOT, index + 1), emoteName)
            },
        )
        val temp = File(root, TEMP_PREFIX + id)
        try {
            if (!temp.mkdirs()) throw IOException("No se pudo crear la carpeta del pack")
            for ((sticker, content) in pack.stickers.zip(stickers)) {
                File(temp, sticker.fileName).writeBytes(content.second)
            }
            File(temp, TRAY_ICON_FILE).writeBytes(trayIcon)
            File(temp, DESCRIPTION_FILE).writeText(toJson(pack).toString())
            if (!temp.renameTo(File(root, id))) throw IOException("No se pudo guardar el pack")
        } finally {
            temp.deleteRecursively()
        }
        return pack
    }

    /** Borra un pack. Devuelve false si no se pudo, y entonces el pack sigue entero. */
    fun delete(id: String): Boolean {
        // Solo se borra si es un pack de la lista, nunca una ruta cualquiera.
        val pack = find(id) ?: return true
        // Primero se renombra, para que desaparezca de golpe y WhatsApp no vea un pack al que le
        // faltan archivos. Si el borrado se interrumpe, lo que queda es una carpeta temporal.
        val doomed = File(root, TEMP_PREFIX + "borrado_" + pack.id)
        if (!File(root, pack.id).renameTo(doomed)) return false
        doomed.deleteRecursively()
        return true
    }

    /** Borra las carpetas temporales que dejó una creación o un borrado interrumpidos, por ejemplo al cerrarse la app. */
    fun deleteLeftovers() {
        root.listFiles()?.filter { it.name.startsWith(TEMP_PREFIX) }?.forEach { it.deleteRecursively() }
    }

    private fun read(folder: File): StickerPack? = try {
        val json = JSONObject(File(folder, DESCRIPTION_FILE).readText())
        val stickers = json.getJSONArray("stickers")
        StickerPack(
            id = folder.name,
            name = json.getString("name"),
            animated = json.getBoolean("animated"),
            stickers = (0 until stickers.length()).map {
                val sticker = stickers.getJSONObject(it)
                Sticker(sticker.getString("file"), sticker.getString("emote"))
            },
        )
    } catch (e: Exception) {
        // Una carpeta sin descripción o con una descripción rota no es un pack.
        null
    }

    private fun toJson(pack: StickerPack) = JSONObject()
        .put("name", pack.name)
        .put("animated", pack.animated)
        .put("stickers", JSONArray(pack.stickers.map { JSONObject().put("file", it.fileName).put("emote", it.emoteName) }))

    private companion object {
        const val DESCRIPTION_FILE = "pack.json"
        const val TEMP_PREFIX = "tmp_"
    }
}
