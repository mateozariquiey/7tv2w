package io.github.mateozariquiey.seventv2w.sticker

// Las cuentas para que un sticker animado quepa en el límite de WhatsApp. Aquí no hay nada de
// Android, solo números, para poder probarlo en el ordenador.

const val STICKER_SIZE = 512
const val STATIC_MAX_BYTES = 100 * 1024
const val ANIMATED_MAX_BYTES = 500 * 1024
const val ANIMATED_MAX_DURATION_MS = 10_000

/** Calidades de compresión que se prueban, de mejor a peor. */
val QUALITIES = listOf(80, 55, 30)

/** Un intento: quedarse con uno de cada [step] fotogramas, comprimidos con calidad [quality]. */
data class Plan(val step: Int, val quality: Int)

/**
 * Los intentos, del que mejor se ve al que peor. Primero se baja la calidad con todos los
 * fotogramas, porque a tamaño de sticker se nota menos que una animación a saltos, y después se
 * van quitando fotogramas.
 */
val PLANS = listOf(
    Plan(1, 80), Plan(1, 55), Plan(1, 30),
    Plan(2, 55), Plan(2, 30),
    Plan(3, 55), Plan(3, 30),
    Plan(4, 55), Plan(4, 30),
    Plan(5, 30), Plan(6, 30), Plan(8, 30), Plan(12, 30),
)

/** Un fotograma del sticker: cuál del emote original se usa y cuánto dura. */
data class OutputFrame(val sourceIndex: Int, val durationMs: Int)

/**
 * Duración de cada fotograma como la enseña un navegador: las de 10 ms o menos se muestran a
 * 100 ms. Así el sticker va a la velocidad a la que se ve el emote en la web de 7TV, y de paso
 * ninguno baja del mínimo de WhatsApp.
 */
fun displayDurations(durations: List<Int>): List<Int> = durations.map { if (it <= 10) 100 else it }

/** Cuántos fotogramas caben, desde el principio, en la duración máxima de WhatsApp. */
fun framesWithinMaxDuration(durations: List<Int>): Int {
    var total = 0
    for ((index, duration) in durations.withIndex()) {
        total += duration
        if (total > ANIMATED_MAX_DURATION_MS) return index
    }
    return durations.size
}

/**
 * Se queda con uno de cada [step] fotogramas. Cada uno dura lo que duraban él y los que se saltan
 * detrás, para que la animación entera dure lo mismo.
 */
fun thinFrames(durations: List<Int>, step: Int): List<OutputFrame> =
    durations.indices.step(step).map { index ->
        val end = minOf(index + step, durations.size)
        OutputFrame(index, durations.subList(index, end).sum())
    }

/**
 * Elige el siguiente intento que probar: el primero que, según la estimación, cabe en [maxBytes].
 * [bytesPerFrame] es lo que ocupa de media un fotograma con cada calidad, y [tried] son las
 * posiciones en [PLANS] de los intentos que ya se han probado y no cabían. Devuelve la posición
 * del elegido, o null si ya no queda ninguno por probar.
 *
 * La estimación sale de una muestra y puede equivocarse, así que cuando dice que no cabe ninguno
 * no se rinde: devuelve el siguiente intento de la calidad más baja que no se haya probado, para
 * probarlo de verdad. Los de más calidad se saltan, porque con los mismos fotogramas ocupan más.
 * Así un emote solo se da por imposible después de haber probado todos los recortes.
 */
fun choosePlan(
    frameCount: Int,
    bytesPerFrame: Map<Int, Double>,
    maxBytes: Int,
    tried: Set<Int> = emptySet(),
): Int? {
    // WhatsApp no acepta como animado un sticker de un solo fotograma.
    val pending = PLANS.indices.filter { it !in tried && outputFrameCount(frameCount, PLANS[it].step) >= 2 }
    return pending.firstOrNull {
        outputFrameCount(frameCount, PLANS[it].step) * bytesPerFrame.getValue(PLANS[it].quality) <= maxBytes
    } ?: pending.firstOrNull { PLANS[it].quality == QUALITIES.last() }
}

/** Cuántos fotogramas quedan al quedarse con uno de cada [step]. */
private fun outputFrameCount(frameCount: Int, step: Int) = (frameCount + step - 1) / step
