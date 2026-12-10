package eu.pulseengine.lichtbild.data

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

// rivet: verifies REQ-APP-001
class ApiTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient()

    @Before
    fun start() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun stop() = server.close()

    private fun base() = server.url("/lichtbild").toString().trimEnd('/')

    private fun answer(code: Int, body: String) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun the_token_goes_only_as_a_bearer_header() = runTest {
        answer(200, """{"name":"p1","libraries":["p1"]}""")
        val me = Api(base(), http, "tok").me()
        assertEquals(listOf("p1"), me.libraries)
        val req = server.takeRequest()
        assertEquals("/lichtbild/api/v1/me", req.url.encodedPath)
        assertEquals("Bearer tok", req.headers["Authorization"])
        assertNull(req.headers["Cookie"])
    }

    @Test
    fun a_timeline_page_carries_the_cursor_and_unknown_fields_are_ignored() = runTest {
        answer(
            200,
            """{"items":[{"id":7,"library":"p1","taken":"2024-07-06T10:00:00","kind":"photo",
               "thumb":"thumb/7?h=x","full":"original/7","new_field":1}],
               "next":{"before":"2024-07-06T10:00:00","id":7}}""",
        )
        val page = Api(base(), http, "t").timeline(Next("2024-08-01T00:00:00", 9))
        assertEquals(7L, page.items.single().id)
        assertEquals("2024-07", page.items.single().month)
        assertEquals(Next("2024-07-06T10:00:00", 7), page.next)
        val req = server.takeRequest()
        assertEquals("2024-08-01T00:00:00", req.url.queryParameter("before"))
        assertEquals("9", req.url.queryParameter("id"))
    }

    @Test
    fun signing_in_posts_the_code_verifier_and_nonce() = runTest {
        answer(200, """{"token":"abc","name":"p1","expires":1767225600}""")
        val s = Api(base(), http, null).signIn("c0de", "v".repeat(43), "salt-1234567890123456789")
        assertEquals("abc", s.token)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        val body = req.body!!.utf8()
        assertTrue(body, body.contains("\"code\":\"c0de\"") && body.contains("\"nonce_salt\":\"salt-1234567890123456789\""))
        assertNull(req.headers["Authorization"])
    }

    @Test
    fun a_401_with_a_token_means_signed_out() = runTest {
        answer(401, """{"error":"sign in first"}""")
        try {
            Api(base(), http, "old").me()
            fail("no error")
        } catch (e: ApiError.SignedOut) {
            // expected
        }
    }

    @Test
    fun an_error_answer_keeps_its_text() = runTest {
        answer(403, """{"error":"no library for this account"}""")
        try {
            Api(base(), http, null).signIn("c", "v".repeat(43), "n")
            fail("no error")
        } catch (e: ApiError.Http) {
            assertEquals(403, e.code)
            assertEquals("no library for this account", e.error)
        }
    }

    @Test
    fun something_else_than_lichtbild_is_told_apart() = runTest {
        answer(200, """{"app":"other","version":"1","api":1}""")
        try {
            Api(base(), http, null).info()
            fail("no error")
        } catch (e: ApiError.NotLichtbild) {
            // expected
        }
        answer(200, "<html>a router page</html>")
        try {
            Api(base(), http, null).info()
            fail("no error")
        } catch (e: ApiError.NotLichtbild) {
            // expected
        }
    }

    @Test
    fun a_closed_port_is_unreachable() = runTest {
        val url = base()
        server.close()
        try {
            Api(url, http, null).info()
            fail("no error")
        } catch (e: ApiError.Unreachable) {
            // expected
        }
    }

    @Test
    fun the_nonce_binds_the_server_address_as_the_server_computes_it() {
        // Same vector as auth::tests::the_app_nonce_binds_the_server_address.
        val salt = "salt-of-the-app-0123456789"
        val v = "4dceafdd1b79909b82e043a9a8757e8f225894b299fd144541923665af6da27f"
        assertEquals(v, appNonce(normalizeServer("HTTPS://Photos.Example:443/lichtbild/")!!, salt))
        assertTrue(appNonce("https://photos.example/other", salt) != v)
        val a = newSalt()
        assertEquals(32, a.length)
        assertTrue(a != newSalt())
    }

    @Test
    fun typed_addresses_become_https_base_urls() {
        assertEquals("https://photos.example/lichtbild", normalizeServer("photos.example/lichtbild/"))
        assertEquals("https://photos.example:8443/x", normalizeServer(" https://photos.example:8443/x "))
        assertEquals("https://photos.example", normalizeServer("https://photos.example/"))
        assertNull(normalizeServer("http://photos.example"))
        assertNull(normalizeServer("http://10.0.2.2:8080"))
        assertEquals("http://10.0.2.2:8080", normalizeServer("http://10.0.2.2:8080/", "10.0.2.2"))
        assertNull(normalizeServer("http://other.example", "10.0.2.2"))
        assertNull(normalizeServer(""))
        assertNull(normalizeServer("not a host"))
        assertEquals("https://h/l/thumb/1?h=a", mediaUrl("https://h/l", "thumb/1?h=a"))
    }

    @Test
    fun only_the_txt_url_counts_in_an_announcement() {
        assertEquals(
            "https://photos.example/lichtbild",
            urlFromTxt(mapOf("url" to "https://photos.example/lichtbild".toByteArray(), "api" to "1".toByteArray())),
        )
        assertNull(urlFromTxt(mapOf("api" to "1".toByteArray())))
        assertNull(urlFromTxt(mapOf("url" to "http://plain.example".toByteArray())))
        assertNull(urlFromTxt(mapOf("url" to null)))
    }

    @Test
    fun certificate_failures_are_told_apart_from_network_failures() {
        val tls = javax.net.ssl.SSLHandshakeException("bad cert")
        assertTrue(transportError(tls) is ApiError.Untrusted)
        val wrapped = java.io.IOException("x", java.security.cert.CertPathValidatorException("chain"))
        assertTrue(transportError(wrapped) is ApiError.Untrusted)
        assertTrue(transportError(java.net.UnknownHostException("h")) is ApiError.Unreachable)
        assertTrue(transportError(java.net.ConnectException("refused")) is ApiError.Unreachable)
    }
}
