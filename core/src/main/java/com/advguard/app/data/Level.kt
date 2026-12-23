package com.advguard.app.data

import kotlin.math.atan2
import kotlin.math.hypot

/** Inclinação do telemóvel em graus: [roll] positivo = para a direita, [pitch] positivo = a subir. */
data class ScreenAngles(val roll: Float, val pitch: Float)

/**
 * Passa o vetor do acelerómetro (que aponta para CIMA quando está parado) para inclinação do ecrã.
 * [rotation] é a rotação do ecrã do Android: 0 = retrato, 1 = 90°, 2 = 180°, 3 = 270°.
 */
fun screenAngles(x: Float, y: Float, z: Float, rotation: Int): ScreenAngles {
    // (right, up) = eixos do ecrã tal como o vês, seja em retrato ou em paisagem.
    val (right, up) = when (rotation) {
        1 -> -y to x
        2 -> -x to -y
        3 -> y to -x
        else -> x to y
    }
    // Ao deitar para a direita, o lado direito do ecrã desce e o valor nesse eixo fica negativo.
    return ScreenAngles(
        roll = Math.toDegrees(atan2(-right, up).toDouble()).toFloat(),
        pitch = Math.toDegrees(atan2(z, hypot(right, up)).toDouble()).toFloat(),
    )
}

/** Traz um ângulo para o intervalo -180..180. */
fun normalizeDegrees(a: Float): Float {
    var x = a
    while (x > 180) x -= 360
    while (x < -180) x += 360
    return x
}
