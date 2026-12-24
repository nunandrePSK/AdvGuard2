package com.advguard.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.advguard.app.safety.CrashState
import com.advguard.app.safety.Emergency

/** Ecrã vermelho por cima de tudo durante a contagem, com um botão enorme para cancelar. */
@Composable
fun CrashOverlay(state: CrashState) {
    when (state) {
        is CrashState.Countdown -> Column(
            Modifier.fillMaxSize().background(Color(0xFFB71C1C)).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text(
                (if (state.test) "TESTE\n" else "") + "Queda detetada",
                color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            )
            Text("${state.secondsLeft}", color = Color.White, fontSize = 110.sp, fontWeight = FontWeight.Bold)
            Text(
                "Peço ajuda quando chegar a zero.\n(${state.reason})",
                color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center,
            )
            Button(
                onClick = { Emergency.cancel() },
                modifier = Modifier.fillMaxWidth().height(110.dp),
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFFB71C1C)),
            ) {
                Text("ESTOU BEM", fontSize = 34.sp, fontWeight = FontWeight.Bold)
            }
        }
        is CrashState.Done -> AlertDialog(
            onDismissRequest = { Emergency.dismissDone() },
            title = {
                Text(
                    when {
                        state.test -> "Teste concluído"
                        state.pending -> "A pedir ajuda…"
                        else -> "Pedido de ajuda terminado"
                    }
                )
            },
            text = { Text(state.summary) },
            confirmButton = {
                // Enquanto houver SMS por sair, só um toque neste botão é que pára (o "voltar" não chega).
                if (state.pending) TextButton(onClick = { Emergency.cancel() }) { Text("Estou bem, parar") }
                else TextButton(onClick = { Emergency.dismissDone() }) { Text("OK") }
            },
        )
        CrashState.Idle -> {}
    }
}
