package io.github.mateozariquiey.seventv2w.sticker

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import io.github.mateozariquiey.seventv2w.webp.AnimatedWebpWriter
import io.github.mateozariquiey.seventv2w.webp.WebpAnimation
import io.github.mateozariquiey.seventv2w.webp.readWebpAnimation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Por qué un emote se queda fuera del pack. La interfaz lo convierte en texto en el idioma del teléfono. */
enum class FailureReason {
    DOWNLOAD_FAILED,
    DOWNLOAD_HTTP_ERROR,
    DOWNLOAD_TOO_BIG,
    UNREADABLE_IMAGE,
    IMAGE_TOO_LARGE,
    NOT_ANIMATED,
    ANIMATION_TOO_LONG,
    STATIC_TOO_HEAVY,
    ANIMATED_TOO_HEAVY,
    UNKNOWN,
}

/**
 * El emote no se puede convertir en sticker, por [reason]. [detail] es un dato técnico sin traducir
 * que acompaña a algunos motivos, como el código HTTP de una descarga fallida.
 */
class StickerException(val reason: FailureReason, val detail: String? = null) :
    Exception(listOfNotNull(reason.name, detail).joinToString(": "))

/** Convierte la imagen de un emote (un WebP de 7TV) en un sticker con el formato de WhatsApp. */
object StickerConverter {
    /** Borde transparente que WhatsApp recomienda dejar alrededor del dibujo. */
    private const val MARGIN = 16
    private const val TRAY_ICON_SIZE = 96

    /** Cuánto dura cada uno de los dos fotogramas iguales de un estático metido en un pack animado. */
    private const val STILL_FRAME_MS = 1000

    /** Cuántos fotogramas se comprimen de prueba para estimar lo que ocupará la animación. */
    private const val SAMPLE_FRAMES = 6

    /** La estimación apunta un poco por debajo del límite, porque sale de una muestra. */
    private const val ESTIMATE_MARGIN = 0.95

    /** Sticker estático: el emote (o su primer fotograma) centrado en 512×512. */
    fun convertStatic(source: ByteArray): ByteArray {
        val sticker = Bitmap.createBitmap(STICKER_SIZE, STICKER_SIZE, Bitmap.Config.ARGB_8888)
        drawCentered(decode(source), sticker, MARGIN)
        for (quality in listOf(95, 80, 65, 50, 35, 20)) {
            val bytes = compress(sticker, quality)
            if (bytes.size <= STATIC_MAX_BYTES) return bytes
        }
        throw StickerException(FailureReason.STATIC_TOO_HEAVY)
    }

    /**
     * Sticker animado que se ve quieto, para meter un emote estático en un pack de animados.
     * WhatsApp pide que en un pack animado todos los stickers tengan más de un fotograma, así que
     * es el sticker estático repetido en dos. Ocupa como mucho 2 × 100 KB, lejos de los 500 KB.
     */
    fun convertStaticAsAnimated(source: ByteArray): ByteArray {
        val still = convertStatic(source)
        val writer = AnimatedWebpWriter(STICKER_SIZE, STICKER_SIZE)
        repeat(2) { writer.addFrame(still, STILL_FRAME_MS) }
        return writer.toByteArray()
    }

