package com.artesoft.brasspawn.online

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A process-local grant for the isolated Play review service. */
internal object ReviewSession {
    class Access internal constructor(internal val authorization: String)
    var access by mutableStateOf<Access?>(null)
        private set

    fun service(identity: DeviceIdentity, grant: Access) = OnlineApi(
        UrlConnectionTransport, "https://translate-api.wonek.com", identity.device, grant.authorization,
    )

    suspend fun open(context: Context, code: String) {
        val identity = DeviceIdentity(context, review = true)
        val grant = Access("Basic " + Base64.encodeToString("review:$code".toByteArray(), Base64.NO_WRAP))
        val api = service(identity, grant)
        api.login(null, identity.proof())
        access = grant
    }

    fun close() { access = null }
}
