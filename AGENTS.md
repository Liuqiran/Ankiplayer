# Android upgrade compatibility (mandatory for all contributors and agents)

Every distributed APK must install as an in-place update without uninstalling, clearing application data, or resetting preferences. Do not instruct users to uninstall as a routine workaround.

- Preserve applicationId `io.local.ankiaudio` and the existing Android signing identity. Never silently generate or replace the signing key.
- Increase versionCode for every new distributed version and update versionName. Never reuse a lower versionCode; check the last distributed APK, not only source history.
- Preserve settings, local data, database migrations, file permissions and existing functionality. Test upgrading from the previous distributed APK (adb install -r) and verify settings/data survive. Do not claim device testing unless performed.
- The build workflow `.github/workflows/build.yml` fails closed if the signing key is missing, and checks the APK certificate before uploading. Never bypass this check to publish a build.
- Use only a trusted signing keystore. The current Gradle debug signing configuration expects an Android debug-format keystore with alias androiddebugkey and store/key password android. Store the ORIGINAL compatible keystore securely offline and in repository Actions secret APK_SIGNING_KEYSTORE_BASE64 (base64-encoded file), and set repository Actions variable APK_SIGNING_CERT_SHA256 to the SHA-256 certificate digest of a trusted prior APK. Do not commit keystores, print private key material, or upload it as a public artifact.
- The existing exact Actions cache ankiplayer-debug-signing-v1 is a transitional fallback only. Caches can expire or be evicted; migrate the original key to the repository secret rather than creating a new one. If the cache is unavailable, stop and recover the old signing key.

## Maintainer setup

Compare the certificate from the currently installed/trusted prior APK using Android SDK build-tools:
```sh
apksigner verify --print-certs previous.apk
```
With the verified matching keystore on a trusted machine, using GitHub CLI:
```sh
base64 < /secure/path/debug.keystore | tr -d '\n' | gh secret set APK_SIGNING_KEYSTORE_BASE64 --repo Liuqiran/Ankiplayer
gh variable set APK_SIGNING_CERT_SHA256 --repo Liuqiran/Ankiplayer --body 'REPLACE_WITH_TRUSTED_CERT_SHA256'
```
Keep an encrypted offline backup of the key. The certificate digest is public and may be stored in the repository variable. Never paste the private key in chat.
