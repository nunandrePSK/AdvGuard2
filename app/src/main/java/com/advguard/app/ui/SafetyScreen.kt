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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import com.advguard.app.tracking.TrackingRepository
import com.advguard.app.tracking.TrackingService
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
import com.advguard.app.safety.EmergencyLog
import com.advguard.app.safety.SafetySettings
import com.advguard.app.safety.Sensitivity
import kotlinx.coroutines.launch

/** Definições da deteção de quedas. */
@Composable
fun SafetyScreen() {
    val context = LocalContext.current
    val cfg by SafetySettings.config.collectAsStateWithLifecycle()
    val tracking by TrackingRepository.state.collectAsStateWithLifecycle()
    fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    val log by EmergencyLog.lines.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var sendingTest by remember { mutableStateOf(false) }
    var smsOk by remember { mutableStateOf(has(Manifest.permission.SEND_SMS)) }
    var callOk by remember { mutableStateOf(has(Manifest.permission.CALL_PHONE)) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        smsOk = has(Manifest.permission.SEND_SMS)
        callOk = has(Manifest.permission.CALL_PHONE)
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

        // Apps instaladas fora da Play Store: o Android bloqueia o SMS até se autorizar à mão.
        if (cfg.enabled && (!smsOk || !callOk)) {
            Card {
                Text(
                    "Falta autorização para " + listOfNotNull(
                        "SMS".takeIf { !smsOk }, "chamadas".takeIf { !callOk },
                    ).joinToString(" e ") + ".",
                    color = Color(0xFFFFB74D), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Como a app não vem da Play Store, o Android bloqueia o SMS. Para desbloquear:\n" +
                        "1. Carrega em \"Abrir info da app\".\n" +
                        "2. Menu ⋮ no canto superior direito > \"Permitir definições restritas\" (confirma com o PIN/impressão digital).\n" +
                        "3. Permissões > SMS > Permitir, e Telefone > Permitir.\n" +
                        "4. Volta aqui e carrega em \"Já está\".",
                    color = Color.LightGray, fontSize = 14.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        )
                    }) { Text("Abrir info da app") }
                    OutlinedButton(onClick = {
                        smsOk = has(Manifest.permission.SEND_SMS)
                        callOk = has(Manifest.permission.CALL_PHONE)
                        if (!smsOk || !callOk) {
                            permissions.launch(arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.CALL_PHONE))
                        }
                    }) { Text("Já está") }
                }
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
            OutlinedButton(enabled = !sendingTest, onClick = {
                sendingTest = true
                scope.launch {
                    try {
                        Toast.makeText(context, Emergency.sendTestSms(), Toast.LENGTH_LONG).show()
                    } finally {
                        sendingTest = false
                    }
                }
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (sendingTest) "A enviar…" else "Enviar SMS de teste")
            }
            OutlinedButton(enabled = callOk && cfg.callNumber.isNotBlank(), onClick = {
                Toast.makeText(context, Emergency.testCall(), Toast.LENGTH_LONG).show()
            }, modifier = Modifier.fillMaxWidth()) {
                Text("Fazer chamada de teste (liga mesmo)")
            }
            Spacer(Modifier.height(8.dp))
            Label("Testar a deteção a sério")
            Text(
                "Começa a gravar e carrega aqui com o telemóvel na posição em que vai na mota. " +
                    "Durante 1 minuto, deita-o (mais de ${cfg.sensitivity.tiltDeg.toInt()}°) ou dá-lhe uma pancada, " +
                    "e deixa-o quieto ${cfg.sensitivity.stillSeconds} s. O alarme toca mas não envia nada.",
                color = Color.Gray, fontSize = 13.sp,
            )
            Button(
                enabled = tracking.recording && tracking.crashDetection,
                onClick = {
                    TrackingService.testCrash(context)
                    Toast.makeText(context, "Deteção em teste durante 1 minuto", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (tracking.recording) "Armar teste (1 min)" else "Armar teste (começa a gravar primeiro)") }
            Text("A deteção só está ativa enquanto gravas uma volta.", color = Color.Gray, fontSize = 13.sp)
        }

        Card {
            Label("Registo dos pedidos de ajuda")
            if (log.isEmpty()) Text("Ainda não houve nenhum.", color = Color.Gray, fontSize = 13.sp)
            for (line in log.takeLast(20).asReversed()) Text(line, color = Color.LightGray, fontSize = 13.sp)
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
