package com.advguard.app.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.advguard.app.cloud.Cloud
import com.advguard.app.cloud.Group
import com.advguard.app.cloud.Supabase
import com.advguard.app.data.TrackStore
import kotlinx.coroutines.launch

/** Conta na nuvem, grupos de amigos e envio das voltas. */
@Composable
fun AccountScreen(store: TrackStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val user by Supabase.user.collectAsStateWithLifecycle()
    val prefs by Cloud.settings.collectAsStateWithLifecycle()
    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_LONG).show()

    Column(
        Modifier.fillMaxSize().background(Color.Black).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Conta e partilha", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)

        if (!Supabase.configured) {
            Box2 { Text("A nuvem ainda não está ligada nesta versão da app.", color = Color(0xFFFFB74D)) }
            return@Column
        }

        val u = user
        if (u == null) {
            LoginCard(onDone = { toast(it) })
            return@Column
        }

        var groups by remember { mutableStateOf<List<Group>>(emptyList()) }
        var busy by remember { mutableStateOf(false) }
        suspend fun reload() {
            groups = runCatching { Cloud.myGroups() }.getOrElse { toast(it.message ?: "Erro"); groups }
            if (prefs.groupId == null && groups.isNotEmpty()) Cloud.update { it.copy(groupId = groups.first().id) }
        }
        LaunchedEffect(u.id) { reload() }

        Box2 {
            Text(u.email, color = Color.White, fontSize = 17.sp)
            TextButton(onClick = { Supabase.signOut() }) { Text("Sair da conta") }
        }

        // ---- grupos ----
        Box2 {
            Label2("Grupo com quem partilhas a posição")
            if (groups.isEmpty()) Text("Ainda não estás em nenhum grupo.", color = Color.Gray, fontSize = 14.sp)
            groups.forEach { g ->
                Row(
                    Modifier.fillMaxWidth().clickable { Cloud.update { it.copy(groupId = g.id) } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = prefs.groupId == g.id, onClick = { Cloud.update { it.copy(groupId = g.id) } })
                    Column(Modifier.weight(1f)) {
                        Text(g.name, color = Color.White, fontSize = 16.sp)
                        Text("Código: ${g.code}", color = Color.Gray, fontSize = 13.sp)
                    }
                    TextButton(onClick = { scope.launch { runCatching { Cloud.leaveGroup(g.id) }; reload() } }) { Text("Sair") }
                }
            }
            var newName by remember { mutableStateOf("") }
            var code by remember { mutableStateOf("") }
            OutlinedTextField(newName, { newName = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Nome do grupo novo, ex.: Malta do TT") })
            OutlinedButton(enabled = newName.isNotBlank() && !busy, onClick = {
                scope.launch {
                    busy = true
                    runCatching { Cloud.createGroup(newName.trim()) }
                        .onSuccess { g -> Cloud.update { it.copy(groupId = g.id) }; toast("Grupo criado. Dá o código ${g.code} aos amigos."); newName = "" }
                        .onFailure { toast(it.message ?: "Erro") }
                    reload(); busy = false
                }
            }) { Text("Criar grupo") }
            OutlinedTextField(code, { code = it.uppercase() }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Código que um amigo te deu") })
            OutlinedButton(enabled = code.length >= 4 && !busy, onClick = {
                scope.launch {
                    busy = true
                    runCatching { Cloud.joinGroup(code) }
                        .onSuccess { ok -> toast(if (ok) "Entraste no grupo" else "Esse código não existe"); if (ok) code = "" }
                        .onFailure { toast(it.message ?: "Erro") }
                    reload(); busy = false
                }
            }) { Text("Entrar com código") }
        }

        // ---- opções ----
        Box2 {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Partilhar posição ao vivo", color = Color.White, fontSize = 16.sp)
                    Text("Enquanto gravas, de 15 em 15 s, só para o grupo escolhido", color = Color.Gray, fontSize = 13.sp)
                }
                Switch(prefs.shareLive, { v -> Cloud.update { it.copy(shareLive = v) } })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Enviar voltas automaticamente", color = Color.White, fontSize = 16.sp)
                    Text("Quando acabas e dás nome à volta", color = Color.Gray, fontSize = 13.sp)
                }
                Switch(prefs.autoUpload, { v -> Cloud.update { it.copy(autoUpload = v) } })
            }
        }

        // ---- enviar tudo ----
        Box2 {
            Label2("Cópia de segurança")
            var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
            progress?.let { (done, total) ->
                LinearProgressIndicator(progress = { if (total == 0) 1f else done / total.toFloat() }, modifier = Modifier.fillMaxWidth())
                Text("$done de $total", color = Color.Gray, fontSize = 13.sp)
            }
            Button(enabled = progress == null, onClick = {
                scope.launch {
                    val already = runCatching { Cloud.uploadedIds() }.getOrElse { toast(it.message ?: "Erro"); return@launch }
                    val todo = store.list().filter { it.id !in already }
                    progress = 0 to todo.size
                    var failed = 0
                    todo.forEachIndexed { i, t ->
                        runCatching { Cloud.uploadTrack(t, store.load(t.id)) }.onFailure { failed++ }
                        progress = (i + 1) to todo.size
                    }
                    toast(if (todo.isEmpty()) "Já estava tudo na nuvem" else "Enviadas ${todo.size - failed} voltas" + if (failed > 0) ", $failed falharam" else "")
                    progress = null
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Enviar para a nuvem as voltas que faltam") }
        }
    }
}

@Composable
private fun LoginCard(onDone: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Box2 {
        Text("Entra para guardar as voltas na nuvem, ver no PC e partilhar a posição com amigos.", color = Color.Gray, fontSize = 14.sp)
        OutlinedTextField(email, { email = it.trim() }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Email") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(password, { password = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Password (mín. 6)") }, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Nome que os amigos veem (só para criar conta)") })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && email.isNotBlank() && password.isNotBlank(), onClick = {
                scope.launch {
                    busy = true
                    runCatching { Supabase.signIn(email, password) }.onFailure { onDone(it.message ?: "Erro") }
                    busy = false
                }
            }) { Text("Entrar") }
            OutlinedButton(enabled = !busy && email.isNotBlank() && password.length >= 6, onClick = {
                scope.launch {
                    busy = true
                    runCatching { Supabase.signUp(email, password, name.ifBlank { email.substringBefore('@') }) }
                        .onSuccess { ok -> if (!ok) onDone("Conta criada. Confirma o email que recebeste e depois carrega em Entrar.") }
                        .onFailure { onDone(it.message ?: "Erro") }
                    busy = false
                }
            }) { Text("Criar conta") }
        }
    }
}

@Composable
private fun Box2(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF1C1C1E), RoundedCornerShape(12.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun Label2(text: String) = Text(text, color = Color.Gray, fontSize = 13.sp)
