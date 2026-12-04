package eu.pulseengine.lichtbild.data

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues

/**
 * Sign-in at the house provider as a native app (REQ-AUTH-004): AppAuth
 * opens the provider in the system browser with PKCE, a state and a nonce;
 * the code that comes back goes to the server, which exchanges it. The app
 * never holds the provider's tokens.
 */
object Login {
    /** The provider's endpoints, from its discovery document. */
    suspend fun configuration(issuer: String): AuthorizationServiceConfiguration =
        suspendCancellableCoroutine { cont ->
            AuthorizationServiceConfiguration.fetchFromIssuer(issuer.toUri()) { cfg, ex ->
                when {
                    cfg != null -> cont.resume(cfg)
                    else -> cont.resumeWithException(
                        ex?.cause?.let { c -> if (isTlsTrust(c)) ApiError.Untrusted(c) else ApiError.Unreachable(c) }
                            ?: ApiError.Unreachable(ex ?: Exception("no configuration")),
                    )
                }
            }
        }

    /**
     * The request to start; AppAuth makes the PKCE verifier and state, the
     * nonce is [appNonce] of the server the code will go to.
     */
    fun request(cfg: AuthorizationServiceConfiguration, login: LoginInfo, nonce: String): AuthorizationRequest =
        AuthorizationRequest.Builder(cfg, login.client_id, ResponseTypeValues.CODE, login.redirect_uri.toUri())
            .setScopes(login.scopes)
            .setNonce(nonce)
            .setPrompt("select_account")
            .build()

    fun intent(context: Context, request: AuthorizationRequest): Intent =
        AuthorizationService(context).getAuthorizationRequestIntent(request)

    /**
     * The code from the browser's answer. AppAuth has already checked that
     * the state matches the request. Throws when the person cancelled or
     * the provider refused.
     */
    fun code(data: Intent?): String {
        val ex = data?.let { AuthorizationException.fromIntent(it) }
        if (ex != null) throw ApiError.Http(401, ex.errorDescription ?: ex.error ?: "sign-in failed")
        val res = data?.let { AuthorizationResponse.fromIntent(it) }
            ?: throw ApiError.Http(401, "sign-in cancelled")
        return res.authorizationCode ?: throw ApiError.Http(401, "no code")
    }
}
