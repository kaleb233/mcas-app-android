package io.github.kaleb233.mcas.ui

import android.content.res.Resources
import com.mcas.core.api.API_VERSION
import io.github.kaleb233.mcas.R
import io.github.kaleb233.mcas.client.LocalReason
import io.github.kaleb233.mcas.client.Problem

/** Title and explanation of a [Problem], in words a person can act on (no stack traces, no HTTP jargon). */
data class ProblemText(val title: String, val text: String?)

/** [writing]: the failed call was a change, so an unknown outcome needs the "send again" explanation. */
fun problemText(problem: Problem, res: Resources, offline: Boolean = false, writing: Boolean = false): ProblemText {
    fun t(id: Int, vararg args: Any) = res.getString(id, *args)
    if (offline && problem !is Problem.Server && problem !is Problem.Local) return ProblemText(t(R.string.problem_offline_title), t(R.string.problem_offline_text))
    return when (problem) {
        Problem.HostNotFound -> ProblemText(t(R.string.problem_host_title), t(R.string.problem_host_text))
        Problem.Unreachable -> ProblemText(t(R.string.problem_unreachable_title), t(R.string.problem_unreachable_text))
        is Problem.Timeout ->
            if (problem.outcomeUnknown) ProblemText(t(R.string.problem_timeout_title), t(if (writing) R.string.problem_unknown_text else R.string.problem_timeout_text))
            else ProblemText(t(R.string.problem_unreachable_title), t(R.string.problem_unreachable_text))
        Problem.ConnectionLost -> ProblemText(t(R.string.problem_lost_title), if (writing) t(R.string.problem_unknown_text) else null)
        Problem.CertificateUntrusted -> ProblemText(t(R.string.problem_cert_untrusted_title), t(R.string.problem_cert_untrusted_text))
        Problem.CertificateNameMismatch -> ProblemText(t(R.string.problem_cert_name_title), t(R.string.problem_cert_name_text))
        Problem.TlsFailed -> ProblemText(t(R.string.problem_tls_title), t(R.string.problem_tls_text))
        Problem.CleartextBlocked -> ProblemText(t(R.string.problem_cleartext_title), t(R.string.problem_cleartext_text))
        is Problem.Redirected ->
            if (problem.toHttps) ProblemText(t(R.string.problem_redirect_https_title), t(R.string.problem_redirect_https_text))
            else ProblemText(t(R.string.problem_redirect_title), t(R.string.problem_redirect_text, problem.location ?: "–"))
        is Problem.NotMcas -> ProblemText(t(R.string.problem_not_mcas_title), t(R.string.problem_not_mcas_text, problem.status))
        is Problem.Incompatible ->
            if (problem.apiVersion > API_VERSION) ProblemText(t(R.string.problem_app_old_title), t(R.string.problem_app_old_text))
            else ProblemText(t(R.string.problem_server_old_title), t(R.string.problem_server_old_text, problem.serverVersion, problem.needed))
        Problem.NeedsSetup -> ProblemText(t(R.string.problem_setup_title), t(R.string.problem_setup_text))
        is Problem.Unreadable -> ProblemText(t(R.string.problem_unreadable_title), t(R.string.problem_unreadable_text))
        is Problem.Local -> when (problem.reason) {
            LocalReason.StorageFull -> ProblemText(t(R.string.problem_local_full_title), t(R.string.problem_local_full_text))
            LocalReason.Failed -> ProblemText(t(R.string.problem_local_failed_title), t(R.string.problem_local_failed_text))
            LocalReason.Damaged -> ProblemText(t(R.string.problem_local_damaged_title), t(R.string.problem_local_damaged_text))
            LocalReason.NewerApp -> ProblemText(t(R.string.problem_app_old_title), t(R.string.problem_local_newer_text))
        }
        is Problem.Server -> when {
            problem.pairingInvalid -> ProblemText(t(R.string.pairing_invalid_title), t(R.string.pairing_invalid_text))
            problem.status >= 500 -> ProblemText(t(R.string.problem_server_error_title), if (writing) t(R.string.problem_unknown_text) else null)
            else -> ProblemText(errorText(problem, res), null)
        }
    }
}

/** The server's error code in the web app's words (`errors.<code>` there, `error_<code>` here). */
fun errorText(problem: Problem.Server, res: Resources): String {
    val id = ERROR_TEXTS[problem.code] ?: return res.getString(R.string.error_generic)
    return if (problem.code == "validation") res.getString(id, problem.message ?: "–") else res.getString(id)
}

private val ERROR_TEXTS = mapOf(
    "validation" to R.string.error_validation,
    "bad_request" to R.string.error_generic,
    "stale" to R.string.error_stale,
    "in_use" to R.string.error_in_use,
    "not_found" to R.string.error_not_found,
    "csrf" to R.string.error_csrf,
    "invalid_code" to R.string.error_invalid_code,
    "rate_limited" to R.string.error_rate_limited,
    "device_forbidden" to R.string.error_device_forbidden,
    "device_revoked" to R.string.error_device_revoked,
    "device_only" to R.string.error_device_only,
    "id_conflict" to R.string.error_id_conflict,
    "deleted" to R.string.error_deleted,
    "storage_full" to R.string.error_storage_full,
    "schedule_overlap" to R.string.error_schedule_overlap,
    "trial_overlap" to R.string.error_trial_overlap,
    "trial_plan" to R.string.error_trial_plan,
    "safety_confirmation_required" to R.string.error_safety_confirmation_required,
)
