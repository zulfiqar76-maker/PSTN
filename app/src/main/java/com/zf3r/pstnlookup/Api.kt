package com.zf3r.pstnlookup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** HTTP result: [code] is 0 when the request never reached the server. */
data class ApiResponse(val code: Int, val json: JSONObject?, val networkError: String? = null) {
    val error: String? get() = json?.optString("error")?.takeIf { it.isNotEmpty() }
    val message: String? get() = json?.optString("message")?.takeIf { it.isNotEmpty() }
}

data class PstnResult(
    val billingAcctId: String,
    val mdn: String,
    val customerName: String,
    val billingAddr: String,
    val cellNumber: String,
    val csr: String,
    val userName: String,
    val middleware: String,
    val tagin: String,
    val msag: String,
) {
    /** Label/value pairs in the same order as the web page. */
    fun rows(): List<Pair<String, String>> = listOf(
        "Billing Account ID" to billingAcctId,
        "MDN" to mdn,
        "Customer Name" to customerName,
        "Billing Address" to billingAddr,
        "Cell Number" to cellNumber,
        "CSR" to csr,
        "User Name" to userName,
        "Middleware" to middleware,
        "TAGIN" to tagin,
        "MSAG" to msag,
    )
}

class Api(private val store: SecureStore) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    /** Null if the configured server URL is acceptable, else a message. */
    fun configProblem(): String? {
        val base = store.baseUrl
        if (!base.startsWith("https://", ignoreCase = true) || base.length < 12) {
            return "Server URL must start with https://"
        }
        return null
    }

    private fun url(endpoint: String): String {
        val base = store.baseUrl.trimEnd('/')
        val path = store.apiPath.trim().trim('/')
        return if (path.isEmpty()) "$base/$endpoint.php" else "$base/$path/$endpoint.php"
    }

    private suspend fun call(
        endpoint: String,
        body: JSONObject?,
        auth: Boolean,
    ): ApiResponse = withContext(Dispatchers.IO) {
        configProblem()?.let { return@withContext ApiResponse(0, null, it) }
        try {
            val rb = Request.Builder().url(url(endpoint)).header("Accept", "application/json")
            if (auth) {
                rb.header("X-Device-Id", store.deviceId ?: "")
                rb.header("X-Device-Secret", store.secret() ?: "")
            }
            if (body != null) rb.post(body.toString().toRequestBody(jsonType)) else rb.get()
            client.newCall(rb.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                val json = try { JSONObject(text) } catch (e: Exception) { null }
                ApiResponse(resp.code, json)
            }
        } catch (e: Exception) {
            ApiResponse(0, null, "Cannot reach the server. Check your connection and the server URL.")
        }
    }

    suspend fun register(usercell: String, deviceId: String, secret: String, deviceName: String): ApiResponse =
        call(
            "device_register",
            JSONObject()
                .put("usercell", usercell)
                .put("device_id", deviceId)
                .put("secret", secret)
                .put("device_name", deviceName),
            auth = false,
        )

    suspend fun status(): ApiResponse = call("device_status", null, auth = true)

    suspend fun bot(text: String): ApiResponse =
        call("bot", JSONObject().put("text", text), auth = true)

    suspend fun lookup(pstn: String): ApiResponse =
        call("pstn_lookup", JSONObject().put("pstn", pstn), auth = true)

    fun parseResults(json: JSONObject?): List<PstnResult> {
        val arr = json?.optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PstnResult(
                billingAcctId = o.optString("billing_acct_id"),
                mdn = o.optString("mdn"),
                customerName = o.optString("customer_name"),
                billingAddr = o.optString("billing_addr"),
                cellNumber = o.optString("cell_number"),
                csr = o.optString("csr"),
                userName = o.optString("user_name"),
                middleware = o.optString("middleware"),
                tagin = o.optString("tagin"),
                msag = o.optString("msag"),
            )
        }
    }
}
