package io.github.mateozariquiey.seventv2w.webp

import java.io.ByteArrayOutputStream
import java.io.IOException

// Un archivo WebP es un contenedor RIFF: una cabecera («RIFF», tamaño, «WEBP») y después una lista
// de trozos (chunks). Cada trozo lleva una etiqueta de 4 letras, el tamaño de sus datos y los datos,
// con un byte de relleno si el tamaño es impar. Los números van en little-endian.
//
// Una imagen fija lleva un trozo «VP8 » (con pérdida) o «VP8L» (sin pérdida), y si tiene
// transparencia con pérdida, un «ALPH» delante. Una animación lleva «VP8X» (tamaño del lienzo),
// «ANIM» (ajustes del bucle) y un «ANMF» por fotograma, que dentro guarda la posición, la duración y
// los mismos trozos de una imagen fija.
//
// Android no da acceso a los fotogramas de una animación, pero sí sabe leer y escribir imágenes
// fijas. Este archivo hace el resto: separar una animación en imágenes fijas y juntar imágenes fijas
// en una animación.

class WebpFormatException(message: String) : IOException(message)

/** Un fotograma de una animación, tal como viene en el archivo. */
class WebpFrame(
    /** Posición del fotograma dentro del lienzo. */
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val durationMs: Int,
    /** Si se pinta mezclándolo con lo que ya había (true) o sustituyéndolo (false). */
    val blend: Boolean,
    /** Si después de mostrarlo hay que borrar su rectángulo antes de pintar el siguiente. */
    val disposeToBackground: Boolean,
    /** El fotograma como un WebP fijo completo, que BitmapFactory sabe decodificar. */
    val image: ByteArray,
)

class WebpAnimation(val width: Int, val height: Int, val frames: List<WebpFrame>)

private class Chunk(val tag: String, val start: Int, val size: Int)

private const val VP8X_FLAG_ALPHA = 0x10
private const val VP8X_FLAG_ANIMATION = 0x02
private const val ANMF_HEADER_SIZE = 16

/** Lee los fotogramas de un WebP animado. Devuelve null si el archivo es una imagen fija. */
fun readWebpAnimation(file: ByteArray): WebpAnimation? {
    if (file.size < 12 || tagAt(file, 0) != "RIFF" || tagAt(file, 8) != "WEBP") {
        throw WebpFormatException("No es un archivo WebP")
    }
    val chunks = readChunks(file, 12, file.size)
    val frameChunks = chunks.filter { it.tag == "ANMF" }
    if (frameChunks.isEmpty()) return null

    val header = chunks.firstOrNull { it.tag == "VP8X" } ?: throw WebpFormatException("Animación sin VP8X")
    if (header.size < 10) throw WebpFormatException("VP8X incompleto")
    val width = u24(file, header.start + 4) + 1
    val height = u24(file, header.start + 7) + 1
    val frames = frameChunks.map { readFrame(file, it) }
    if (frames.any { it.x + it.width > width || it.y + it.height > height }) {
        throw WebpFormatException("Fotograma fuera del lienzo")
    }
    return WebpAnimation(width, height, frames)
}

private fun readFrame(file: ByteArray, chunk: Chunk): WebpFrame {
    if (chunk.size < ANMF_HEADER_SIZE) throw WebpFormatException("Fotograma incompleto")
    val p = chunk.start
    val width = u24(file, p + 6) + 1
    val height = u24(file, p + 9) + 1
    val flags = file[p + 15].toInt()
    val imageChunks = readChunks(file, p + ANMF_HEADER_SIZE, p + chunk.size)
        .filter { it.tag == "ALPH" || it.tag == "VP8 " || it.tag == "VP8L" }
    if (imageChunks.none { it.tag != "ALPH" }) throw WebpFormatException("Fotograma sin imagen")
    return WebpFrame(
        // La posición se guarda dividida entre dos.
        x = u24(file, p) * 2,
        y = u24(file, p + 3) * 2,
        width = width,
        height = height,
        durationMs = u24(file, p + 12),
        blend = (flags and 0x02) == 0,
        disposeToBackground = (flags and 0x01) != 0,
        image = stillImage(file, imageChunks, width, height),
    )
}

/** Envuelve los trozos de imagen de un fotograma en un archivo WebP fijo. */
private fun stillImage(file: ByteArray, imageChunks: List<Chunk>, width: Int, height: Int): ByteArray {
    val body = ByteArrayOutputStream()
    if (imageChunks.any { it.tag == "ALPH" }) {
        // Con transparencia aparte hace falta la cabecera extendida, que dice que la hay.
        body.writeChunk("VP8X", byteArrayOf(VP8X_FLAG_ALPHA.toByte(), 0, 0, 0) + u24Bytes(width - 1) + u24Bytes(height - 1))
    }
    for (chunk in imageChunks) body.writeChunk(chunk.tag, file, chunk.start, chunk.size)
    return riffFile(body)
}

