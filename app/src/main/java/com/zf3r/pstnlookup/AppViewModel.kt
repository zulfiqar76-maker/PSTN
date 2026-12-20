package com.zf3r.pstnlookup

import android.app.Application
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

enum class Stage { SETUP, WAITING, SEARCH }

data class ChatMsg(val fromUser: Boolean, val text: String)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SecureStore(app)
    private val api = Api(store)

    var stage by mutableStateOf(stageFromStore())
        private set
    var loading by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var results by mutableStateOf<List<PstnResult>>(emptyList())
        private set
    var searched by mutableStateOf(false)
        private set
    var userName by mutableStateOf(store.userName)
        private set

    var chat by mutableStateOf<List<ChatMsg>>(emptyList())
        private set
    var botBusy by mutableStateOf(false)
        private set

    /** Settings box for a NEW server address. Always starts blank; the stored address is never shown. */
    var newAddress by mutableStateOf("")

    /** Last number the user typed at setup, so Resend can reuse it for this session. */
    private var lastCell: String = ""

    private fun stageFromStore(): Stage = when {
        store.deviceId == null || store.secret() == null -> Stage.SETUP
        store.state == "approved" -> Stage.SEARCH
        store.state == "pending" -> Stage.WAITING
        else -> Stage.SETUP
    }

    /** Saves the new address if one was typed, then clears the box so it is hidden again. */
    fun saveSettings() {
        val typed = newAddress.trim()
        if (typed.isEmpty()) return
        val n = SecureStore.normalizeBase(typed)
        if (!n.startsWith("https://", ignoreCase = true) || n.length < 12) {
            newAddress = ""
            message = "Address must start with https://"
            return
        }
        store.baseUrl = n
        newAddress = ""
        message = "Server address updated."
    }

    fun cancelSettings() { newAddress = "" }

    fun dismissMessage() { message = null }

    /** Start (or restart) registration with the user's cell number. */
    fun register(cell: String) {
        val digits = cell.filter { it.isDigit() }
        if (digits.length < 10) { message = "Enter your full cell number."; return }
        api.configProblem()?.let { message = it; return }

        lastCell = cell.trim()
        viewModelScope.launch {
            loading = true
            val (id, secret) = if (store.deviceId != null && store.secret() != null && store.state == "pending")
                store.deviceId!! to store.secret()!! else store.newCredentials()
            val name = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            val r = api.register(lastCell, id, secret, name)
            loading = false
            when {
                r.code == 200 && r.json?.optString("status") == "approved" -> {
                    store.state = "approved"; stage = Stage.SEARCH; message = null
                }
                r.code == 200 && r.json?.optString("status") == "pending" -> {
                    store.state = "pending"; stage = Stage.WAITING
                    message = "If this number belongs to an active user, a code was sent by SMS. Give it to the admin."
                }
                r.code == 200 -> { store.clearDevice(); message = "This device was blocked. Ask the admin." }
                r.code == 429 && r.error == "wait_before_resend" ->
                    message = "Please wait ${r.json?.optInt("retry_after", 60) ?: 60} seconds before requesting a new code."
                r.code == 429 -> message = "Too many attempts. Try again later."
                r.code == 502 -> { message = "Could not send the code. Try again in a moment." }
                r.code == 0 -> message = r.networkError
                else -> message = "Request failed (${r.code})."
            }
        }
    }

    fun resendCode() {
        if (lastCell.isBlank()) {
            // App was restarted while waiting: send the user back to enter the number again.
            store.clearDevice(); stage = Stage.SETUP; message = "Enter your cell number again to get a new code."
        } else register(lastCell)
    }

    /** Polled every few seconds while waiting for approval. */
    fun checkStatus() {
        if (stage != Stage.WAITING) return
        viewModelScope.launch {
            val r = api.status()
            when {
                r.code == 200 && r.json?.optString("status") == "approved" -> {
                    store.state = "approved"
                    userName = r.json.optString("user_name"); store.userName = userName
                    stage = Stage.SEARCH; message = null
                }
                r.code == 200 && r.json?.optString("status") == "revoked" -> blocked("This request was rejected. Ask the admin.")
                r.code == 401 -> {
                    store.clearDevice(); stage = Stage.SETUP
                    message = "Request not found. Check your cell number and try again."
                }
                r.code == 403 && r.error == "user_inactive" -> blocked("Your account is not active.")
                // pending, network errors, anything else: keep waiting silently
            }
        }
    }

    fun search(pstn: String) {
        val q = pstn.trim()
        if (q.isEmpty()) return
        viewModelScope.launch {
            loading = true; message = null
            val r = api.lookup(q)
            loading = false
            when {
                r.code == 200 -> {
                    results = api.parseResults(r.json)
                    searched = true
                    message = if (results.isEmpty()) (r.message ?: "No account found.") else null
                }
                r.code == 400 -> { results = emptyList(); searched = false; message = r.message ?: "Invalid number." }
                r.code == 429 -> message = r.message ?: "Too many lookups. Try again in a minute."
                r.code == 401 -> blocked("This device is no longer recognised. Register again.")
                r.code == 403 && r.error == "revoked" -> blocked("This device was revoked by the admin.")
                r.code == 403 && r.error == "user_inactive" -> blocked("Your account is not active.")
                r.code == 403 && r.error == "pending" -> { store.state = "pending"; stage = Stage.WAITING }
                r.code == 0 -> message = r.networkError
                else -> message = "Lookup failed (${r.code})."
            }
        }
    }

    /**
     * Send a message to the assistant (same logic as the old WhatsApp bot).
     * [showUser] false = send silently (used to fetch the opening menu).
     */
    fun sendChat(text: String, label: String = text, showUser: Boolean = true) {
        val t = text.trim()
        if (t.isEmpty() || botBusy) return
        if (showUser) chat = chat + ChatMsg(true, label.trim())
        viewModelScope.launch {
            botBusy = true
            val r = api.bot(t)
            botBusy = false
            when {
                r.code == 200 ->
                    chat = chat + ChatMsg(false, r.json?.optString("reply").orEmpty().ifBlank { "No reply." })
                r.code == 429 -> chat = chat + ChatMsg(false, r.message ?: "Too many requests. Try again in a minute.")
                r.code == 401 -> blocked("This device is no longer recognised. Register again.")
                r.code == 403 && r.error == "revoked" -> blocked("This device was revoked by the admin.")
                r.code == 403 && r.error == "user_inactive" -> blocked("Your account is not active.")
                r.code == 403 && r.error == "pending" -> { store.state = "pending"; stage = Stage.WAITING }
                r.code == 0 -> chat = chat + ChatMsg(false, r.networkError ?: "Cannot reach the server.")
                else -> chat = chat + ChatMsg(false, r.message ?: "Request failed (${r.code}).")
            }
        }
    }

    fun clearChat() { chat = emptyList() }

    fun resetDevice() {
        store.clearDevice()
        chat = emptyList()
        results = emptyList(); searched = false; userName = ""
        stage = Stage.SETUP; message = null
    }

    private fun blocked(msg: String) {
        store.clearDevice()
        chat = emptyList()
        results = emptyList(); searched = false
        stage = Stage.SETUP; message = msg
    }
}
