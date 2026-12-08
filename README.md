# Bipo

A small desk companion robot made from an old Android phone. The phone stands on the desk
and becomes Bipo's face: glowing eyes, emotions, beeps and a few short words.

Status: early work in progress.

- `web/` — the face and behaviour (plain HTML/JS, opens in a desktop browser for debugging)
- `android/` — thin Android wrapper: full-screen WebView, text-to-speech, microphone, autostart
- `scripts/` — ADB helpers (`debloat.sh` removes preinstalled apps, `debloat.sh restore` brings them back)

**Install:** download the APK from [Releases](https://github.com/JuliusSmith-eng/bipo-robot/releases/latest)
and follow [docs/install.md](docs/install.md) ([по-русски](docs/install.ru.md)). Android 8.0+, no computer needed.

**Builds:** GitHub Actions builds every push (artifact `bipo-debug-apk`).
A tag like `v0.2.0` builds a signed release APK and attaches it to a GitHub Release:

```bash
git tag v0.2.0 && git push origin v0.2.0
```

The signing key lives in GitHub Secrets, see [docs/signing.md](docs/signing.md).

License: MIT.
