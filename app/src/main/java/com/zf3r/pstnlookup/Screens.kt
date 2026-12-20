package com.zf3r.pstnlookup

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val Green = Color(0xFF047857)

@Composable
fun AppRoot(vm: AppViewModel) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Green)) {
        var showSettings by remember { mutableStateOf(false) }

        Scaffold(topBar = { Bar(onSettings = { showSettings = true }) }) { pad ->
            Column(
                Modifier
                    .padding(pad)
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                vm.message?.let { MessageBanner(it) { vm.dismissMessage() } }
                when (vm.stage) {
                    Stage.SETUP -> SetupScreen(vm)
                    Stage.WAITING -> WaitingScreen(vm)
                    Stage.SEARCH -> ChatScreen(vm)
                }
            }
        }

        if (showSettings) SettingsDialog(vm) { showSettings = false }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Bar(onSettings: () -> Unit) {
    TopAppBar(
        title = { Text("PSTN Lookup") },
        actions = { TextButton(onClick = onSettings) { Text("Settings") } },
    )
}

@Composable
private fun MessageBanner(text: String, onDismiss: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    }
}

@Composable
private fun SetupScreen(vm: AppViewModel) {
    var cell by rememberSaveable { mutableStateOf("") }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Image(
            painter = painterResource(R.drawable.zf3r_logo),
            contentDescription = "ZF3R",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth(0.6f)
                .align(Alignment.CenterHorizontally),
        )
        Text("Register this device", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(
            "Enter the cell number registered for you in the portal. A 6-digit code is sent to it. " +
                "Give the code to the admin to approve this device.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = cell,
            onValueChange = { cell = it },
            label = { Text("Your cell number") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { vm.register(cell) }),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { vm.register(cell) }, enabled = !vm.loading, modifier = Modifier.fillMaxWidth()) {
            if (vm.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
            else Text("Request approval")
        }
    }
}

@Composable
private fun WaitingScreen(vm: AppViewModel) {
    LaunchedEffect(vm.stage) {
        while (vm.stage == Stage.WAITING) {
            vm.checkStatus()
            delay(5000)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Waiting for admin approval", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(
            "A 6-digit code was sent to your number. Read it to the admin; they enter it to approve this device. " +
                "This screen updates by itself once approved. The code expires after 10 minutes.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
            Text("Checking…", style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(onClick = { vm.resendCode() }, enabled = !vm.loading, modifier = Modifier.fillMaxWidth()) {
            Text("Resend code")
        }
        TextButton(onClick = { vm.resetDevice() }) { Text("Cancel and start over") }
    }
}

private val QuickReplies = listOf(
    "Statement" to "1",
    "PSTN" to "2",
    "Order" to "3",
    "Devices" to "4",
    "Summary" to "5",
    "Menu" to "/menu",
)

/** The one screen for approved devices: type a PSTN number or use the buttons. */
@Composable
private fun ChatScreen(vm: AppViewModel) {
    var input by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    // Opening menu (nothing is shown as sent by the user).
    LaunchedEffect(Unit) {
        if (vm.chat.isEmpty()) vm.sendChat("/menu", showUser = false)
    }
    // Keep the newest message in view.
    LaunchedEffect(vm.chat.size, vm.botBusy) {
        val n = vm.chat.size + if (vm.botBusy) 1 else 0
        if (n > 0) listState.animateScrollToItem(n - 1)
    }

    fun send() {
        val t = input.trim()
        if (t.isEmpty()) return
        vm.sendChat(t)
        input = ""
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(vm.chat) { m -> Bubble(m) }
            if (vm.botBusy) {
                item {
                    Text("Typing…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            QuickReplies.forEach { (label, payload) ->
                OutlinedButton(
                    onClick = { vm.sendChat(payload, label) },
                    enabled = !vm.botBusy,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) { Text(label) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { if (it.length <= 100) input = it },
                label = { Text("PSTN number or message") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { send() }, enabled = !vm.botBusy && input.isNotBlank()) { Text("Send") }
        }
    }
}

@Composable
private fun Bubble(m: ChatMsg) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (m.fromUser) Green else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                SelectionContainer {
                    Text(
                        m.text,
                        color = if (m.fromUser) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (!m.fromUser) {
                    // Opens the Android share sheet: WhatsApp or any other app the user picks.
                    TextButton(
                        onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, m.text)
                            }
                            context.startActivity(Intent.createChooser(send, "Share via"))
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                    ) { Text("Share") }
                }
            }
        }
    }
}

/**
 * The stored server address is never shown. The box is always blank; typing a new
 * address and saving replaces the stored one, and the box is blank again next time.
 */
@Composable
private fun SettingsDialog(vm: AppViewModel, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = { vm.cancelSettings(); onClose() },
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Enter a new server address only if it has changed. Leave blank to keep the current one.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = vm.newAddress,
                    onValueChange = { vm.newAddress = it },
                    label = { Text("New server address") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (vm.stage != Stage.SETUP) {
                    if (vm.userName.isNotBlank()) Text("Registered as: ${vm.userName}", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { vm.resetDevice(); onClose() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Reset this device")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.saveSettings(); onClose() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { vm.cancelSettings(); onClose() }) { Text("Cancel") } },
    )
}
