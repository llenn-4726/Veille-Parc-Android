# Veille-Parc for Android

*[Version française](README.fr.md)*

Android app for [Veille-Parc](https://github.com/llenn-4726/Veille-Parc-Linux-Win), the school's computer fleet monitoring console. It does two things:

- **Fleet:** shows the computers, their status (online / offline), location, maintenance, CPU, RAM and disk, and the open alerts, from the admin console. Read-only: the phone cannot change anything in the console. The view refreshes every 10 seconds while it is open.
- **This phone:** sends the phone's own battery, RAM, storage and Wi-Fi address to the console every 5 seconds, like the Linux and Windows clients. The phone then appears in the console with a **PHONE** tag. Android does not let apps read the CPU usage, so it is not sent.

The interface is in English, or in French when the phone is set to French. Android 8.0 or later.

## Install

1. Download `Veille-Parc.apk` from the [latest release](https://github.com/llenn-4726/Veille-Parc-Android/releases/tag/latest) on the phone.
2. Open it. The first time, Android asks to allow installing apps from this source (the browser or the Files app).

## Connect to the console

The admin console must be a version with phone access (see the main repository).

1. On the admin computer, open Veille-Parc and sign in. Go to **Pair a client** and click **Enable phone access**. The **Phone app** card shows the addresses (`IP:38741`, and `https://IP:38742` with console 0.3.0 and later), the certificate fingerprint and the **phone access code**.
2. In the app, open **Settings**: enter the HTTPS address (or the local address with an older console) and the phone access code, then tap **Test connection**. With an HTTPS address, the app shows the console's certificate fingerprint: check that it matches the one in the console, then tap **The fingerprints match: trust**. Tap **Save**.
3. To also send this phone's measurements, enter the **pairing code** (Pair a client, step 2) in Settings, then turn on **Send this phone's measurements** in **This phone**. Android shows a quiet permanent notification while it is on; sending resumes after a reboot.

The phone must be on the same local network (Wi-Fi) as the admin computer, or on a VPN such as WireGuard or Tailscale, and TCP ports 38741 and 38742 must be allowed in the admin computer's firewall. From other networks, the console answers only if **Allow phones outside the local network** is on, and only over HTTPS (see [Remote access](https://github.com/llenn-4726/Veille-Parc-Linux-Win/blob/main/docs/remote-access.md)).

When something goes wrong, the app says what and how to fix it: phone access turned off, local network only, HTTPS required, certificate changed, code refused, console unreachable or not answering, console too old.

## Security

- The two codes are separate. The phone access code opens the read-only fleet view; the pairing code only lets a device send reports. In the console, phone access is off by default, can be turned off at any time, and **New code** revokes the old code. Rejected codes are logged.
- **HTTPS with a pinned certificate:** the console creates its own self-signed certificate. On the first HTTPS connection the app shows its SHA-256 fingerprint; once accepted, the app refuses any other certificate for that address, even one signed by a public authority. If the certificate was replaced on purpose in the console, **Forget this certificate** in Settings lets you accept the new one. Changing the address also forgets it.
- This phone's measurements still use plain HTTP on port 38741, which the console does not accept over HTTPS yet. Send them only on a trusted local network or a VPN. The fleet view over a plain HTTP address works the same way, but only on the local network.
- The codes are stored in the app's private storage and are excluded from Android backups.

## Build from source

Needs JDK 17 and the Android SDK (platform 35).

```sh
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease     # signed with ANDROID_KEYSTORE_FILE / ANDROID_KEYSTORE_PASSWORD / ANDROID_KEY_ALIAS / ANDROID_KEY_PASSWORD, else the debug key
```

GitHub Actions runs the tests and publishes a signed APK in the `latest` release on every push to `main`. The signing key is stored in the repository secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`. Keep a copy of the key: without it, later versions cannot be installed over the current one.

## How it talks to the console

| What | Request | Code |
| --- | --- | --- |
| Fleet view | `GET /api/mobile/overview` | phone access code, `Authorization: Bearer …` |
| This phone's measurements | `POST /api/report` on port 38741 (same body as the computer clients, plus `deviceKind: "phone"`, `batteryPercent`, `batteryCharging`, `agentKind: "android"` and `agentVersion`) | pairing code |

The fleet view uses `https://IP:38742` or `http://IP:38741`. `401` means the code was refused. `403` comes with `{"error": …}`: `disabled` (phone access turned off), `lan-only` (request from outside the local network) or `https-required` (plain HTTP from outside the local network). With console 0.3.0 and later, the overview also has `profiles` (the location shown on each card) and `maintenance` (devices in planned maintenance, which raise no offline alert).
