package com.advguard.app.tracking

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import com.advguard.app.data.Motion
import com.advguard.app.data.MotionAccumulator
import com.advguard.app.data.normalizeDegrees
import com.advguard.app.data.screenAngles
import kotlin.math.sqrt

/** O "zero" do inclinómetro: a posição do telemóvel no suporte com a mota direita. */
class LevelZero(context: Context) {
    private val prefs = context.getSharedPreferences("inclinometer", Context.MODE_PRIVATE)

    // Nas versões até à 0.3.0 a inclinação lateral era guardada com o sinal ao contrário.
    // O ficheiro continua assim, para não se perder o zero de quem já o tinha acertado.
    val roll: Float get() = -prefs.getFloat("roll0", 0f)
    val pitch: Float get() = prefs.getFloat("pitch0", 0f)

    fun set(roll: Float, pitch: Float) {
        prefs.edit().putFloat("roll0", -roll).putFloat("pitch0", pitch).apply()
    }
}

/**
 * Lê os sensores durante a gravação, mesmo com o ecrã desligado, e entrega um resumo
 * por cada ponto GPS guardado (ver [MotionAccumulator]).
 *
 * - Impactos e trepidação: acelerómetro, a mesma leitura que a deteção de quedas usa.
 * - Inclinação: sensor de gravidade do Android, que junta o giroscópio e por isso reage
 *   depressa sem ir atrás da vibração. Se o telemóvel não o tiver, usa a média do acelerómetro.
 */
class MotionRecorder(context: Context) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val zero = LevelZero(context)
    private val sum = MotionAccumulator()
    private val gravitySensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)

    // A app bloqueia a rotação do ecrã enquanto grava, por isso vale a do início da volta.
    private val rotation = context.getSystemService(DisplayManager::class.java)
        .getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: 0

    private val average = FloatArray(3)
    private var averageReady = false

    fun start() {
        sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        gravitySensor?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun stop() = sensors.unregisterListener(this)

    fun take(): Motion? = sum.take()

    override fun onSensorChanged(e: SensorEvent) {
        val v = e.values
        if (e.sensor.type == Sensor.TYPE_GRAVITY) {
            addAngles(v[0], v[1], v[2])
            return
        }
        sum.addForce(sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) / SensorManager.GRAVITY_EARTH)
        if (gravitySensor == null) {
            if (!averageReady) { v.copyInto(average, 0, 0, 3); averageReady = true }
            else for (i in 0..2) average[i] += 0.04f * (v[i] - average[i])
            addAngles(average[0], average[1], average[2])
        }
    }

    private fun addAngles(x: Float, y: Float, z: Float) {
        val a = screenAngles(x, y, z, rotation)
        sum.addAngles(normalizeDegrees(a.roll - zero.roll), a.pitch - zero.pitch)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
