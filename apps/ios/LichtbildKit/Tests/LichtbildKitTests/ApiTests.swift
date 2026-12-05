import Foundation
import Testing
@testable import LichtbildKit

// rivet: verifies REQ-APP-001

/// Answers every request of its session with the next queued response and
/// records what was asked.
final class Stub: URLProtocol, @unchecked Sendable {
    nonisolated(unsafe) static var answers: [(Int, String)] = []
    nonisolated(unsafe) static var seen: [URLRequest] = []
    nonisolated(unsafe) static var bodies: [Data] = []
    nonisolated(unsafe) static var fail: URLError?

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func startLoading() {
        Stub.seen.append(request)
        Stub.bodies.append(request.httpBody ?? request.httpBodyStream.map(readAll) ?? Data())
        if let f = Stub.fail {
            client?.urlProtocol(self, didFailWithError: f)
            return
        }
        let (code, body) = Stub.answers.removeFirst()
        let res = HTTPURLResponse(url: request.url!, statusCode: code, httpVersion: nil, headerFields: nil)!
        client?.urlProtocol(self, didReceive: res, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
    override func stopLoading() {}

    static func session(_ answers: [(Int, String)], fail: URLError? = nil) -> URLSession {
        Stub.answers = answers
        Stub.seen = []
        Stub.bodies = []
        Stub.fail = fail
        let c = URLSessionConfiguration.ephemeral
        c.protocolClasses = [Stub.self]
        return URLSession(configuration: c)
    }
}

func readAll(_ s: InputStream) -> Data {
    s.open()
    defer { s.close() }
    var d = Data()
    var buf = [UInt8](repeating: 0, count: 4096)
    while s.hasBytesAvailable {
        let n = s.read(&buf, maxLength: buf.count)
        if n <= 0 { break }
        d.append(buf, count: n)
    }
    return d
}

let base = "https://photos.example/lichtbild"

// One suite, run in order: the stub's state is shared.
@Suite(.serialized)
struct ApiTests {
    @Test func theTokenGoesOnlyAsABearerHeader() async throws {
        let s = Stub.session([(200, #"{"name":"p1","libraries":["p1"]}"#)])
        let me = try await Api(server: base, session: s, token: "tok").me()
        #expect(me.libraries == ["p1"])
        let r = Stub.seen[0]
        #expect(r.url?.path == "/lichtbild/api/v1/me")
        #expect(r.value(forHTTPHeaderField: "Authorization") == "Bearer tok")
        #expect(r.value(forHTTPHeaderField: "Cookie") == nil)
    }

    @Test func aTimelinePageCarriesTheCursorAndUnknownFieldsAreIgnored() async throws {
        let s = Stub.session([(200, """
            {"items":[{"id":7,"library":"p1","taken":"2024-07-06T10:00:00","kind":"photo",
             "thumb":"thumb/7?h=x","full":"original/7","new_field":1,"duration_ms":null}],
             "next":{"before":"2024-07-06T10:00:00","id":7}}
            """)])
        let page = try await Api(server: base, session: s, token: "t")
            .timeline(Next(before: "2024-08-01T00:00:00", id: 9))
        #expect(page.items.first?.id == 7)
        #expect(page.items.first?.month == "2024-07")
        #expect(page.next == Next(before: "2024-07-06T10:00:00", id: 7))
        let q = URLComponents(url: Stub.seen[0].url!, resolvingAgainstBaseURL: false)!.queryItems!
        #expect(q.first { $0.name == "before" }?.value == "2024-08-01T00:00:00")
        #expect(q.first { $0.name == "id" }?.value == "9")
    }

    @Test func signingInPostsTheCodeVerifierAndNonceSalt() async throws {
        let s = Stub.session([(200, #"{"token":"abc","name":"p1","expires":1767225600}"#)])
        let a = try await Api(server: base, session: s)
            .signIn(code: "c0de", verifier: String(repeating: "v", count: 43), salt: "salt-1234567890123456789")
        #expect(a.token == "abc")
        #expect(Stub.seen[0].httpMethod == "POST")
        let body = try JSONDecoder().decode([String: String].self, from: Stub.bodies[0])
        #expect(body["code"] == "c0de")
        #expect(body["nonce_salt"] == "salt-1234567890123456789")
        #expect(Stub.seen[0].value(forHTTPHeaderField: "Authorization") == nil)
    }

    @Test func memoriesAndDetailsDecodeWithMissingFields() async throws {
        let api = Api(server: base, session: Stub.session([
            (200, #"{"on_this_day":[{"id":1,"library":"p1","thumb":"thumb/1","full":"full/1"}],"birthdays":[{"id":7,"name":"Ada"}],"libraries":[]}"#),
            (200, #"{"item":{"id":1,"library":"p1","thumb":"t","full":"f"},"faces":[{"face":"face/1/0"}],"things":[{"name":"dog","count":2}],"transcript":[{"start":1.5,"text":"hello"}]}"#),
        ]))
        let h = try await api.home()
        #expect(h.on_this_day?.first?.id == 1)
        #expect(h.birthdays?.first?.name == "Ada")
        let d = try await api.item(1)
        #expect(d.faces?.first?.person == nil)
        #expect(d.things?.first?.count == 2)
        #expect(d.transcript?.first?.end == nil)
        #expect(Stub.seen.map { $0.url!.path } == ["/lichtbild/api/v1/home", "/lichtbild/api/v1/items/1"])
    }

    @Test func organisingSendsTheIdsAndTheChange() async throws {
        let api = Api(server: base, session: Stub.session([
            (200, #"{"changed":2}"#), (200, #"{"id":5}"#), (204, ""), (200, #"{"items":[]}"#),
        ]), token: "t")
        let c = try await api.setFav([3, 4], true)
        #expect(c.changed == 2)
        let a = try await api.newAlbum("Crews", [3])
        #expect(a.id == 5)
        try await api.changeAlbum(5, shared: true)
        _ = try await api.days(from: "2024-07-01", to: "2024-07-03")
        #expect(Stub.seen.map { $0.httpMethod! } == ["POST", "POST", "PATCH", "GET"])
        let fav = try JSONSerialization.jsonObject(with: Stub.bodies[0]) as! [String: Any]
        #expect(fav["ids"] as? [Int] == [3, 4])
        #expect(fav["fav"] as? Bool == true)
        let album = try JSONSerialization.jsonObject(with: Stub.bodies[1]) as! [String: Any]
        #expect(album["name"] as? String == "Crews")
        let patch = try JSONSerialization.jsonObject(with: Stub.bodies[2]) as! [String: Any]
        #expect(patch.keys.sorted() == ["shared"])
        #expect(Stub.seen[3].url!.query == "from=2024-07-01&to=2024-07-03")
    }

    @Test func a401WithATokenMeansSignedOut() async {
        let s = Stub.session([(401, #"{"error":"sign in first"}"#)])
        await #expect(throws: ApiError.signedOut) {
            try await Api(server: base, session: s, token: "old").me()
        }
    }

    @Test func anErrorAnswerKeepsItsText() async {
        let s = Stub.session([(403, #"{"error":"no library for this account"}"#)])
        await #expect(throws: ApiError.http(403, "no library for this account")) {
            try await Api(server: base, session: s).signIn(code: "c", verifier: "v", salt: "n")
        }
    }

    @Test func somethingElseThanLichtbildIsToldApart() async {
        let s = Stub.session([(200, #"{"app":"other","version":"1","api":1}"#), (200, "<html>a router</html>")])
        await #expect(throws: ApiError.notLichtbild) { try await Api(server: base, session: s).info() }
        await #expect(throws: ApiError.notLichtbild) { try await Api(server: base, session: s).info() }
    }

    @Test func certificateFailuresAreToldApartFromNetworkFailures() async {
        let bad = Stub.session([], fail: URLError(.serverCertificateUntrusted))
        await #expect {
            try await Api(server: base, session: bad).info()
        } throws: { e in
            if case .untrusted = e as? ApiError { true } else { false }
        }
        let gone = Stub.session([], fail: URLError(.cannotConnectToHost))
        await #expect {
            try await Api(server: base, session: gone).info()
        } throws: { e in
            if case .unreachable = e as? ApiError { true } else { false }
        }
    }
}

@Test func theNonceBindsTheServerAddressAsTheServerComputesIt() throws {
    // Same vector as auth::tests::the_app_nonce_binds_the_server_address
    // and the Android app's ApiTest.
    let salt = "salt-of-the-app-0123456789"
    let v = "4dceafdd1b79909b82e043a9a8757e8f225894b299fd144541923665af6da27f"
    let server = try #require(normalizeServer("HTTPS://Photos.Example:443/lichtbild/"))
    #expect(appNonce(server: server, salt: salt) == v)
    #expect(appNonce(server: "https://photos.example/other", salt: salt) != v)
    let a = newSalt()
    #expect(a.count == 32)
    #expect(a != newSalt())
    let p = Pkce()
    #expect(p.verifier.count == 43)
    #expect(p.challenge.count == 43)
}

@Test func thePkceChallengeIsS256OfTheVerifier() {
    // RFC 7636 appendix B.
    #expect(Pkce.challenge(for: "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
        == "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
}

@Test func typedAddressesBecomeHttpsBaseUrls() {
    #expect(normalizeServer("photos.example/lichtbild/") == "https://photos.example/lichtbild")
    #expect(normalizeServer(" https://photos.example:8443/x ") == "https://photos.example:8443/x")
    #expect(normalizeServer("https://photos.example/") == "https://photos.example")
    #expect(normalizeServer("http://photos.example") == nil)
    #expect(normalizeServer("http://localhost:8080") == nil)
    #expect(normalizeServer("http://localhost:8080/", devHost: "localhost") == "http://localhost:8080")
    #expect(normalizeServer("http://other.example", devHost: "localhost") == nil)
    #expect(normalizeServer("") == nil)
    #expect(normalizeServer("not a host") == nil)
    #expect(mediaURL("https://h/l", "thumb/1?h=a")?.absoluteString == "https://h/l/thumb/1?h=a")
}

@Test func onlyTheTxtUrlCountsInAnAnnouncement() {
    #expect(urlFromTxt(["url": Data("https://photos.example/lichtbild".utf8), "api": Data("1".utf8)])
        == "https://photos.example/lichtbild")
    #expect(urlFromTxt(["api": Data("1".utf8)]) == nil)
    #expect(urlFromTxt(["url": Data("http://plain.example".utf8)]) == nil)
    #expect(urlFromTxt(["url": nil]) == nil)
}
