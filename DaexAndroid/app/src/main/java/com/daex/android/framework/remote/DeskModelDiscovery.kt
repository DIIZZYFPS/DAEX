package com.daex.android.framework.remote

import com.daex.android.framework.desk.DeskAddress
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** Where the desktop's model can be used from this phone, or why it can't. */
sealed interface DeskModel {
    /** `endpoint` is the OpenAI-style `/v1` base to give [RemoteDaexService.initContext]. */
    data class Found(val endpoint: String, val name: String?, val contextTokens: Int?) : DeskModel
    data class Unavailable(val reason: String) : DeskModel
}

/**
 * Finds the desktop's model through the Portal (DAEX-Desk `docs/portal.md`, "The desktop's
 * model"): `GET /v1/model` at the saved Desk address answers with the endpoint the Portal lends
 * it on, behind the same pairing as the Desk link. A Portal from before lending (404) is
 * skipped for llama-server's own port, as the app did before.
 */
object DeskModelDiscovery {
    private const val HTTP_OK = 200
    private const val HTTP_NOT_FOUND = 404

    suspend fun discover(deskAddress: String, http: OkHttpClient): DeskModel = withContext(Dispatchers.IO) {
        val address = DeskAddress.parse(deskAddress)
            ?: return@withContext DeskModel.Unavailable("Set the desktop's address on the desk screen first.")
        val host = if (':' in address.host) "[${address.host}]" else address.host
        val request = Request.Builder().url("http://$host:${address.port}/v1/model").build()
        try {
            http.newCall(request).execute().use { response ->
                val body = response.body?.string()
                when (response.code) {
                    HTTP_OK -> found(body)
                    HTTP_NOT_FOUND -> RemoteDaexService.endpointFor(deskAddress)
                        ?.let { DeskModel.Found(it, null, null) }
                        ?: DeskModel.Unavailable("Set the desktop's address on the desk screen first.")
                    else -> DeskModel.Unavailable(
                        error(body) ?: "the desktop refused (${response.code})"
                    )
                }
            }
        } catch (e: IOException) {
            DeskModel.Unavailable("can't reach the desktop at ${address.host}: ${e.message ?: "no answer"}")
        }
    }

    private fun found(body: String?): DeskModel {
        val info = json(body) ?: return DeskModel.Unavailable("the desktop's answer made no sense")
        val base = info.text("base")?.takeUnless { info.get("ready")?.asBoolean == false }
        val context = info.get("n_ctx")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt
        return base?.let { DeskModel.Found(it.trimEnd('/'), info.text("name") ?: info.text("model"), context) }
            ?: DeskModel.Unavailable(info.text("error") ?: "the desktop's model isn't running")
    }

    private fun error(body: String?): String? = json(body)?.text("error")

    private fun json(body: String?): JsonObject? =
        runCatching { JsonParser.parseString(body.orEmpty()).asJsonObject }.getOrNull()

    private fun JsonObject.text(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
}