    /** Icono del pack: una imagen PNG de 96×96 con el primer fotograma del emote. */
    fun trayIcon(source: ByteArray): ByteArray {
        val icon = Bitmap.createBitmap(TRAY_ICON_SIZE, TRAY_ICON_SIZE, Bitmap.Config.ARGB_8888)
        drawCentered(decode(source), icon, margin = 0)
        val out = ByteArrayOutputStream()
        icon.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    /**
     * Sticker animado. Recorre la animación dos veces: una para estimar cuánto ocupa un fotograma
     * con cada calidad, y otra para escribirla con el mejor intento que quepa. Si la estimación se
     * queda corta, lo corrige y prueba con el siguiente intento.
     */
    suspend fun convertAnimated(source: ByteArray): ByteArray {
        val animation = readWebpAnimation(source) ?: throw StickerException(FailureReason.NOT_ANIMATED)
        if (animation.width > MAX_SOURCE_SIDE || animation.height > MAX_SOURCE_SIDE) {
            throw StickerException(FailureReason.IMAGE_TOO_LARGE)
        }
        val allDurations = displayDurations(animation.frames.map { it.durationMs })
        val durations = allDurations.take(framesWithinMaxDuration(allDurations))
        if (durations.size < 2) throw StickerException(FailureReason.ANIMATION_TOO_LONG)

        val sticker = Bitmap.createBitmap(STICKER_SIZE, STICKER_SIZE, Bitmap.Config.ARGB_8888)
        var bytesPerFrame = estimateBytesPerFrame(animation, durations.size, sticker)

        val estimateLimit = (ANIMATED_MAX_BYTES * ESTIMATE_MARGIN).toInt()
        val tried = mutableSetOf<Int>()
        var planIndex = choosePlan(durations.size, bytesPerFrame, estimateLimit)
        while (planIndex != null) {
            tried += planIndex
            val plan = PLANS[planIndex]
            val outputFrames = thinFrames(durations, plan.step)
            val outputDurations = outputFrames.associate { it.sourceIndex to it.durationMs }
            val writer = AnimatedWebpWriter(STICKER_SIZE, STICKER_SIZE)
            val compositor = FrameCompositor(animation)
            for (index in durations.indices) {
                currentCoroutineContext().ensureActive()
                compositor.drawNext()
                val duration = outputDurations[index] ?: continue
                drawCentered(compositor.bitmap, sticker, MARGIN)
                writer.addFrame(compress(sticker, plan.quality), duration)
                // Si ya se ha pasado, no tiene sentido comprimir el resto.
                if (writer.size > ANIMATED_MAX_BYTES) break
            }
            if (writer.size <= ANIMATED_MAX_BYTES) return writer.toByteArray()

            // La estimación se quedó corta. Se corrige con lo que ha ocupado de verdad cada
            // fotograma escrito y se busca el siguiente intento.
            val realBytesPerFrame = writer.size.toDouble() / writer.frameCount
            val correction = realBytesPerFrame / bytesPerFrame.getValue(plan.quality)
            bytesPerFrame = bytesPerFrame.mapValues { it.value * max(correction, 1.0) }
            planIndex = choosePlan(durations.size, bytesPerFrame, estimateLimit, tried)
        }
        throw StickerException(FailureReason.ANIMATED_TOO_HEAVY)
    }

    /** Comprime unos pocos fotogramas repartidos por la animación con cada calidad y hace la media. */
    private suspend fun estimateBytesPerFrame(
        animation: WebpAnimation,
        frameCount: Int,
        sticker: Bitmap,
    ): Map<Int, Double> {
        val samples = min(SAMPLE_FRAMES, frameCount)
        val sampleIndices = (0 until samples).map { it * frameCount / samples }.toSet()
        val totals = QUALITIES.associateWith { 0L }.toMutableMap()
        val compositor = FrameCompositor(animation)
        for (index in 0 until frameCount) {
            currentCoroutineContext().ensureActive()
            compositor.drawNext()
            if (index !in sampleIndices) continue
            drawCentered(compositor.bitmap, sticker, MARGIN)
            val writer = AnimatedWebpWriter(STICKER_SIZE, STICKER_SIZE)
            for (quality in QUALITIES) {
                // Se mide a través del escritor para contar lo mismo que ocupará en el archivo.
                val before = writer.size
                writer.addFrame(compress(sticker, quality), 100)
                totals[quality] = totals.getValue(quality) + (writer.size - before)
            }
        }
        return totals.mapValues { it.value.toDouble() / sampleIndices.size }
    }

    /** Dibuja [source] en [target] lo más grande posible sin deformarlo, centrado y con borde. */
    private fun drawCentered(source: Bitmap, target: Bitmap, margin: Int) {
        val available = target.width - 2 * margin
        val scale = min(available.toFloat() / source.width, available.toFloat() / source.height)
        val width = max(1, (source.width * scale).roundToInt())
        val height = max(1, (source.height * scale).roundToInt())
        val left = (target.width - width) / 2
        val top = (target.height - height) / 2
        target.eraseColor(Color.TRANSPARENT)
        Canvas(target).drawBitmap(source, null, Rect(left, top, left + width, top + height), SMOOTH)
    }

    private fun compress(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, out)
        return out.toByteArray()
    }

    private val SMOOTH = Paint(Paint.FILTER_BITMAP_FLAG)
}

/**
 * Los emotes de 7TV miden como mucho 128 px de alto. Una imagen que diga medir miles de píxeles
 * agotaría la memoria al abrirla, y eso cerraría la app en vez de dejar fuera ese emote.
 */
private const val MAX_SOURCE_SIDE = 2048

private fun decode(image: ByteArray): Bitmap {
    // Primero se leen solo las medidas, que no reserva memoria para los píxeles.
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(image, 0, image.size, bounds)
    if (bounds.outWidth > MAX_SOURCE_SIDE || bounds.outHeight > MAX_SOURCE_SIDE) {
        throw StickerException(FailureReason.IMAGE_TOO_LARGE)
    }
    return BitmapFactory.decodeByteArray(image, 0, image.size) ?: throw StickerException(FailureReason.UNREADABLE_IMAGE)
}

/**
 * Reconstruye los fotogramas de una animación tal como se ven. En el archivo, cada fotograma puede
 * ser solo el trozo que cambia respecto al anterior, así que hay que ir pintándolos en orden sobre
 * un lienzo. Después de cada [drawNext], [bitmap] tiene el fotograma completo.
 */
private class FrameCompositor(private val animation: WebpAnimation) {
    val bitmap: Bitmap = Bitmap.createBitmap(animation.width, animation.height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private val clear = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private var nextIndex = 0
    private var previousToClear: Rect? = null

    fun drawNext() {
        val frame = animation.frames[nextIndex++]
        val area = Rect(frame.x, frame.y, frame.x + frame.width, frame.y + frame.height)
        // El fotograma anterior pidió que se borrase su zona antes de pintar este.
        previousToClear?.let { canvas.drawRect(it, clear) }
        // Sin mezcla, el fotograma sustituye a lo que hubiera, también donde es transparente.
        if (!frame.blend) canvas.drawRect(area, clear)
        val image = decode(frame.image)
        canvas.drawBitmap(image, null, area, null)
        image.recycle()
        previousToClear = if (frame.disposeToBackground) area else null
    }
}
