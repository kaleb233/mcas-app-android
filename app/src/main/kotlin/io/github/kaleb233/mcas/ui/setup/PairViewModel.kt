package io.github.kaleb233.mcas.ui.setup

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mcas.core.PairingLink
import com.mcas.core.api.InfoDto
import io.github.kaleb233.mcas.AppGraph
import io.github.kaleb233.mcas.client.McasException
import io.github.kaleb233.mcas.client.Problem
import io.github.kaleb233.mcas.client.ServerAddress
import io.github.kaleb233.mcas.client.TrustMode
import io.github.kaleb233.mcas.data.StoredPairing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** The pairing form; [info] is set once the server at the address answered – the confirmation step. */
@Serializable
data class PairForm(
    val https: Boolean = true,
    val address: String = "",
    val code: String = "",
    val deviceName: String = "",
    val skipCertificateCheck: Boolean = false,
    /** Came from a pairing link: the address is prefilled, never trusted blindly. */
    val fromLink: Boolean = false,
)

data class PairUiState(
    val form: PairForm,
    val busy: Boolean = false,
    val problem: Problem? = null,
    val addressInvalid: Boolean = false,
    val codeMissing: Boolean = false,
    /** Step 2: the server that answered, to confirm before the code is spent. */
    val confirm: InfoDto? = null,
    val confirmAddress: ServerAddress? = null,
    /** Paired at the server, but the phone could not store the pairing (Keystore): pair again with a new code. */
    val storeFailed: Boolean = false,
    /** The data comes to this phone as well (ADR 0022); it is loaded after pairing. */
    val sync: Boolean = false,
    /** This phone has data of its own: pairing alone does nothing with it. */
    val joins: Boolean = false,
    val done: Boolean = false,
)

/**
 * Pairing in two steps: check the address (`GET /api/info`), show what answered, then exchange the code for a token.
 * A link never pairs on its own and never switches the certificate check off. With [sync], the phone keeps the data as
 * well, so the server has to be one that syncs. A phone that syncs already is paired again: it goes on with its data. One
 * that keeps its data to itself goes on doing so, too; after pairing, the page for joining both follows.
 */
class PairViewModel(private val graph: AppGraph, private val handle: SavedStateHandle, defaultDeviceName: String, sync: Boolean = false) : ViewModel() {
    private val again = graph.sync != null
    private val joins = graph.standalone
    private val needsSync = sync || again || joins
    private val _state = MutableStateFlow(
        PairUiState(
            handle.get<String>(FORM)?.let { kotlinx.serialization.json.Json.decodeFromString(PairForm.serializer(), it) } ?: PairForm(deviceName = defaultDeviceName),
            sync = sync && !again && !joins,
            joins = joins,
        ),
    )
    val state: StateFlow<PairUiState> = _state.asStateFlow()

    fun edit(change: (PairForm) -> PairForm) {
        if (_state.value.busy) return
        val form = change(_state.value.form)
        handle[FORM] = kotlinx.serialization.json.Json.encodeToString(PairForm.serializer(), form)
        _state.update {
            it.copy(form = form, problem = null, addressInvalid = false, codeMissing = false, confirm = null, confirmAddress = null, storeFailed = false)
        }
    }

    /** A `mcas://pair` link: fills address and code; the person still confirms. Each link counts once. */
    fun useLink(link: PairingLink) {
        if (handle.get<String>(LINK) == link.toUri()) return
        handle[LINK] = link.toUri()
        val address = ServerAddress.parse(link.serverUrl) ?: return
        edit { it.copy(https = address.https, address = address.withoutScheme, code = link.code, fromLink = true, skipCertificateCheck = false) }
        check()
    }

    private fun address(form: PairForm) = ServerAddress.parse(form.address, form.https)

    private fun trust(form: PairForm, address: ServerAddress) =
        if (address.https && form.skipCertificateCheck) TrustMode.AcceptAny else TrustMode.System

    /** Step 1. */
    fun check() {
        val form = _state.value.form
        val address = address(form)
        if (address == null || form.code.isBlank()) {
            _state.update { it.copy(addressInvalid = address == null, codeMissing = form.code.isBlank()) }
            return
        }
        _state.update { it.copy(busy = true, problem = null) }
        viewModelScope.launch {
            try {
                val info = graph.pairing.check(address, trust(form, address), needsSync)
                _state.update { it.copy(busy = false, confirm = info, confirmAddress = address) }
            } catch (e: McasException) {
                _state.update { it.copy(busy = false, problem = e.problem) }
            }
        }
    }

    /** Step 2: spends the code. */
    fun pair() {
        val current = _state.value
        val address = current.confirmAddress ?: return
        val form = current.form
        _state.update { it.copy(busy = true, problem = null, storeFailed = false) }
        viewModelScope.launch {
            val paired = try {
                graph.pairing.pair(address, trust(form, address), form.code, form.deviceName.ifBlank { DEFAULT_NAME }, graph.appVersion)
            } catch (e: McasException) {
                _state.update { it.copy(busy = false, problem = e.problem, confirm = null, confirmAddress = null) }
                return@launch
            }
            try {
                graph.session.paired(StoredPairing.of(paired, form.deviceName.ifBlank { DEFAULT_NAME }, graph.clock(), sync = needsSync))
                handle.remove<String>(FORM)
                _state.update { it.copy(busy = false, done = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, storeFailed = true, confirm = null, confirmAddress = null) }
            }
        }
    }

    fun back() = _state.update { it.copy(confirm = null, confirmAddress = null, problem = null) }

    private companion object {
        const val FORM = "form"
        const val LINK = "link"
        const val DEFAULT_NAME = "Android"
    }
}
