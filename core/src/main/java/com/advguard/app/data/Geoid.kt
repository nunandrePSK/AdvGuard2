package com.advguard.app.data

import java.io.DataInputStream
import java.util.zip.GZIPInputStream
import kotlin.math.floor
import kotlin.math.round

/**
 * Passa a altitude do GPS para altitude em relação ao nível do mar.
 *
 * O GPS mede a altura a partir de um modelo matemático da Terra (o elipsoide WGS84), que no Porto
 * fica uns 55 m abaixo do nível do mar. A diferença muda com o sítio e chama-se ondulação do geoide.
 * Vem da tabela mundial EGM96 (domínio público, NGA), que vai dentro da app e por isso funciona sem internet.
 *
 * O ficheiro tem um valor a cada 0,25 graus, em centímetros: linhas do polo norte para o sul e, em
 * cada linha, a diferença para o valor anterior (assim comprime melhor), a começar na longitude 0.
 */
object Geoid {
    private const val STEP = 0.25
    private const val ROWS = 721
    private const val COLS = 1440

    private val grid: ShortArray by lazy {
        val stream = checkNotNull(Geoid::class.java.getResourceAsStream("/advguard/egm96.bin")) { "Falta a tabela EGM96" }
        DataInputStream(GZIPInputStream(stream).buffered()).use { input ->
            val g = ShortArray(ROWS * COLS)
            for (r in 0 until ROWS) {
                var v = 0
                for (c in 0 until COLS) {
                    v += input.readShort()
                    g[r * COLS + c] = v.toShort()
                }
            }
            g
        }
    }

    /** Quantos metros o nível do mar está acima (positivo) ou abaixo (negativo) do elipsoide. */
    fun undulation(lat: Double, lon: Double): Double {
        val y = (90 - lat.coerceIn(-90.0, 90.0)) / STEP
        val x = ((lon % 360) + 360) % 360 / STEP
        val r = floor(y).toInt().coerceAtMost(ROWS - 2)
        val c = floor(x).toInt() % COLS
        val fy = y - r
        val fx = x - floor(x)
        val next = (c + 1) % COLS
        fun at(row: Int) = grid[row * COLS + c] * (1 - fx) + grid[row * COLS + next] * fx
        return (at(r) * (1 - fy) + at(r + 1) * fy) / 100
    }

    /** Altitude do GPS (elipsoide) -> altitude ao nível do mar, arredondada ao centímetro. */
    fun toSeaLevel(gpsAlt: Double, lat: Double, lon: Double): Double =
        round((gpsAlt - undulation(lat, lon)) * 100) / 100
}

/** O mesmo ponto com a altitude ao nível do mar. Só para pontos com a altitude tal como veio do GPS. */
fun TrackPoint.atSeaLevel(): TrackPoint =
    if (alt == null) this else copy(alt = Geoid.toSeaLevel(alt, lat, lon))
