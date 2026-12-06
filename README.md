# Bipo

A small desk companion robot made from an old Android phone. The phone stands on the desk
and becomes Bipo's face: glowing eyes, emotions, beeps and a few short words.

Status: early work in progress.

- `web/` — the face and behaviour (plain HTML/JS, opens in a desktop browser for debugging)
- `android/` — thin Android wrapper: full-screen WebView, text-to-speech, microphone, autostart
- `scripts/` — ADB helpers (`debloat.sh` removes preinstalled apps, `debloat.sh restore` brings them back)

Requires Android 8.0+. The APK is built by GitHub Actions: open the latest run in the
**Actions** tab and download `bipo-debug-apk`.

License: MIT.
