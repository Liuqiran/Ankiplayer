#!/usr/bin/env bash
# Run once on a trusted owner-controlled computer. No key material is printed.
set -euo pipefail
umask 077
repo=Liuqiran/Ankiplayer
dir="${HOME}/.local/share/ankiplayer-signing"
for cmd in gh keytool openssl base64 sha256sum; do command -v "$cmd" >/dev/null || { echo "Install $cmd first."; exit 1; }; done
gh auth status
mkdir -p "$dir"
chmod 700 "$dir"
key="$dir/ankiplayer.p12"
pass="$dir/password"
existing="$(gh secret list --repo "$repo" --json name --jq '.[].name')"
if [[ ! -f "$key" && ! -f "$pass" ]]; then
  if grep -qx 'APK_SIGNING_KEYSTORE_BASE64' <<< "$existing"; then
    echo 'A signing key is already configured. Restore your local backup; refusing to replace it.'
    exit 1
  fi
  openssl rand -hex 32 > "$pass"
  keytool -genkeypair -keystore "$key" -storetype PKCS12 -storepass:file "$pass" -alias ankiplayer -keyalg RSA -keysize 3072 -validity 36500 -dname 'CN=Anki Audio Player'
fi
[[ -s "$key" && -s "$pass" ]] || { echo 'Incomplete local backup; refusing to create or overwrite a key.'; exit 1; }
fingerprint="$(keytool -exportcert -keystore "$key" -storepass:file "$pass" -alias ankiplayer | sha256sum | cut -d' ' -f1)"
[[ "$fingerprint" =~ ^[a-f0-9]{64}$ ]]
current="$(gh variable list --repo "$repo" --json name,value --jq '.[] | select(.name=="APK_SIGNING_CERT_SHA256") | .value')"
if [[ -n "$current" && "$current" != "$fingerprint" ]]; then
  echo 'Configured fingerprint differs; refusing to change the signing identity.'
  exit 1
fi
gh variable set APK_SIGNING_CERT_SHA256 --repo "$repo" --body "$fingerprint"
tr -d '\r\n' < "$pass" | gh secret set APK_SIGNING_KEYSTORE_PASSWORD --repo "$repo"
base64 < "$key" | tr -d '\r\n' | gh secret set APK_SIGNING_KEYSTORE_BASE64 --repo "$repo"
echo "Configured signing certificate: $fingerprint"
echo "Keep an encrypted offline backup of BOTH files in $dir. Never commit or share them."
echo "Run the Build APK workflow on main to test signing. Publish only after testing."
