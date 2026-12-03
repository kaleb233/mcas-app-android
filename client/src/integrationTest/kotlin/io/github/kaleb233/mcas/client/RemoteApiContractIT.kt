package io.github.kaleb233.mcas.client

import kotlinx.coroutines.runBlocking

/** The API contract against the real server: the phone is a paired device, the other writer the web app. */
class RemoteApiContractIT : ApiContract() {
    override val phone: McasApi get() = device
    override val other: McasApi get() = web

    private companion object {
        val device: RemoteApi by lazy {
            runBlocking {
                val paired = Pairing().pair(TestServer.address, TrustMode.System, TestServer.web.pairingCode(), "Contract test", "test")
                RemoteApi(paired.address, paired.token, paired.trust)
            }
        }
        val web: McasApi by lazy { TestServer.web.asApi() }
    }
}
