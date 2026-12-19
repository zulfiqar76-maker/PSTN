package com.zf3r.pstnlookup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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

        Scaffold(topBar = { Bar(vm, onSettings = { showSettings = true }) }) { pad ->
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
                    Stage.SEARCH -> SearchScreen(vm)
                }
            }
        }

        if (showSettings) SettingsDialog(vm) { showSettings = false }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Bar(vm: AppViewModel, onSettings: () -> Unit) {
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
        Text("Register this device", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(
            "Enter the cell number registered for you in the portal. A 6-digit code is sent to it by SMS. " +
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
        Text("Server: ${vm.baseUrl}", style = MaterialTheme.typography.bodySmall)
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
            "A 6-digit code was sent by SMS to your number. Read it to the admin; they enter it to approve this device. " +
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

@Composable
private fun SearchScreen(vm: AppViewModel) {
    var pstn by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = pstn,
                onValueChange = { pstn = it },
                label = { Text("Enter PSTN Number") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.search(pstn) }),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { vm.search(pstn) }, enabled = !vm.loading) { Text("Search") }
        }
        Spacer(Modifier.height(12.dp))
        if (vm.loading) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(vm.results) { i, r ->
                ResultCard(r, if (vm.results.size > 1) "Record ${i + 1} of ${vm.results.size}" else null)
            }
        }
    }
}

@Composable
private fun ResultCard(r: PstnResult, title: String?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Green)
                Spacer(Modifier.height(6.dp))
            }
            r.rows().forEachIndexed { idx, (label, value) ->
                if (idx > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value.ifBlank { "—" }, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun SettingsDialog(vm: AppViewModel, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = vm.baseUrl, onValueChange = { vm.baseUrl = it },
                    label = { Text("Server URL (https://…)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = vm.apiPath, onValueChange = { vm.apiPath = it },
                    label = { Text("API path") }, singleLine = true,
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
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
