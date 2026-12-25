# Android upgrade compatibility (mandatory)

The owner authorized a one-time migration from lost legacy debug signing to a persistent release key on 2026-12-25. After the first installation with the new key, every distributed APK must support in-place upgrades.

- Preserve applicationId `io.local.ankiaudio`, the new signing identity, and all preferences/data. Never regenerate or replace the key automatically.
- Increase versionCode for every distributed version. Check the last distributed APK and test upgrades using adb install -r before release.
- The owner runs scripts/setup-signing.sh on a trusted computer to provision the persistent encrypted PKCS12 keystore (alias ankiplayer), password and pinned SHA-256 certificate fingerprint. Store the two secrets only in GitHub Actions Secrets and keep a separate encrypted offline backup.
- Never publish keystores, credentials or private key material, including via Actions caches, logs and artifacts. No fallback to a random/debug signing identity.
- Build unsigned release APKs for testing/build verification; sign distribution APKs using apksigner and compare the actual SHA-256 certificate fingerprint to APK_SIGNING_CERT_SHA256 before distributing.
- GitHub Releases use version tags vX.Y.Z matching versionName. Do not overwrite existing releases or reuse version codes.
- For F-Droid, prefer reproducible builds with the same upstream developer certificate; a differently signed package cannot update an existing installation.
- Do not claim device testing, reproducibility or a successful release without verification.

See README and scripts/setup-signing.sh for owner setup.
