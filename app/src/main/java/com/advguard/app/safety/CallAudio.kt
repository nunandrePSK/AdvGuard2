package com.advguard.app.safety

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * O som da chamada de emergência: volume no máximo e, se o auricular do capacete ficar fora
 * de alcance a meio, alta voz para ainda se conseguir falar aos berros.
 *
 * O Android manda no som das chamadas e há telemóveis que ignoram o pedido de alta voz a meio;
 * por isso fica no registo se resultou.
 */
class CallAudio(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)

    /** O nome do auricular ligado que dá para chamadas, ou null se não houver nenhum. */
    fun headsetName(): String? =
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            // O relógio também aparece como auricular Bluetooth, mas a chamada não deve contar com ele.
            .firstOrNull { it.type in HEADSETS && !it.productName.contains("watch", ignoreCase = true) }
            ?.productName?.toString()

    val inCall: Boolean get() = audio.mode == AudioManager.MODE_IN_CALL

    /** Acompanha a chamada até ela acabar e no fim repõe o volume que estava. */
    suspend fun follow() {
        withTimeoutOrNull(START_MS) { while (!inCall) delay(POLL_MS) } ?: return
        val volumeBefore = audio.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
        try {
            var headset = headsetName() != null
            delay(POLL_MS)   // dá tempo ao Android de escolher por onde sai o som
            volumeToMax()
            while (inCall) {
                delay(POLL_MS)
                val now = headsetName() != null
                if (now == headset) continue
                headset = now
                if (!headset) speakerOn()
                delay(POLL_MS)
                // Cada saída de som tem o seu volume: ao mudar, é preciso pôr outra vez no máximo.
                // Só nas mudanças, para quem pegar no telemóvel poder baixá-lo.
                volumeToMax()
            }
        } finally {
            runCatching { audio.setStreamVolume(AudioManager.STREAM_VOICE_CALL, volumeBefore, 0) }
        }
    }

    private fun volumeToMax() {
        runCatching {
            audio.setStreamVolume(AudioManager.STREAM_VOICE_CALL, audio.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL), 0)
        }
    }

    @Suppress("DEPRECATION")   // a alternativa nova é só para apps que fazem as suas próprias chamadas
    private suspend fun speakerOn() {
        runCatching { audio.isSpeakerphoneOn = true }
        delay(POLL_MS)
        if (!inCall) return
        EmergencyLog.add(
            if (audio.isSpeakerphoneOn) "Auricular fora de alcance: chamada passou a alta voz"
            else "Auricular fora de alcance: o telemóvel não deixou passar a alta voz"
        )
    }

    companion object {
        private const val START_MS = 15_000L
        private const val POLL_MS = 1_000L

        private val HEADSETS = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
        )
    }
}
