package io.github.mateozariquiey.seventv2w

import io.github.mateozariquiey.seventv2w.webp.AnimatedWebpWriter
import io.github.mateozariquiey.seventv2w.webp.WebpFormatException
import io.github.mateozariquiey.seventv2w.webp.readWebpAnimation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** Las imágenes de prueba las genera tools/fixtures.py, que explica lo que lleva cada fotograma. */
class WebpTest {
    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()

    @Test
    fun `lee el lienzo y los fotogramas de una animación`() {
        val animation = readWebpAnimation(resource("animation.webp"))!!

        assertEquals(64, animation.width)
        assertEquals(48, animation.height)
        assertEquals(listOf(40, 5, 60, 80), animation.frames.map { it.durationMs })
        assertEquals(listOf(0 to 0, 8 to 8, 32 to 8, 0 to 32), animation.frames.map { it.x to it.y })
        assertEquals(listOf(64 to 48, 16 to 16, 16 to 16, 16 to 16), animation.frames.map { it.width to it.height })
        assertEquals(listOf(true, true, false, true), animation.frames.map { it.blend })
        assertEquals(listOf(false, false, true, false), animation.frames.map { it.disposeToBackground })
    }

    @Test
    fun `cada fotograma sale como un WebP fijo`() {
        val frames = readWebpAnimation(resource("animation.webp"))!!.frames

        for (frame in frames) {
            assertEquals("RIFF", String(frame.image, 0, 4))
            // El tamaño que declara la cabecera es el del archivo menos sus 8 primeros bytes.
            assertEquals(frame.image.size - 8, littleEndian(frame.image, 4))
            assertNull("un fotograma suelto no es una animación", readWebpAnimation(frame.image))
        }
        // Sin pérdida va un solo trozo. Con pérdida y transparencia hace falta la cabecera extendida.
        assertEquals("VP8L", String(frames[0].image, 12, 4))
        assertEquals("VP8X", String(frames[3].image, 12, 4))
    }

    @Test
    fun `una imagen fija no es una animación`() {
        assertNull(readWebpAnimation(resource("static.webp")))
    }

    @Test
    fun `rechaza lo que no es WebP`() {
        assertThrows(WebpFormatException::class.java) { readWebpAnimation("esto no es una imagen".toByteArray()) }
        assertThrows(WebpFormatException::class.java) { readWebpAnimation(ByteArray(0)) }
    }

    @Test
    fun `rechaza un fotograma que se sale del lienzo`() {
        val file = resource("animation.webp")
        // El ancho del lienzo (menos uno) va en el byte 24. Con 16 px, el primer fotograma, de 64, no cabe.
        file[24] = 15

        assertThrows(WebpFormatException::class.java) { readWebpAnimation(file) }
    }

    @Test
    fun `un archivo cortado se lee hasta donde llega`() {
        val file = resource("animation.webp")
        val animation = readWebpAnimation(file.copyOf(file.size - 10))!!

        assertEquals(3, animation.frames.size)
    }

    @Test
    fun `lo que escribe se vuelve a leer igual`() {
        // Los tres fotogramas de 16×16 de la animación de prueba, sobre un lienzo de ese tamaño.
        val stills = readWebpAnimation(resource("animation.webp"))!!.frames.drop(1).map { it.image }
        val writer = AnimatedWebpWriter(16, 16)
        stills.forEachIndexed { index, still -> writer.addFrame(still, 100 + index) }

        val file = writer.toByteArray()
        val animation = readWebpAnimation(file)!!

        assertEquals("el tamaño anunciado es el del archivo", file.size, writer.size)
        assertEquals(file.size - 8, littleEndian(file, 4))
        assertEquals(16, animation.width)
        assertEquals(16, animation.height)
        assertEquals(3, writer.frameCount)
        assertEquals(listOf(100, 101, 102), animation.frames.map { it.durationMs })
        // Cada fotograma ocupa el lienzo entero y sustituye al anterior.
        assertEquals(listOf(false, false, false), animation.frames.map { it.blend })
        assertEquals(listOf(0 to 0), animation.frames.map { it.x to it.y }.distinct())
        assertEquals(listOf(16 to 16), animation.frames.map { it.width to it.height }.distinct())
        // La imagen de cada fotograma es la misma que se le dio.
        animation.frames.zip(stills).forEach { (frame, still) -> assertEquals(still.toList(), frame.image.toList()) }
    }

    private fun littleEndian(bytes: ByteArray, position: Int) =
        (0..3).sumOf { (bytes[position + it].toInt() and 0xFF) shl (8 * it) }
}
