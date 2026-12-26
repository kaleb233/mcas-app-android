package io.github.kaleb233.mcas.ui.setup

import androidx.lifecycle.SavedStateHandle
import com.mcas.core.PairingLink
import com.mcas.core.api.API_REVISION
import com.mcas.core.api.Endpoints
import com.mcas.core.api.PairInput
import com.mcas.core.api.PairResultDto
import com.mcas.core.api.UserDto
import io.github.kaleb233.mcas.FakeApi
import io.github.kaleb233.mcas.MainDispatcherRule
import io.github.kaleb233.mcas.MemoryPairingStore
import io.github.kaleb233.mcas.appScope
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.TrustMode
import io.github.kaleb233.mcas.data.SessionState
import io.github.kaleb233.mcas.syncGraph
import io.github.kaleb233.mcas.testGraph
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule

@OptIn(ExperimentalCoroutinesApi::class)
class PairViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val api = FakeApi()
    private val store = MemoryPairingStore()

    @Test
    fun `address and code are checked before anything is sent`() = runTest {
        val vm = PairViewModel(testGraph(api, appScope(), store), SavedStateHandle(), "Pixel 9")
        vm.edit { it.copy(address = "nas local", code = "") }
        vm.check()
        assertTrue(vm.state.value.addressInvalid)
        assertTrue(vm.state.value.codeMissing)
        assertEquals(emptyList(), api.calls)
    }

    @Test
    fun `the server is shown before the code is spent, then the pairing is stored`() = runTest {
        api.on(Endpoints.pair) { PairResultDto("device-9", "not-a-token", UserDto("user-1", "tester"), FakeApi.INFO) }
        val graph = testGraph(api, appScope(), store)
        graph.session.load()
        val vm = PairViewModel(graph, SavedStateHandle(), "Pixel 9")
        vm.edit { it.copy(https = false, address = "192.168.1.20:8420", code = "abcd-efgh") }
        vm.check()
        advanceUntilIdle()
        assertEquals("0.0.13", vm.state.value.confirm?.version)
        assertEquals(emptyList(), api.callsTo(Endpoints.pair), "nothing spent yet")

        vm.pair()
        advanceUntilIdle()
        assertEquals("ABCDEFGH", (api.callsTo(Endpoints.pair).single().input as PairInput).code)
        assertEquals("http://192.168.1.20:8420", store.stored?.baseUrl)
        assertEquals("device-9", store.stored?.deviceId)
        assertEquals(TrustMode.System, store.stored?.trust)
        assertIs<SessionState.Ready>(graph.session.state.value)
    }

    @Test
    fun `a link fills the form and checks, but never pairs or switches the certificate check off`() = runTest {
        val vm = PairViewModel(testGraph(api, appScope(), store), SavedStateHandle(), "Pixel 9")
        vm.edit { it.copy(skipCertificateCheck = true) }
        vm.useLink(PairingLink("https://mcas.example.org", "ABCD2345"))
        advanceUntilIdle()
        val form = vm.state.value.form
        assertEquals("mcas.example.org", form.address)
        assertTrue(form.https)
        assertFalse(form.skipCertificateCheck)
        assertTrue(form.fromLink)
        assertEquals("https://mcas.example.org", vm.state.value.confirmAddress?.baseUrl)
        assertEquals(emptyList(), api.callsTo(Endpoints.pair))
        assertNull(store.stored)
    }

    @Test
    fun `a pairing the phone cannot store is reported, not a crash`() = runTest {
        api.on(Endpoints.pair) { PairResultDto("device-9", "not-a-token", UserDto("user-1", "tester"), FakeApi.INFO) }
        val failing = object : io.github.kaleb233.mcas.data.PairingStore {
            override suspend fun load() = null

            override suspend fun save(pairing: io.github.kaleb233.mcas.data.StoredPairing) = throw java.security.KeyStoreException("no key")

            override suspend fun clear() = Unit
        }
        val graph = testGraph(api, appScope(), failing)
        graph.session.load()
        val vm = PairViewModel(graph, SavedStateHandle(), "Pixel 9")
        vm.edit { it.copy(address = "mcas.example.org", code = "ABCD-EFGH") }
        vm.check()
        advanceUntilIdle()
        vm.pair()
        advanceUntilIdle()
        assertTrue(vm.state.value.storeFailed)
        assertEquals(SessionState.NotSetUp, graph.session.state.value)
    }

    @Test
    fun `the same link is applied only once`() = runTest {
        val handle = SavedStateHandle()
        val vm = PairViewModel(testGraph(api, appScope(), store), handle, "Pixel 9")
        val link = PairingLink("https://mcas.example.org", "ABCD2345")
        vm.useLink(link)
        advanceUntilIdle()
        vm.edit { it.copy(skipCertificateCheck = true) }
        vm.useLink(link)
        advanceUntilIdle()
        assertTrue(vm.state.value.form.skipCertificateCheck, "a link seen again (e.g. after rotation) does not reset the form")
    }

    @Test
    fun `a refused code shows the reason and returns to the form`() = runTest {
        api.on(Endpoints.pair) { McasException(Problem.Server(400, "invalid_code")) }
        val vm = PairViewModel(testGraph(api, appScope(), store), SavedStateHandle(), "Pixel 9")
        vm.edit { it.copy(address = "mcas.example.org", code = "ABCD-EFGH") }
        vm.check()
        advanceUntilIdle()
        vm.pair()
        advanceUntilIdle()
        assertEquals(Problem.Server(400, "invalid_code"), vm.state.value.problem)
        assertNull(vm.state.value.confirm)
        assertNull(store.stored)
    }

    @Test
    fun `a phone with data of its own is only paired, and only with a server that syncs`() = runTest {
        val folder = java.nio.file.Files.createTempDirectory("mcas-pair").toFile()
        api.on(Endpoints.pair) { PairResultDto("device-9", "not-a-token", UserDto("user-1", "tester"), FakeApi.INFO) }
        val graph = syncGraph(folder, api, appScope(), store)
        graph.session.load()
        assertNull(graph.session.startStandalone())
        val vm = PairViewModel(graph, SavedStateHandle(), "Pixel 9")
        assertEquals(true to false, vm.state.value.joins to vm.state.value.sync)
        vm.edit { it.copy(address = "mcas.example.org", code = "abcd-efgh") }
        vm.check()
        advanceUntilIdle()
        assertIs<Problem.Incompatible>(vm.state.value.problem, "it could never join them")

        api.on(Endpoints.info) { FakeApi.INFO.copy(apiRevision = API_REVISION) }
        vm.check()
        advanceUntilIdle()
        vm.pair()
        advanceUntilIdle()
        assertTrue(vm.state.value.done && graph.standalone)
        assertTrue(store.stored!!.waiting)
        assertEquals(emptyList(), api.callsTo(Endpoints.syncChanges))
        graph.session.connection!!.close()
        folder.deleteRecursively()
    }
}
