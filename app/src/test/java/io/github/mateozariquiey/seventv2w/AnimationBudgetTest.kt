package io.github.mateozariquiey.seventv2w

import io.github.mateozariquiey.seventv2w.sticker.OutputFrame
import io.github.mateozariquiey.seventv2w.sticker.PLANS
import io.github.mateozariquiey.seventv2w.sticker.Plan
import io.github.mateozariquiey.seventv2w.sticker.choosePlan
import io.github.mateozariquiey.seventv2w.sticker.displayDurations
import io.github.mateozariquiey.seventv2w.sticker.framesWithinMaxDuration
import io.github.mateozariquiey.seventv2w.sticker.thinFrames
import org.junit.Assert.assertEquals
import org.junit.Test

class AnimationBudgetTest {
    @Test
    fun `las duraciones demasiado cortas se muestran a 100 ms`() {
        assertEquals(listOf(100, 100, 11, 40), displayDurations(listOf(0, 10, 11, 40)))
    }

    @Test
    fun `corta la animación en los 10 segundos`() {
        assertEquals(3, framesWithinMaxDuration(listOf(40, 40, 40)))
        // 20 fotogramas de 500 ms son 10 segundos justos, y el 21 ya se pasa.
        assertEquals(20, framesWithinMaxDuration(List(30) { 500 }))
        assertEquals(0, framesWithinMaxDuration(listOf(10_001)))
    }

    @Test
    fun `al quitar fotogramas la animación dura lo mismo`() {
        assertEquals(
            listOf(OutputFrame(0, 30), OutputFrame(2, 70), OutputFrame(4, 50)),
            thinFrames(listOf(10, 20, 30, 40, 50), step = 2),
        )
        assertEquals(
            listOf(OutputFrame(0, 10), OutputFrame(1, 20)),
            thinFrames(listOf(10, 20), step = 1),
        )
    }

    @Test
    fun `elige el mejor intento que cabe`() {
        val bytesPerFrame = mapOf(80 to 10_000.0, 55 to 7_000.0, 30 to 5_000.0)

        // 40 fotogramas a calidad 80 son 400 000 bytes: cabe a la primera.
        assertEquals(Plan(1, 80), PLANS[choosePlan(40, bytesPerFrame, 500_000)!!])
        // Con 90 no cabe ni a calidad 55 (630 000), pero sí a 30 (450 000).
        assertEquals(Plan(1, 30), PLANS[choosePlan(90, bytesPerFrame, 500_000)!!])
        // Con 120 hay que quitar fotogramas: 60 a calidad 55 son 420 000.
        assertEquals(Plan(2, 55), PLANS[choosePlan(120, bytesPerFrame, 500_000)!!])
    }

    @Test
    fun `no repite un intento que ya falló`() {
        val bytesPerFrame = mapOf(80 to 10_000.0, 55 to 7_000.0, 30 to 5_000.0)
        val first = choosePlan(40, bytesPerFrame, 500_000)!!

        assertEquals(Plan(1, 55), PLANS[choosePlan(40, bytesPerFrame, 500_000, tried = setOf(first))!!])
    }

    /** Los intentos que se van probando cuando todos fallan y la estimación no cambia. */
    private fun attempts(frameCount: Int, bytesPerFrame: Map<Int, Double>): List<Plan> {
        val tried = linkedSetOf<Int>()
        while (true) tried += choosePlan(frameCount, bytesPerFrame, 500_000, tried) ?: break
        return tried.map { PLANS[it] }
    }

    @Test
    fun `no deja una animación en un solo fotograma`() {
        val bytesPerFrame = mapOf(80 to 300_000.0, 55 to 300_000.0, 30 to 300_000.0)

        // Tres fotogramas enormes: lo más que se puede quitar es uno de cada dos, que deja dos.
        assertEquals(listOf(Plan(1, 30), Plan(2, 30)), attempts(3, bytesPerFrame))
    }

    @Test
    fun `si la estimación dice que nada cabe se prueban los de menor calidad`() {
        val bytesPerFrame = mapOf(80 to 90_000.0, 55 to 80_000.0, 30 to 70_000.0)

        // La estimación sale de una muestra y puede pasarse, así que no se rinde sin probarlos.
        assertEquals(PLANS.filter { it.quality == 30 }, attempts(600, bytesPerFrame))
    }

    @Test
    fun `antes de rendirse vuelve a los recortes suaves que la estimación se saltó`() {
        val bytesPerFrame = mapOf(80 to 50_000.0, 55 to 30_000.0, 30 to 16_000.0)

        // Con 240 fotogramas la estimación empieza por uno de cada 8. Si los fotogramas pesados
        // son justo los que ese recorte conserva, puede caber un recorte más suave.
        assertEquals(
            listOf(8, 12, 1, 2, 3, 4, 5, 6).map { Plan(it, 30) },
            attempts(240, bytesPerFrame),
        )
    }
}
