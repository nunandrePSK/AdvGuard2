package com.advguard.app.safety

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A ordem do pedido de ajuda: SMS, chamada, e repetir os SMS que não saírem.
 * Está separado do Android para se poder testar sem enviar nada a ninguém.
 */
class HelpSender(
    private val numbers: List<String>,
    /** Envia e espera pela confirmação. Devolve null se saiu, ou o motivo por que não saiu. */
    private val sendSms: suspend (String) -> String?,
    /** Faz a chamada e devolve o que aconteceu, ou null se não houver número para ligar. */
    private val placeCall: () -> String?,
    private val inCall: () -> Boolean,
    private val log: (String) -> Unit,
    /** O ponto da situação, a cada mudança; [pending] = ainda há SMS por sair. */
    private val show: (lines: List<String>, pending: Boolean) -> Unit,
    private val now: () -> Long,
) {
    private val waiting = numbers.toMutableList()
    private val sms = LinkedHashMap<String, String>()   // número -> como está
    private var call: String? = null

    suspend fun run() = coroutineScope {
        for (n in numbers) sms[n] = "A enviar SMS para $n…"
        update()

        // SMS primeiro: chegam mesmo que a chamada não seja atendida. Mas a chamada não espera muito por eles.
        val firstRound = launch { sendWaiting(attempt = 1) }
        withTimeoutOrNull(CALL_WAIT_MS) { firstRound.join() }
        call = placeCall()
        update()
        firstRound.join()

        // Se nenhum SMS saiu, a chamada também não deve ter passado: liga outra vez quando houver rede.
        var callAgain = waiting.isNotEmpty() && waiting.size == numbers.size
        val giveUpAt = now() + GIVE_UP_MS
        var attempt = 1
        while (waiting.isNotEmpty() && now() < giveUpAt) {
            delay(if (attempt == 1) 15_000L else if (attempt == 2) 30_000L else 60_000L)
            attempt++
            sendWaiting(attempt)
            if (callAgain && waiting.size < numbers.size) {
                callAgain = false
                if (!inCall()) call = placeCall()
                update()
            }
        }
        for (n in waiting) {
            sms[n] = "O SMS para $n não saiu ao fim de $attempt tentativas"
            log("Desisti do SMS para $n ao fim de $attempt tentativas")
        }
        waiting.clear()
        update()
    }

    private suspend fun sendWaiting(attempt: Int) = coroutineScope {
        // Todos ao mesmo tempo: um número que demore não atrasa os outros.
        for (n in waiting.toList()) launch {
            val failure = sendSms(n)
            if (failure == null) {
                waiting -= n
                sms[n] = "SMS enviado para $n"
                log("SMS enviado para $n" + if (attempt > 1) " (tentativa $attempt)" else "")
            } else {
                sms[n] = "SMS para $n ainda não saiu: $failure. A repetir…"
                if (attempt == 1) log("SMS para $n não saiu: $failure. A repetir até sair.")
            }
            update()
        }
    }

    private fun update() = show(sms.values + listOfNotNull(call), waiting.isNotEmpty())

    companion object {
        const val CALL_WAIT_MS = 20_000L
        const val GIVE_UP_MS = 2 * 60 * 60_000L
    }
}
