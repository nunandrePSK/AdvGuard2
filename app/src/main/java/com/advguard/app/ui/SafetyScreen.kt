package com.advguard.app.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.advguard.app.safety.Emergency
import com.advguard.app.safety.SafetySettings
import com.advguard.app.safety.Sensitivity

/** Definições da deteção de quedas. */
@Composable
fun SafetyScreen() {
    val context = LocalContext.current
    val cfg by SafetySettings.config.collectAsStateWithLifecycle()
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { !it }) {
            Toast.makeText(context, "Sem as permissões de SMS e chamadas a app não consegue pedir ajuda", Toast.LENGTH_LONG).show()
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Deteção de quedas", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Enquanto gravas, a app vigia o acelerómetro e o GPS. Se houver um impacto forte ou a mota " +
                "ficar deitada, e tudo ficar parado, toca um alarme com contagem decrescente. Se não " +
                "carregares em \"Estou bem\", envia SMS com a tua localização e liga para o número de emergência.",
            color = Color.Gray, fontSize = 14.sp,
        )

        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ativar", color = Color.White, fontSize = 18.sp, modifier = Modifier.weight(1f))
                Switch(checked = cfg.enabled, onCheckedChange = { on ->
                    SafetySettings.update { it.copy(enabled = on) }
                    if (on) permissions.launch(arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.CALL_PHONE))
                })
            }
            if (cfg.enabled && !cfg.ready) {
                Text("Falta pôr pelo menos um número.", color = Color(0xFFFFB74D), fontSize = 13.sp)
            }
        }

        Card {
            Label("O teu nome (aparece no SMS)")
            OutlinedTextField(
                value = cfg.riderName, onValueChange = { v -> SafetySettings.update { it.copy(riderName = v) } },
                singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Ex.: Nuno") },
            )
            Spacer(Modifier.height(8.dp))
            Label("Números para SMS (até 3)")
            for (i in 0 until 3) {
                OutlinedTextField(
                    value = cfg.smsNumbers.getOrElse(i) { "" },
                    onValueChange = { v ->
                        SafetySettings.update { c ->
                            val list = (c.smsNumbers + List(3) { "" }).take(3).toMutableList()
                            list[i] = v.filter { ch -> ch.isDigit() || ch == '+' }
                            c.copy(smsNumbers = list)
                        }
                    },
                    singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    placeholder = { Text("Número ${i + 1}") },
                )
            }
            Spacer(Modifier.height(8.dp))
            Label("Número para onde liga")
            OutlinedTextField(
                value = cfg.callNumber,
                onValueChange = { v -> SafetySettings.update { it.copy(callNumber = v.filter { ch -> ch.isDigit() || ch == '+' }) } },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                placeholder = { Text("Ex.: 912345678") },
            )
        }

        Card {
            Label("Sensibilidade")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Sensitivity.entries.forEach { s ->
                    FilterChip(
                        selected = cfg.sensitivity == s,
                        onClick = { SafetySettings.update { it.copy(sensitivity = s) } },
                        label = { Text(s.label) },
                    )
                }
            }
            Text(
                "Impacto acima de ${cfg.sensitivity.impactG} g ou inclinação acima de ${cfg.sensitivity.tiltDeg.toInt()}°, " +
                    "e parado durante ${cfg.sensitivity.stillSeconds} s. Alta prefere dar falsos alarmes a falhar uma queda.",
                color = Color.Gray, fontSize = 13.sp,
            )
            Spacer(Modifier.height(8.dp))
            Label("Tempo para cancelar")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15, 30, 60).forEach { s ->
                    FilterChip(
                        selected = cfg.countdownSeconds == s,
                        onClick = { SafetySettings.update { it.copy(countdownSeconds = s) } },
                        label = { Text("$s s") },
                    )
                }
            }
        }

        // Android 14+: mostrar o alarme por cima do ecrã bloqueado precisa de autorização.
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (!nm.canUseFullScreenIntent()) {
                Card {
                    Text(
                        "Para o alarme aparecer com o ecrã bloqueado, autoriza \"Notificações em ecrã inteiro\".",
                        color = Color(0xFFFFB74D), fontSize = 14.sp,
                    )
                    OutlinedButton(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${context.packageName}"))
                        )
                    }) { Text("Abrir definição") }
                }
            }
        }

        Card {
            Label("Testar")
            Button(onClick = { Emergency.trigger("teste manual", test = true) }, modifier = Modifier.fillMaxWidth()) {
                Text("Simular queda (não envia nada)")
            }
            OutlinedButton(onClick = {
                Toast.makeText(context, Emergency.sendTestSms(), Toast.LENGTH_LONG).show()
            }, modifier = Modifier.fillMaxWidth()) {
                Text("Enviar SMS de teste")
            }
            Text("A deteção só está ativa enquanto gravas uma volta.", color = Color.Gray, fontSize = 13.sp)
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF1C1C1E), RoundedCornerShape(12.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

@Composable
private fun Label(text: String) {
    Text(text, color = Color.Gray, fontSize = 13.sp)
}
