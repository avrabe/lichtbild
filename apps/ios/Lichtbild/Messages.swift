import AuthenticationServices
import LichtbildKit

/// What went wrong, in words for the person holding the phone.
func explain(_ e: Error) -> String {
    if let a = e as? ApiError {
        switch a {
        case .untrusted:
            return "This phone does not trust the server's certificate. Ask whoever runs the server for a trusted certificate."
        case .unreachable:
            return "The server can't be reached. Check that you are at home or that the VPN is on."
        case .signedOut:
            return "You were signed out. Sign in again."
        case .notLichtbild:
            return "That address doesn't answer like a lichtbild server."
        case .http(let code, let text):
            switch code {
            case 403: return "This account has no photo library on this server."
            case 429: return "Too many sign-ins at once. Try again in a moment."
            case 502: return "The house login service can't be reached. Try again in a moment."
            default: return text.isEmpty ? "The server answered with an error (\(code))." : text.prefix(1).uppercased() + text.dropFirst()
            }
        }
    }
    if let w = e as? ASWebAuthenticationSessionError, w.code == .canceledLogin {
        return "Sign-in cancelled."
    }
    return e.localizedDescription
}
