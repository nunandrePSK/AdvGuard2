package com.advguard.app.safety

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Deteta uma possível queda a partir do acelerómetro e da velocidade do GPS.
 *
 * Ideia: a vibração do motor e as pedras dão picos curtos, mas a mota continua a andar
 * e na mesma posição. Uma queda acaba quase sempre com tudo PARADO. Por isso só alarma quando:
 *  A) há um impacto forte e logo a seguir a mota fica parada; ou
 *  B) a mota fica deitada (inclinada face à posição em que ia a andar) e parada,
 *     mesmo sem impacto forte (as quedas lentas no todo-o-terreno).
 * Nos dois casos tem de ficar parada durante [Sensitivity.stillSeconds].
 */
class CrashDetector(
    context: Context,
    private val sensitivity: () -> Sensitivity,
    private val onCrash: (reason: String, test: Boolean) -> Unit,
) : SensorEventListener {

    private val sensors = context.getSystemService(SensorManager::class.java)

    // Gravidade filtrada (média lenta), para não ligar à vibração.
    private val gravity = FloatArray(3)
    private var gravityReady = false
    // Direção da gravidade enquanto se andava: a "posição de condução".
    private val ridingGravity = FloatArray(3)
    private var ridingReady = false

    @Volatile private var speedKmh = 0f
    @Volatile private var lastMovingAt = 0L

    private var lastImpactAt = 0L
    private var peakG = 0f
    private var stillSince = 0L
    private var candidate: String? = null
    private var lastTriggerAt = 0L
    private var testUntil = 0L

    fun start() {
        sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensors.unregisterListener(this)
        candidate = null
        stillSince = 0L
    }

    /**
     * Modo de teste: faz de conta que se vinha a andar com o telemóvel na posição atual.
     * Durante 60 s basta deitá-lo (ou dar-lhe uma pancada) e deixá-lo quieto para disparar.
     * O alarme aparece mas não envia nada.
     */
    fun testArm() {
        val now = System.currentTimeMillis()
        if (gravityReady) { gravity.copyInto(ridingGravity); ridingReady = true }
        lastMovingAt = now
        lastTriggerAt = 0L
        testUntil = now + TEST_MS
    }

    /** O serviço chama isto a cada posição GPS. */
    fun onSpeed(kmh: Float) {
        speedKmh = kmh
        if (kmh > MOVING_KMH) lastMovingAt = System.currentTimeMillis()
    }

    override fun onSensorChanged(e: SensorEvent) {
        val now = System.currentTimeMillis()
        val x = e.values[0]; val y = e.values[1]; val z = e.values[2]
        val g = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
        val s = sensitivity()

        // O teste acabou sem disparar: desarma tudo. Senão, pousar o telemóvel a seguir pedia ajuda a sério.
        if (testUntil != 0L && now >= testUntil) {
            testUntil = 0L
            lastMovingAt = 0L
            stillSince = 0L
            candidate = null
        }

        // Filtro passa-baixo (~1 s) para ter a direção da gravidade sem a vibração.
        if (!gravityReady) {
            gravity[0] = x; gravity[1] = y; gravity[2] = z; gravityReady = true
        } else {
            gravity[0] += ALPHA * (x - gravity[0])
            gravity[1] += ALPHA * (y - gravity[1])
            gravity[2] += ALPHA * (z - gravity[2])
        }

        val moving = speedKmh > MOVING_KMH
        if (moving) {
            // Vai aprendendo devagar a posição normal do telemóvel enquanto se anda.
            if (!ridingReady) {
                gravity.copyInto(ridingGravity); ridingReady = true
            } else for (i in 0..2) ridingGravity[i] += RIDING_ALPHA * (gravity[i] - ridingGravity[i])
        }

        // Impacto: pico forte. Guarda a hora, conta se parar logo a seguir.
        if (g > s.impactG) {
            lastImpactAt = now
            if (g > peakG) peakG = g
        }

        val tilt = if (ridingReady) angleDeg(gravity, ridingGravity) else 0f
        val stopped = speedKmh < STOPPED_KMH
        val recentlyMoving = now - lastMovingAt < RECENT_MOVING_MS
        // Parado também se cai para o lado, com a mota em cima: a inclinação fica armada mais tempo.
        val tiltArmed = now - lastMovingAt < TILT_ARMED_MS
        val impactRecent = now - lastImpactAt < IMPACT_WINDOW_MS

        val reason = when {
            !stopped -> null
            impactRecent && recentlyMoving -> "impacto de %.1f g seguido de paragem".format(peakG)
            tilt > s.tiltDeg && (tiltArmed || candidate != null) -> "mota deitada (%.0f°) e parada".format(tilt)
            else -> null
        }

        if (reason == null) {
            stillSince = 0L
            candidate = null
            if (!impactRecent) peakG = 0f
            return
        }
        if (stillSince == 0L) stillSince = now
        candidate = reason

        if (now - stillSince >= s.stillSeconds * 1000L && now - lastTriggerAt > RETRIGGER_MS) {
            lastTriggerAt = now
            stillSince = 0L
            candidate = null
            peakG = 0f
            lastMovingAt = 0L   // só volta a armar depois de voltar a andar
            val test = now < testUntil
            testUntil = 0L
            onCrash(reason, test)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun angleDeg(a: FloatArray, b: FloatArray): Float {
        val dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        val na = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
        val nb = sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2])
        if (na == 0f || nb == 0f) return 0f
        return Math.toDegrees(acos((dot / (na * nb)).coerceIn(-1f, 1f).toDouble())).toFloat()
    }

    companion object {
        private const val ALPHA = 0.04f          // ~1 s a 50 Hz
        private const val RIDING_ALPHA = 0.002f  // ~10 s
        private const val MOVING_KMH = 8f
        private const val STOPPED_KMH = 4f
        private const val RECENT_MOVING_MS = 60_000L
        private const val TILT_ARMED_MS = 5 * 60_000L
        private const val TEST_MS = 60_000L
        private const val IMPACT_WINDOW_MS = 20_000L
        private const val RETRIGGER_MS = 120_000L
    }
}
