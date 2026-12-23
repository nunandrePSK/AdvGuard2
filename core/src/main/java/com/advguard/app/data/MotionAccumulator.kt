package com.advguard.app.data

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Junta as ~50 leituras por segundo dos sensores e resume-as num só [Motion] por ponto GPS.
 * Guardar tudo daria ficheiros enormes; o que interessa em cada troço é o máximo e a média.
 */
class MotionAccumulator {
    private var lean = 0f
    private var pitchSum = 0.0
    private var angles = 0
    private var peakG = 0f
    private var vibrationSum = 0.0
    private var forces = 0

    fun addAngles(leanDeg: Float, pitchDeg: Float) {
        if (abs(leanDeg) > abs(lean)) lean = leanDeg
        pitchSum += pitchDeg
        angles++
    }

    /** Força total sentida, em g (parado = 1). */
    fun addForce(g: Float) {
        if (g > peakG) peakG = g
        vibrationSum += (g - 1.0) * (g - 1.0)
        forces++
    }

    /** O resumo desde a última chamada, e recomeça do zero. Null se os sensores não deram nada. */
    fun take(): Motion? {
        val m = if (angles == 0 || forces == 0) null else Motion(
            leanDeg = round(lean, 10f),
            pitchDeg = round((pitchSum / angles).toFloat(), 10f),
            peakG = round(peakG, 100f),
            vibrationG = round(sqrt(vibrationSum / forces).toFloat(), 100f),
        )
        lean = 0f; pitchSum = 0.0; angles = 0
        peakG = 0f; vibrationSum = 0.0; forces = 0
        return m
    }

    private fun round(v: Float, k: Float) = Math.round(v * k) / k
}
