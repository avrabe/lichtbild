package eu.pulseengine.lichtbild.ui

import androidx.core.net.toUri
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import eu.pulseengine.lichtbild.BuildConfig
import eu.pulseengine.lichtbild.LichtbildApp
import eu.pulseengine.lichtbild.data.ApiError
import eu.pulseengine.lichtbild.data.ApiJson
import eu.pulseengine.lichtbild.data.EMULATOR_HOST
import eu.pulseengine.lichtbild.data.Info
import eu.pulseengine.lichtbild.data.Login
import eu.pulseengine.lichtbild.data.appNonce
import eu.pulseengine.lichtbild.data.newSalt
import eu.pulseengine.lichtbild.data.SavedServer
import eu.pulseengine.lichtbild.data.TokenCipher
import eu.pulseengine.lichtbild.data.discover
import eu.pulseengine.lichtbild.data.normalizeServer
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import net.openid.appauth.AuthorizationRequest

/** Local network access, needed from Android 17 on for home and VPN addresses. */
private const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

private fun hasLocalNetwork(context: Context): Boolean =
    Build.VERSION.SDK_INT < 37 ||
        ContextCompat.checkSelfPermission(context, LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

/** A sign-in in progress: the request (for its verifier and nonce) and where. */
private data class Pending(val url: String, val info: Info, val request: AuthorizationRequest, val salt: String)

/**
 * Kept across the app being stopped while the browser is open: the
 * request's verifier and nonce are needed when the browser comes back.
 */
private val PendingSaver = Saver<Pending?, List<String>>(
    save = { p ->
        p?.let {
            listOf(it.url, ApiJson.encodeToString(Info.serializer(), it.info), it.request.jsonSerializeString(), it.salt)
        } ?: emptyList()
    },
    restore = { l ->
        if (l.size != 4) null else runCatching {
            Pending(
                l[0],
                ApiJson.decodeFromString(Info.serializer(), l[1]),
                AuthorizationRequest.jsonDeserialize(l[2]),
                l[3],
            )
        }.getOrNull()
    },
)

/**
 * Choose a server: those announced on this network, those signed in to
 * before (they work over a VPN, where announcements do not arrive), or one
 * typed in. Choosing one signs in.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ServersScreen() {
    val context = LocalContext.current
    val app = context.applicationContext as LichtbildApp
    val scope = rememberCoroutineScope()
    val activity = context as? Activity
    var lan by remember { mutableStateOf(hasLocalNetwork(context)) }
    var lanAsked by rememberSaveable { mutableStateOf(false) }
    val lanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        lan = ok
        lanAsked = true
    }
    // Granted in the system settings meanwhile?
    LifecycleResumeEffect(Unit) {
        lan = hasLocalNetwork(context)
        onPauseOrDispose {}
    }
    LaunchedEffect(Unit) {
        if (!lan && !lanAsked) lanLauncher.launch(LOCAL_NETWORK)
    }
    fun askLan() {
        val canAsk = activity?.shouldShowRequestPermissionRationale(LOCAL_NETWORK) == true || !lanAsked
        if (canAsk) {
            lanLauncher.launch(LOCAL_NETWORK)
        } else {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        }
    }
    val found by remember(lan) { if (lan) discover(context) else flowOf(emptyList()) }
        .collectAsState(initial = emptyList())
    val saved by app.store.servers.collectAsState(initial = emptyList())
    var typed by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var pending by rememberSaveable(stateSaver = PendingSaver) { mutableStateOf<Pending?>(null) }
    // A first sign-in to a server, waiting for the person's yes:
    // (server, sign-in host, go).
    var confirm by remember { mutableStateOf<Triple<String, String, () -> Unit>?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val p = pending ?: return@rememberLauncherForActivityResult
        pending = null
        scope.launch {
            try {
                if (res.resultCode != Activity.RESULT_OK && res.data == null) {
                    throw ApiError.Http(401, "sign-in cancelled")
                }
                val code = Login.code(res.data)
                val api = app.openApi(p.url)
                val s = api.signIn(code, p.request.codeVerifier!!, p.salt)
                app.store.put(
                    SavedServer(
                        url = p.url,
                        name = p.info.name,
                        user = s.name,
                        sealedToken = TokenCipher.seal(s.token),
                        expires = s.expires,
                    ),
                    open = true,
                )
            } catch (e: Exception) {
                message = explain(e)
            } finally {
                busy = null
            }
        }
    }

    fun connect(input: String) {
        val dev = if (BuildConfig.DEBUG) EMULATOR_HOST else null
        val asked = normalizeServer(input, dev)
        if (asked == null) {
            message = "Enter the server's address, for example photos.example.org/lichtbild."
            return
        }
        // Still signed in there: just open it.
        val known = saved.find { it.url == asked }
        if (known != null && known.sealedToken.isNotEmpty() && known.expires * 1000 > System.currentTimeMillis()) {
            scope.launch { app.store.open(asked) }
            return
        }
        busy = asked
        message = null
        scope.launch {
            try {
                var url: String = asked
                var info = app.openApi(url).info()
                // The server names its own public URL; sign in only there.
                // The login's nonce is bound to that address, so whatever
                // answered here cannot relay the code to it (DD-029).
                val own = info.url?.let { normalizeServer(it, dev) }
                if (own != null && own != url) {
                    url = own
                    busy = own
                    info = app.openApi(url).info()
                    if (info.url?.let { normalizeServer(it, dev) } != url) throw ApiError.NotLichtbild()
                }
                if (info.login == null && BuildConfig.DEBUG && url.startsWith("http://$EMULATOR_HOST")) {
                    // A development server without login (debug builds only):
                    // it shows everything to anyone on the computer itself.
                    app.store.put(
                        SavedServer(url, info.name, "operator", TokenCipher.seal("operator"), Long.MAX_VALUE / 2000),
                        open = true,
                    )
                    busy = null
                    return@launch
                }
                val login = info.login
                    ?: throw ApiError.Http(0, "This server does not accept the app yet: its app login is not set up.")
                val cfg = Login.configuration(login.issuer)
                val salt = newSalt()
                val req = Login.request(cfg, login, appNonce(url, salt))
                val go = {
                    pending = Pending(url, info, req, salt)
                    launcher.launch(Login.intent(context, req))
                }
                // A server not signed in to before may be an impostor announced
                // on the network: it would get the sign-in code, and could name
                // its own sign-in page. The person checks both addresses first.
                if (saved.none { it.url == url }) {
                    confirm = Triple(url, login.issuer.toUri().host ?: login.issuer, go)
                    busy = null
                } else {
                    go()
                }
            } catch (e: Exception) {
                message = if (e is ApiError.Unreachable && !lan) {
                    "The server can't be reached. If it is at home or behind the VPN, allow local network access above."
                } else {
                    explain(e)
                }
                busy = null
            }
        }
    }

    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Lichtbild") },
                subtitle = { Text("Your house's photos") },
                scrollBehavior = scroll,
            )
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = pad.calculateTopPadding() + 8.dp,
                bottom = pad.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            message?.let { m ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Text(m, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            item { Heading("On this network") }
            if (!lan) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Lichtbild needs local network access to find the server at home and " +
                                    "to reach it over the VPN.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Button(onClick = ::askLan, modifier = Modifier.align(Alignment.End)) {
                                Text("Allow local network access")
                            }
                        }
                    }
                }
            } else if (found.isEmpty()) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LoadingIndicator(Modifier.size(32.dp))
                        Text(
                            "Looking for lichtbild at home…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(found, key = { "f" + it.url }) { f ->
                ServerRow(
                    icon = { Icon(Icons.Outlined.Wifi, null) },
                    title = f.name,
                    subtitle = f.url,
                    busy = busy == f.url,
                    onClick = { connect(f.url) },
                )
            }
            if (saved.isNotEmpty()) {
                item { Heading("Signed in before") }
                items(saved, key = { "s" + it.url }) { s ->
                    ServerRow(
                        icon = { Icon(Icons.Outlined.History, null) },
                        title = if (s.user.isNotEmpty()) "${s.name} · ${s.user}" else s.name,
                        subtitle = s.url,
                        busy = busy == s.url,
                        onClick = { connect(s.url) },
                        onRemove = { scope.launch { app.store.remove(s.url) } },
                    )
                }
            }
            item { Heading("By address") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Server address") },
                        placeholder = { Text("photos.example.org/lichtbild") },
                        leadingIcon = { Icon(Icons.Outlined.Dns, null) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go,
                            autoCorrectEnabled = false,
                        ),
                        keyboardActions = KeyboardActions(onGo = { connect(typed) }),
                    )
                    Button(
                        onClick = { connect(typed) },
                        enabled = typed.isNotBlank() && busy == null,
                        modifier = Modifier.align(Alignment.End),
                    ) { Text("Connect") }
                }
            }
        }
    }
    confirm?.let { (server, provider, go) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Sign in to this server?") },
            text = { Text("Server: $server\nSign-in page: $provider\n\nContinue only if this is your household's server.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { confirm = null; go() }) { Text("Sign in") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Heading(text: String) {
    Spacer(Modifier.height(8.dp))
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ServerRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    busy: Boolean,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    Card(onClick = onClick, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        ListItem(
            leadingContent = icon,
            headlineContent = { Text(title) },
            supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall) },
            trailingContent = {
                when {
                    busy -> LoadingIndicator(Modifier.size(28.dp))
                    onRemove != null -> IconButton(onClick = onRemove) {
                        Icon(Icons.Outlined.Close, contentDescription = "Forget this server")
                    }
                }
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        )
    }
}
