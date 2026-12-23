package com.advguard.app.safety

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/** Envia um SMS e espera que o telemóvel confirme que ele saiu mesmo para a rede. */
class SmsSender(private val app: Context) {

    /** Devolve null se saiu, ou o motivo por que não saiu. */
    suspend fun send(number: String, text: String): String? {
        val id = nextId.incrementAndGet()
        val action = "${app.packageName}.SMS_SENT.$id"
        val result = CompletableDeferred<String?>()
        // Um SMS comprido vai em várias partes: só conta como enviado quando saírem todas.
        val (sms, parts) = runCatching { smsManager().let { it to it.divideMessage(text) } }
            .getOrElse { return "este aparelho não envia SMS" }
        var missing = parts.size
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (resultCode != Activity.RESULT_OK) result.complete(failure(resultCode))
                else if (--missing == 0) result.complete(null)
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            val confirmations = ArrayList(parts.indices.map { part ->
                PendingIntent.getBroadcast(
                    app, part, Intent(action).setPackage(app.packageName),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
                )
            })
            runCatching { sms.sendMultipartTextMessage(number, null, parts, confirmations, null) }
                .onFailure { return it.message ?: "o Android recusou" }
            val answered = withTimeoutOrNull(CONFIRM_MS) { Answer(result.await()) }
            return if (answered == null) "sem confirmação do telemóvel" else answered.failure
        } finally {
            app.unregisterReceiver(receiver)
        }
    }

    private class Answer(val failure: String?)

    private fun failure(code: Int): String = when (code) {
        SmsManager.RESULT_ERROR_NO_SERVICE -> "sem rede"
        SmsManager.RESULT_ERROR_RADIO_OFF -> "telemóvel em modo de avião"
        else -> "erro $code da rede"
    }

    private fun smsManager(): SmsManager =
        if (Build.VERSION.SDK_INT >= 31) app.getSystemService(SmsManager::class.java)
        else @Suppress("DEPRECATION") SmsManager.getDefault()

    companion object {
        private const val CONFIRM_MS = 60_000L
        private val nextId = AtomicInteger()
    }
}
