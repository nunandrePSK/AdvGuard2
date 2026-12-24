package com.advguard.app.safety

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HelpSenderTest {
    private val events = mutableListOf<String>()
    private val log = mutableListOf<String>()
    private var lines = emptyList<String>()
    private var pending = false

    private fun TestScope.sender(vararg numbers: String, inCall: Boolean = false, send: suspend (String) -> String?) = HelpSender(
        numbers = numbers.toList(),
        sendSms = { n -> send(n).also { if (it == null) events += "sms $n ${currentTime / 1000}" } },
        placeCall = { events += "chamada ${currentTime / 1000}"; "A ligar" },
        inCall = { inCall },
        log = { log += it },
        show = { l, p -> lines = l; pending = p },
        now = { currentTime },
    )

    @Test fun `com rede envia, liga uma vez e acaba`() = runTest {
        sender("1", "2") { delay(3_000); null }.run()
        assertEquals(listOf("sms 1 3", "sms 2 3", "chamada 3"), events)
        assertFalse(pending)
    }

    @Test fun `sem rede repete ate sair e volta a ligar`() = runTest {
        sender("1") { if (currentTime < 300_000) "sem rede" else null }.run()
        assertEquals("chamada 0", events[0])
        assertTrue(events[1].startsWith("sms 1 "))
        assertTrue(events[2].startsWith("chamada "))
        assertEquals(3, events.size)
        assertEquals(2, log.size)   // uma linha a dizer que falhou e outra a dizer que saiu
        assertFalse(pending)
    }

    @Test fun `nao volta a ligar se ja estiver em chamada`() = runTest {
        sender("1", inCall = true) { if (currentTime < 60_000) "sem rede" else null }.run()
        assertEquals(1, events.count { it.startsWith("chamada") })
    }

    @Test fun `a chamada nao fica presa a um sms que nao responde`() = runTest {
        sender("1", "2") { n -> if (n == "1") { delay(60_000); "sem confirmação" } else null }
            .let { s -> val job = launch { s.run() }; advanceTimeBy(21_000); job.cancelAndJoin() }
        assertEquals(listOf("sms 2 0", "chamada 20"), events)
        assertTrue(pending)
    }

    @Test fun `um numero errado nao repete para os outros`() = runTest {
        sender("1", "2") { n -> if (n == "1") "erro" else null }.run()
        assertEquals(1, events.count { it.startsWith("sms 2") })
        assertEquals(1, events.count { it.startsWith("chamada") })
        assertTrue(lines.first().contains("não saiu ao fim de"))
        assertFalse(pending)
    }

    @Test fun `carregar em estou bem para de repetir`() = runTest {
        var attempts = 0
        val job = launch { sender("1") { attempts++; "sem rede" }.run() }
        advanceTimeBy(20_000)
        job.cancelAndJoin()
        advanceTimeBy(600_000)
        assertEquals(2, attempts)
    }

    @Test fun `so com numero para ligar, liga na mesma`() = runTest {
        sender { null }.run()
        assertEquals(listOf("chamada 0"), events)
    }
}
