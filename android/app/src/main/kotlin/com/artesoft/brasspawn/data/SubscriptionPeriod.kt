package com.artesoft.brasspawn.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.format.DateTimeParseException

internal const val boardServiceUrl = "https://wpaqi7buvesqegduuamwnwxqmq0mgjut.lambda-url.eu-central-1.on.aws"
internal data class SubscriptionPeriod(val plan: Plan?, val end: Instant)

/** Play supplies the base plan and actual renewal date to the server-side receipt verifier. */
internal suspend fun readSubscriptionPeriod(token: String): SubscriptionPeriod? = withContext(Dispatchers.IO) {
    val connection = URL("$boardServiceUrl/subscription").openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 8000
        connection.readTimeout = 12000
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.bufferedWriter().use { it.write(JSONObject().put("playPurchaseToken", token).toString()) }
        if (connection.responseCode != 200) return@withContext null
        val body = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val plan = Plan.entries.find { it.basePlan == body.optString("basePlanId") }
        SubscriptionPeriod(plan, Instant.parse(body.getString("expiryTime")))
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    } catch (_: DateTimeParseException) {
        null
    } finally {
        connection.disconnect()
    }
}
