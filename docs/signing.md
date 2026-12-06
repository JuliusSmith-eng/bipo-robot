# Signing key

Android installs an update over an old version only if both APKs are signed with the same key.
Without a fixed key every GitHub Actions run uses a new random debug key, and you have to
uninstall Bipo (losing its memory) before installing a new build.

Create the key once, keep it **outside the repository**, and put it into GitHub Secrets.

```bash
mkdir -p ~/.config/bipo && chmod 700 ~/.config/bipo
```

```bash
head -c 18 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' > ~/.config/bipo/keystore-password.txt
```

```bash
keytool -genkeypair -keystore ~/.config/bipo/bipo-release.jks -storetype PKCS12 -alias bipo -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Bipo robot" -storepass "$(cat ~/.config/bipo/keystore-password.txt)" -keypass "$(cat ~/.config/bipo/keystore-password.txt)"
```

Run the next command from the repository folder:

```bash
base64 -w0 ~/.config/bipo/bipo-release.jks | gh secret set BIPO_KEYSTORE_B64 && gh secret set BIPO_KEYSTORE_PASSWORD < ~/.config/bipo/keystore-password.txt
```

Important:
- Back up `~/.config/bipo/` (for example to a USB stick). If the key is lost, nobody can
  publish updates that install over existing Bipo apps.
- Never commit `.jks` files or the password. `.gitignore` already blocks `*.jks`.
- Forks without these secrets still build, signed with a temporary debug key.
