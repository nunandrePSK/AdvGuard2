package com.advguard.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RideAnalysisTest {

    private fun point(s: Int, kmh: Float?, motion: Motion? = null) =
        TrackPoint(1_000_000L + s * 1000L, 41.2 + s * 0.0001, -8.5, 100.0, kmh?.let { it / 3.6f }, 5f, motion)

    @Test fun `voltas antigas, sem sensores, continuam a abrir e a gravar igual`() {
        val line = "1700000000000,41.2,-8.5,100.5,3.5,4.0"
        val p = TrackPoint.fromCsv(line)!!
        assertNull(p.motion)
        assertEquals(line, p.toCsv())
        assertNull(TrackPoint.fromCsv("1700000000000,41.2,-8.5")!!.motion)
    }

    @Test fun `os sensores sobrevivem a gravar e ler`() {
        val p = point(0, null, Motion(-31.5f, 4.2f, 3.27f, 0.41f))
        assertEquals(p, TrackPoint.fromCsv(p.toCsv()))
    }

    @Test fun `parado e direito da zero em todas as rotacoes`() {
        // Vetor "para cima" em coordenadas do telemóvel, para cada rotação do ecrã.
        val up = listOf(0f to 9.8f, 9.8f to 0f, 0f to -9.8f, -9.8f to 0f)
        up.forEachIndexed { rotation, (x, y) ->
            assertEquals("rotação $rotation", 0f, screenAngles(x, y, 0f, rotation).roll, 0.01f)
        }
    }

    @Test fun `deitar para a direita e positivo e subir e positivo`() {
        // Documentação do Android: com o lado esquerdo do telemóvel para baixo, x é +9,8.
        assertEquals(-90f, screenAngles(9.8f, 0f, 0f, 0).roll, 0.01f)
        assertEquals(90f, screenAngles(-9.8f, 0f, 0f, 0).roll, 0.01f)
        // Em paisagem com o topo do telemóvel para a esquerda, deitar para a direita levanta o topo.
        assertTrue(screenAngles(8f, 4f, 0f, 1).roll > 0)
        assertTrue(screenAngles(-8f, -4f, 0f, 3).roll > 0)
        assertTrue(screenAngles(0f, 9f, 3f, 0).pitch > 0)
    }

    @Test fun `cada ponto fica com o pior do troco e depois recomeca`() {
        val a = MotionAccumulator()
        assertNull(a.take())
        a.addAngles(10f, 2f); a.addAngles(-25f, 4f)
        a.addForce(1f); a.addForce(3f)
        val m = a.take()!!
        assertEquals(-25f, m.leanDeg, 0.01f)
        assertEquals(3f, m.pitchDeg, 0.01f)
        assertEquals(3f, m.peakG, 0.01f)
        assertEquals(1.41f, m.vibrationG, 0.01f)
        assertNull(a.take())
    }

    @Test fun `os maximos de inclinacao so contam a andar`() {
        val r = RideAnalysis.of(
            listOf(
                point(0, 30f, Motion(-20f, 0f, 1f, 0f)),
                point(1, 30f, Motion(15f, 0f, 1f, 0f)),
                point(2, 0f, Motion(80f, 0f, 1f, 0f)),   // telemóvel tirado do suporte
            )
        )!!
        assertEquals(0, r.maxLeanLeft)
        assertEquals(1, r.maxLeanRight)
    }

    @Test fun `impactos do mesmo sitio contam uma vez, do maior para o menor`() {
        val g = mapOf(5 to 3f, 6 to 4f, 30 to 5f, 50 to 2f)
        val r = RideAnalysis.of((0..60).map { point(it, 30f, Motion(0f, 0f, g[it] ?: 1f, 0f)) })!!
        assertEquals(listOf(30, 6), r.impacts)
    }

    @Test fun `percurso importado calcula a velocidade e aguenta sem horas`() {
        val r = RideAnalysis.of(listOf(point(0, null), point(1, null), point(2, null)))!!
        assertEquals(40f, r.speedKmh[1]!!, 1f)   // 0,0001 graus de latitude = 11,1 m por segundo
        assertTrue(!r.hasMotion)
        assertNull(RideAnalysis.of(listOf(point(0, null).copy(time = 0), point(1, null).copy(time = 0))))
    }

    @Test fun `encontra o ponto mais proximo de um momento`() {
        val r = RideAnalysis.of(listOf(point(0, 1f), point(10, 1f), point(20, 1f)))!!
        assertEquals(0, r.indexAt(-5))
        assertEquals(1, r.indexAt(6_000))
        assertEquals(1, r.indexAt(14_000))
        assertEquals(2, r.indexAt(99_000))
    }
}
