package io.github.kaleb233.mcas.client

import com.mcas.core.api.Endpoints
import kotlinx.coroutines.runBlocking
import java.time.ZoneId

/** The API contract against the real server: the phone is a paired device, the other writer the web app. */
class RemoteApiContractIT : ApiContract() {
    override val phone: McasApi get() = device
    override val other: McasApi get() = web

    /** The published image counts days in UTC unless it is told otherwise. */
    override val zone: ZoneId get() = serverZone

    private companion object {
        val device: RemoteApi by lazy {
            runBlocking {
                val paired = Pairing().pair(TestServer.address, TrustMode.System, TestServer.web.pairingCode(), "Contract test", "test")
                RemoteApi(paired.address, paired.token, paired.trust)
            }
        }
        val web: McasApi by lazy { TestServer.web.asApi() }
        val serverZone: ZoneId by lazy { ZoneId.of(runBlocking { device.get(Endpoints.info) }.timeZone) }
    }
}
