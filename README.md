# Projector Remote

An ad-free web remote hosted on an Android projector. Open it from a phone on the same Wi-Fi. Nothing runs on a computer during normal use.

- Physical remote layout: D-pad, OK, Home, Back, Menu, mute, volume, settings and HDMI.
- Full-screen relative trackpad with a visible on-projector pointer, click and scroll controls.
- Phone keyboard: Unicode text through Android paste, plus Enter, Backspace and Tab. Select a projector text field first; some apps block paste.
- Starts at boot as a foreground Android service, with a notification and Wi-Fi/wake locks.
- Shows its **current IP address and a QR code** in the Projector Remote app. The setup screen appears after boot once networking is ready; a toast and notification report address changes.
- Pair with a PIN once; the phone's cookie survives projector reboots for 30 days. Saving a PIN forgets paired phones.

## Compatibility matters

This initial version targets Android 7.1 / API 25 or newer, specifically a TWD/TG033 Qualcomm MSM8916 projector. Its firmware claims Android 14 but implements API 25.

**This APK needs firmware signed with the public AOSP platform development test certificate** (SHA-256 `C8A2E9BCCF597C2FB6DC66BEE293FC13F2FC47EC77BC6B2B0D52C11F51192AB8`). It requests signature-level `INJECT_EVENTS` and `SYSTEM_ALERT_WINDOW` permissions to control the projector directly and draw the optional pointer. The pointer overlay cannot take focus or intercept touches and hides after 8 seconds of inactivity. The app does not alter keystone or compositor settings. It does not request root or modify the bootloader. A normal production-signed Android device will not grant those permissions. This is not a universal remote APK for all Android TVs.

The AOSP signing keys used here are intentionally public test keys. They are not anyone's production signing credentials. Installing unrelated apps with these keys on test-signed firmware can grant broad privileges; install software you trust.

## Install

Download `projector-remote-apk` from this repository's GitHub Actions run. Then:

```sh
adb connect PROJECTOR_IP:5555
adb install -r projector-remote.apk
adb shell am start -n dev.projector.remote/.MainActivity
```

Set a PIN in the on-projector setup screen. Scan the QR code with your phone and enter that PIN. The default PIN is randomly generated on the projector; no personal credentials or fixed PIN are in the repository.

If upgrading from the earlier shell-server prototype, stop its supervisor before starting this app, since both use port 8088:

```sh
adb shell 'kill $(cat /data/local/tmp/projector-remote/supervisor.pid)'
```

After the first launch, the boot receiver starts the service automatically. Android force-stop deliberately suppresses boot receivers until the app is opened again. Foreground services are less likely to be killed, and Android restarts this sticky service when possible; no app can guarantee survival against power loss or arbitrary vendor task killers.

## Local network only

The HTTP server listens on port 8088. Pairing uses an on-device PIN with attempt throttling, and stores hashes of random session tokens. Cookies are HttpOnly and SameSite=Strict. This is **plain HTTP for a trusted home LAN**: do not port-forward it or expose it to the internet. No cloud account, advertising SDK, analytics, external font, or hosted JavaScript is used.

## Build without Android tools on your computer

Push to `main` or run the GitHub Actions workflow. Java, Gradle and the Android SDK exist only on the hosted build runner. Download the resulting APK. You can also build locally if you already have those tools: `gradle :app:assembleRelease` produces an unsigned APK.

## License

MIT. ZXing is Apache-2.0 licensed; its notices are included in THIRD_PARTY.md. AOSP test-signing materials are fetched from their original public source during builds and are not embedded in this repository.

Pointer motion uses an authenticated same-origin WebSocket and coalesces stale positions instead of waiting for an HTTP round-trip per move. The HTTP endpoint remains a fallback. Icons are inline SVGs rather than font glyphs. The setup activity respects Android screen timeout; it does not force the display to stay on.
