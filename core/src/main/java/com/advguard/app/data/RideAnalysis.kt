package com.advguard.app.data

import kotlin.math.abs

/** As contas do ecrã de análise de uma volta. Precisa de pelo menos 2 pontos. */
class RideAnalysis(val points: List<TrackPoint>) {

    val startTime = points.first().time
    val durationMs = (points.last().time - startTime).coerceAtLeast(0)

    /** Distância desde o início até cada ponto, em metros. */
    val distanceM: DoubleArray = DoubleArray(points.size).also { d ->
        for (i in 1 until points.size) d[i] = d[i - 1] + distanceMeters(points[i - 1], points[i])
    }

    /** Velocidade em km/h: a do GPS ou, nos percursos importados que não a têm, calculada. */
    val speedKmh: List<Float?> = points.mapIndexed { i, p -> p.speed?.let { it * 3.6f } ?: speedFromDistance(i) }

    val altitudeM: List<Float?> = points.map { it.alt?.toFloat() }
    val leanDeg: List<Float?> = points.map { it.motion?.leanDeg }
    val pitchDeg: List<Float?> = points.map { it.motion?.pitchDeg }
    val peakG: List<Float?> = points.map { it.motion?.peakG }
    val vibrationG: List<Float?> = points.map { it.motion?.vibrationG }

    val hasMotion = points.any { it.motion != null }

    val maxSpeed: Int? = speedKmh.indexOfMax { it }

    /** Média só do tempo a andar, sem as paragens. */
    val movingAverageKmh: Double = run {
        var m = 0.0
        var ms = 0L
        for (i in 1 until points.size) {
            if ((speedKmh[i] ?: 0f) < MOVING_KMH) continue
            m += distanceM[i] - distanceM[i - 1]
            ms += points[i].time - points[i - 1].time
        }
        if (ms <= 0) 0.0 else m / (ms / 1000.0) * 3.6
    }

    /**
     * Onde inclinaste mais para cada lado (posição na lista). Só conta a andar:
     * parado, tirar o telemóvel do suporte ou pôr a mota no descanso dava máximos falsos.
     */
    val maxLeanLeft: Int? = leanWhileMoving { if (it < 0) -it else null }
    val maxLeanRight: Int? = leanWhileMoving { if (it > 0) it else null }

    val maxPeakG: Int? = peakG.indexOfMax { it }

    /** As pancadas mais fortes, da maior para a menor, sem repetir as que são do mesmo sítio. */
    val impacts: List<Int> = run {
        val chosen = mutableListOf<Int>()
        val strong = points.indices.filter { (peakG[it] ?: 0f) >= IMPACT_G }.sortedByDescending { peakG[it] }
        for (i in strong) {
            if (chosen.size == MAX_IMPACTS) break
            if (chosen.none { abs(points[it].time - points[i].time) < IMPACT_GAP_MS }) chosen += i
        }
        chosen
    }

    /** O ponto gravado mais próximo de um momento da volta (milissegundos desde o início). */
    fun indexAt(elapsedMs: Long): Int {
        val t = startTime + elapsedMs
        val i = points.binarySearchBy(t) { it.time }
        if (i >= 0) return i
        val next = -i - 1
        return when {
            next <= 0 -> 0
            next > points.lastIndex -> points.lastIndex
            t - points[next - 1].time <= points[next].time - t -> next - 1
            else -> next
        }
    }

    /**
     * Distância a dividir por tempo, nos ~20 s à volta do ponto. Só entre dois pontos seguidos,
     * um salto do GPS ou uma hora arredondada ao segundo dava velocidades impossíveis.
     */
    private fun speedFromDistance(i: Int): Float? {
        var a = i
        while (a > 0 && points[i].time - points[a - 1].time <= SPEED_WINDOW_MS) a--
        var b = i
        while (b < points.lastIndex && points[b + 1].time - points[i].time <= SPEED_WINDOW_MS) b++
        if (a == b && a > 0) a--   // pontos muito espaçados: usa o anterior
        val s = (points[b].time - points[a].time) / 1000.0
        return if (s <= 0) null else ((distanceM[b] - distanceM[a]) / s * 3.6).toFloat()
    }

    private fun leanWhileMoving(side: (Float) -> Float?): Int? =
        points.indices.toList().indexOfMax { i ->
            if ((speedKmh[i] ?: 0f) < MOVING_KMH) null else leanDeg[i]?.let(side)
        }

    private fun <T> List<T>.indexOfMax(value: (T) -> Float?): Int? =
        indices.filter { value(this[it]) != null }.maxByOrNull { value(this[it])!! }

    companion object {
        const val MOVING_KMH = 8f
        const val IMPACT_G = 2.5f
        const val MAX_IMPACTS = 10
        private const val SPEED_WINDOW_MS = 10_000L
        private const val IMPACT_GAP_MS = 10_000L

        /** Null se o percurso não dá para analisar: poucos pontos ou sem horas (GPX desenhado à mão). */
        fun of(points: List<TrackPoint>): RideAnalysis? {
            // Horas fora de ordem estragavam os gráficos.
            val ok = points.filter { it.time > 0 }.sortedBy { it.time }
            return if (ok.size < 2 || ok.last().time == ok.first().time) null else RideAnalysis(ok)
        }
    }
}
