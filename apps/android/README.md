# lichtbild for Android

The phone app for a lichtbild server: the household's photos and videos,
favourites, search, people and albums, through the server's JSON API
([docs/api-v1.md](../../docs/api-v1.md)). Kotlin, Jetpack Compose,
Material 3 Expressive; Android 10 (API 29) and later.

## Finding the server

- **At home**: servers that announce `_lichtbild._tcp` on the local network
  are listed. Only the TXT record `url` is used.
- **Over a VPN**: announcements do not cross it, so the app lists the
  servers it signed in to before.
- **By address**: type the public URL, for example `photos.example.org/lichtbild`.

From Android 17 on, the app needs the local network permission ("nearby
devices") for discovery and for any home or VPN address. Without it the
server screen says so and offers to grant it (DD-030).

## Signing in

The server must have an app login configured (`app_client_id` in the OIDC
settings, a native client at the provider with the redirect
`eu.pulseengine.lichtbild:/auth`). The app opens the provider in the
browser and hands the code to the server, which issues the app's token. The
token is encrypted with an Android Keystore key.

The server's certificate must be trusted by the phone: publicly trusted,
or its authority installed as a user certificate.

## Building

Needs JDK 21+ and the Android SDK (platform 37.1, build-tools 37.0.0):

```sh
cd apps/android
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Debug builds also accept plain `http://10.0.2.2:<port>`, the emulator's
address for the computer it runs on, so a development server without login
(`LICHTBILD_ALLOWED_HOSTS` including `10.0.2.2`) can be used from the
emulator. Release builds take HTTPS only.

Release signing is not set up yet; `assembleRelease` builds an unsigned APK.
