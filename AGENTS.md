# Android test distribution and upgrade compatibility

The owner explicitly authorized restoring automatic debug signing for public test downloads on 2026-12-25. Permanent release signing and app-store distribution are postponed.

- Keep applicationId `io.local.ankiaudio`, preserve preferences and data, and increment versionCode for new distributed versions.
- Use Gradle assembleDebug for now. Verify the signature using apksigner before uploading or publishing. The debug key may differ across runners; never promise in-place upgrades. Never publish or cache private key material in a public repository.
- GitHub Releases test builds must be marked prerelease, with a clear signing warning. Never overwrite an existing version's APK.
- Do not ask users to uninstall AnkiDroid. If an old player cannot be updated, warn that uninstalling the player erases its settings.
- Permanent signing setup remains available in scripts/setup-signing.sh for later owner-authorized migration; do not enable or change it automatically.
- Do not claim device testing or successful publishing unless verified.
