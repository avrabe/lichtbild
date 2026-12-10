package eu.pulseengine.lichtbild.ui

import eu.pulseengine.lichtbild.data.ApiError

/** What went wrong, in words for the person holding the phone. */
fun explain(e: Throwable): String = when (e) {
    is ApiError.Untrusted ->
        "This phone does not trust the server's certificate. Ask whoever runs the server " +
            "for a trusted certificate, or install the house certificate on this phone."
    is ApiError.Unreachable ->
        "The server can't be reached. Check that you are at home or that the VPN is on."
    is ApiError.SignedOut -> "You were signed out. Sign in again."
    is ApiError.NotLichtbild -> "That address doesn't answer like a lichtbild server."
    is ApiError.Http -> when (e.code) {
        403 -> "This account has no photo library on this server."
        404 -> e.error.ifEmpty { "Not found." }.replaceFirstChar { it.uppercase() }
        429 -> "Too many sign-ins at once. Try again in a moment."
        502 -> "The house login service can't be reached. Try again in a moment."
        else -> e.error.ifEmpty { "The server answered with an error (${e.code})." }
            .replaceFirstChar { it.uppercase() }
    }
    else -> e.message ?: "Something went wrong."
}