/**
 * Junta imágenes WebP fijas en un WebP animado. Todas tienen que medir lo mismo que el lienzo, y
 * cada una sustituye por completo a la anterior.
 */
class AnimatedWebpWriter(private val width: Int, private val height: Int) {
    private val frames = ByteArrayOutputStream()
    var frameCount = 0
        private set

    /** Bytes que ocupará el archivo con los fotogramas añadidos hasta ahora. */
    val size: Int get() = FIXED_SIZE + frames.size()

    /** Añade un fotograma. [still] es un WebP fijo, como los que escribe Bitmap.compress. */
    fun addFrame(still: ByteArray, durationMs: Int) {
        if (still.size < 12 || tagAt(still, 0) != "RIFF" || tagAt(still, 8) != "WEBP") {
            throw WebpFormatException("El fotograma no es un WebP")
        }
        val imageChunks = readChunks(still, 12, still.size)
            .filter { it.tag == "ALPH" || it.tag == "VP8 " || it.tag == "VP8L" }
        if (imageChunks.none { it.tag != "ALPH" }) throw WebpFormatException("El fotograma no tiene imagen")

        val frame = ByteArrayOutputStream()
        frame.write(u24Bytes(0)) // x
        frame.write(u24Bytes(0)) // y
        frame.write(u24Bytes(width - 1))
        frame.write(u24Bytes(height - 1))
        frame.write(u24Bytes(durationMs))
        frame.write(0x02) // sin mezclar: el fotograma sustituye a lo que hubiera
        for (chunk in imageChunks) frame.writeChunk(chunk.tag, still, chunk.start, chunk.size)
        frames.writeChunk("ANMF", frame.toByteArray())
        frameCount++
    }

    fun toByteArray(): ByteArray {
        val body = ByteArrayOutputStream()
        val flags = VP8X_FLAG_ANIMATION or VP8X_FLAG_ALPHA
        body.writeChunk("VP8X", byteArrayOf(flags.toByte(), 0, 0, 0) + u24Bytes(width - 1) + u24Bytes(height - 1))
        // Color de fondo (4 bytes, transparente) y número de repeticiones (2 bytes, 0 es sin fin).
        body.writeChunk("ANIM", ByteArray(6))
        frames.writeTo(body)
        return riffFile(body)
    }

    private companion object {
        // Cabecera RIFF (12) + VP8X (8 + 10) + ANIM (8 + 6).
        const val FIXED_SIZE = 12 + 18 + 14
    }
}

private fun readChunks(file: ByteArray, from: Int, to: Int): List<Chunk> {
    val chunks = mutableListOf<Chunk>()
    var pos = from
    while (pos + 8 <= to) {
        val size = u32(file, pos + 4)
        // Un archivo cortado a medias se lee hasta donde llega, igual que hacen los navegadores.
        if (size < 0 || size > to - pos - 8) break
        chunks += Chunk(tagAt(file, pos), pos + 8, size)
        pos += 8 + size + size % 2
    }
    return chunks
}

private fun riffFile(body: ByteArrayOutputStream): ByteArray {
    val out = ByteArrayOutputStream(body.size() + 12)
    out.write("RIFF".toByteArray(Charsets.US_ASCII))
    out.write(u32Bytes(body.size() + 4))
    out.write("WEBP".toByteArray(Charsets.US_ASCII))
    body.writeTo(out)
    return out.toByteArray()
}

private fun ByteArrayOutputStream.writeChunk(tag: String, data: ByteArray, start: Int = 0, size: Int = data.size) {
    write(tag.toByteArray(Charsets.US_ASCII))
    write(u32Bytes(size))
    write(data, start, size)
    if (size % 2 == 1) write(0)
}

private fun tagAt(bytes: ByteArray, pos: Int) = String(bytes, pos, 4, Charsets.US_ASCII)

private fun u24(b: ByteArray, pos: Int) =
    (b[pos].toInt() and 0xFF) or ((b[pos + 1].toInt() and 0xFF) shl 8) or ((b[pos + 2].toInt() and 0xFF) shl 16)

private fun u32(b: ByteArray, pos: Int) = u24(b, pos) or ((b[pos + 3].toInt() and 0xFF) shl 24)

private fun u24Bytes(n: Int) = byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte())

private fun u32Bytes(n: Int) = u24Bytes(n) + (n shr 24).toByte()
