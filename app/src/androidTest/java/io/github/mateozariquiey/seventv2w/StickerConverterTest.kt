package io.github.mateozariquiey.seventv2w

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.mateozariquiey.seventv2w.sticker.ANIMATED_MAX_BYTES
import io.github.mateozariquiey.seventv2w.sticker.STATIC_MAX_BYTES
import io.github.mateozariquiey.seventv2w.sticker.StickerConverter
import io.github.mateozariquiey.seventv2w.sticker.StickerException
import io.github.mateozariquiey.seventv2w.webp.AnimatedWebpWriter
import io.github.mateozariquiey.seventv2w.webp.readWebpAnimation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import kotlin.random.Random

/**
 * Comprueba los stickers con las reglas de WhatsApp, usando el codificador WebP de Android. Las
 * imágenes de prueba las genera tools/fixtures.py, que explica lo que lleva cada fotograma.
 */
@RunWith(AndroidJUnit4::class)
class StickerConverterTest {
    private fun resource(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()

    private fun decode(image: ByteArray): Bitmap = BitmapFactory.decodeByteArray(image, 0, image.size)!!

    @Test
    fun unEmoteFijoSaleComoStickerEstatico() {
        val sticker = StickerConverter.convertStatic(resource("static.webp"))

        assertTrue(sticker.size <= STATIC_MAX_BYTES)
        assertNull("un sticker estático no puede llevar animación", readWebpAnimation(sticker))
        val bitmap = decode(sticker)
        assertEquals(512, bitmap.width)
        assertEquals(512, bitmap.height)
        // El emote es verde, va centrado y deja el borde transparente.
        assertColor(Color.rgb(0, 200, 0), bitmap.getPixel(256, 256))
        assertEquals(0, Color.alpha(bitmap.getPixel(0, 0)))
        assertEquals(0, Color.alpha(bitmap.getPixel(256, 8)))
    }

    @Test
    fun deUnEmoteAnimadoSaleElPrimerFotogramaComoEstatico() {
        val bitmap = decode(StickerConverter.convertStatic(resource("animation.webp")))

        // El primer fotograma es la banda azul de arriba.
        assertColor(Color.BLUE, bitmap.getPixel(stickerX(32), stickerY(8)))
        assertEquals(0, Color.alpha(bitmap.getPixel(stickerX(32), stickerY(40))))
    }

    @Test
    fun unEmoteFijoEnUnPackAnimadoEsUnaAnimacionQuieta() {
        val sticker = StickerConverter.convertStaticAsAnimated(resource("static.webp"))

        // Las reglas de un pack animado: más de un fotograma, al menos 8 ms cada uno, 10 s en total.
        assertTrue(sticker.size <= ANIMATED_MAX_BYTES)
        val animation = readWebpAnimation(sticker)!!
        assertEquals(512 to 512, animation.width to animation.height)
        assertEquals(2, animation.frames.size)
        assertTrue(animation.frames.all { it.durationMs >= 8 })
        assertTrue(animation.frames.sumOf { it.durationMs } <= 10_000)
        for (frame in animation.frames) {
            val bitmap = decode(frame.image)
            assertColor(Color.rgb(0, 200, 0), bitmap.getPixel(256, 256))
            assertEquals(0, Color.alpha(bitmap.getPixel(0, 0)))
        }
    }

    @Test
    fun laAnimacionSeComponeComoLaVeUnNavegador() = runBlocking {
        val sticker = StickerConverter.convertAnimated(resource("animation.webp"))

        assertTrue(sticker.size <= ANIMATED_MAX_BYTES)
        val animation = readWebpAnimation(sticker)!!
        assertEquals(512, animation.width)
        assertEquals(512, animation.height)
        // La duración de 5 ms se muestra a 100, como en un navegador.
        assertEquals(listOf(40, 100, 60, 80), animation.frames.map { it.durationMs })
        val frames = animation.frames.map {
            assertEquals(512 to 512, it.width to it.height)
            decode(it.image)
        }

        // Los puntos van en coordenadas del emote (64×48). Los valores esperados son los que da
        // libwebp al componer la misma animación.
        fun colorAt(frame: Int, x: Int, y: Int) = frames[frame].getPixel(stickerX(x), stickerY(y))
        // F0: solo la banda azul.
        assertColor(Color.BLUE, colorAt(0, 10, 10))
        assertTransparent(colorAt(0, 20, 20))
        // F1: con mezcla, el rojo tapa el azul y la mitad transparente lo deja ver.
        assertColor(Color.RED, colorAt(1, 10, 10))
        assertColor(Color.BLUE, colorAt(1, 20, 10))
        // F2: sin mezcla, la mitad transparente borra el azul que había debajo.
        assertColor(Color.RED, colorAt(2, 34, 10))
        assertTransparent(colorAt(2, 44, 10))
        assertColor(Color.RED, colorAt(2, 10, 10))
        // F3: la zona de F2 se ha borrado entera antes de pintar, y lo demás sigue.
        assertTransparent(colorAt(3, 34, 10))
        assertTransparent(colorAt(3, 44, 10))
        assertColor(Color.RED, colorAt(3, 2, 34))
        assertColor(Color.RED, colorAt(3, 10, 10))
        assertColor(Color.BLUE, colorAt(3, 60, 10))
        assertTransparent(colorAt(3, 12, 40))
    }

    @Test
    fun unaAnimacionPesadaSeRecortaHastaQueCabe() = runBlocking {
        // Ruido en bloques gordos, que se comprime mal: con todos los fotogramas no cabe.
        val source = animation(frames = 80, durationMs = 50) { noise(24, Random(it)) }

        val sticker = StickerConverter.convertAnimated(source)

        assertTrue("ocupa ${sticker.size}", sticker.size <= ANIMATED_MAX_BYTES)
        val durations = readWebpAnimation(sticker)!!.frames.map { it.durationMs }
        assertTrue("se han quitado fotogramas: quedan ${durations.size}", durations.size in 2..79)
        assertEquals("dura lo mismo que el original", 80 * 50, durations.sum())
    }

    @Test
    fun siLaMuestraEsMasPesadaQueElRestoNoSeRinde() = runBlocking {
        // Solo son ruido los seis fotogramas que se miden para estimar (uno de cada 20). El resto
        // es un color liso, que no ocupa casi nada, así que la estimación se pasa muchísimo.
        val source = animation(frames = 120, durationMs = 50) {
            if (it % 20 == 0) noise(128, Random(it)) else solid(128, Color.rgb(it, 100, 200))
        }

        val sticker = StickerConverter.convertAnimated(source)

        assertTrue("ocupa ${sticker.size}", sticker.size <= ANIMATED_MAX_BYTES)
        assertEquals(120 * 50, readWebpAnimation(sticker)!!.frames.sumOf { it.durationMs })
    }

    @Test
    fun unaAnimacionQueNoCabeDeNingunaFormaDaError() {
        // Diez segundos de ruido fino: ni con un fotograma de cada doce baja de 500 KB.
        val source = animation(frames = 200, durationMs = 50) { noise(128, Random(it)) }

        assertThrows(StickerException::class.java) { runBlocking { StickerConverter.convertAnimated(source) } }
    }

    @Test
    fun unaAnimacionLargaSeCortaEnDiezSegundos() = runBlocking {
        val source = animation(frames = 30, durationMs = 500) { solid(32, Color.rgb(it * 8, 100, 200)) }

        val durations = readWebpAnimation(StickerConverter.convertAnimated(source))!!.frames.map { it.durationMs }

        assertEquals(10_000, durations.sum())
        assertEquals(20, durations.size)
    }

    @Test
    fun loQueNoSePuedeConvertirDaUnErrorConMotivo() {
        // Una imagen fija no vale como animado, y un solo fotograma de más de 10 s tampoco.
        assertThrows(StickerException::class.java) {
            runBlocking { StickerConverter.convertAnimated(resource("static.webp")) }
        }
        assertThrows(StickerException::class.java) {
            runBlocking { StickerConverter.convertAnimated(animation(2, 20_000) { solid(32, Color.RED) }) }
        }
        assertThrows(StickerException::class.java) { StickerConverter.convertStatic("no es una imagen".toByteArray()) }
        // Un archivo que dice medir 5000×5000 se rechaza antes de reservar esa memoria.
        val huge = AnimatedWebpWriter(5000, 5000).apply {
            repeat(2) { addFrame(readWebpAnimation(resource("animation.webp"))!!.frames[1].image, 100) }
        }
        assertThrows(StickerException::class.java) { runBlocking { StickerConverter.convertAnimated(huge.toByteArray()) } }
        // Lo mismo con una imagen fija que de verdad mide más del máximo.
        val wide = ByteArrayOutputStream().also {
            Bitmap.createBitmap(2100, 4, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, it)
        }
        assertThrows(StickerException::class.java) { StickerConverter.convertStatic(wide.toByteArray()) }
        assertThrows(StickerException::class.java) { StickerConverter.trayIcon(wide.toByteArray()) }
    }

    @Test
    fun elIconoDelPackEsUnPngDe96() {
        val icon = StickerConverter.trayIcon(resource("animation.webp"))

        assertTrue(icon.size <= 50 * 1024)
        assertEquals("PNG", String(icon, 1, 3))
        val bitmap = decode(icon)
        assertEquals(96 to 96, bitmap.width to bitmap.height)
    }

    // El emote de prueba mide 64×48. En el sticker ocupa 480×360 (escala 7,5), centrado: empieza
    // en x = 16 e y = 76. Se mira el centro del píxel original para no caer en un borde.
    private fun stickerX(x: Int) = (16 + (x + 0.5) * 7.5).toInt()
    private fun stickerY(y: Int) = (76 + (y + 0.5) * 7.5).toInt()

    /** Con pérdida, los colores no salen exactos: se acepta un margen. */
    private fun assertColor(expected: Int, actual: Int) {
        val close = Color.alpha(actual) > 230 &&
            kotlin.math.abs(Color.red(expected) - Color.red(actual)) < 40 &&
            kotlin.math.abs(Color.green(expected) - Color.green(actual)) < 40 &&
            kotlin.math.abs(Color.blue(expected) - Color.blue(actual)) < 40
        assertTrue("esperaba ${Integer.toHexString(expected)} y es ${Integer.toHexString(actual)}", close)
    }

    private fun assertTransparent(actual: Int) =
        assertTrue("esperaba transparente y es ${Integer.toHexString(actual)}", Color.alpha(actual) < 25)

    /** Monta un WebP animado de prueba con el escritor de la propia app. */
    private fun animation(frames: Int, durationMs: Int, frame: (Int) -> Bitmap): ByteArray {
        val first = frame(0)
        val writer = AnimatedWebpWriter(first.width, first.height)
        repeat(frames) { index ->
            val out = ByteArrayOutputStream()
            frame(index).compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, out)
            writer.addFrame(out.toByteArray(), durationMs)
        }
        return writer.toByteArray()
    }

        private fun solid(size: Int, color: Int) =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun noise(size: Int, random: Random) =
        Bitmap.createBitmap(IntArray(size * size) { random.nextInt() or 0xFF000000.toInt() }, size, size, Bitmap.Config.ARGB_8888)
}
