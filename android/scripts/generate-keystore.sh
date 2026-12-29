#!/usr/bin/env bash
# Generate a persistent Android release keystore ONCE and print the 4 GitHub Secrets to add.
# Keeping the same keystore in GitHub Secrets ensures every CI build signs with the exact same key
# so Android allows seamless in-place updates without uninstalling.
set -euo pipefail

KEYSTORE_FILE="${1:-anchor-release.keystore}"
KEY_ALIAS="${2:-anchor-release}"

if [ -f "$KEYSTORE_FILE" ]; then
  echo "Error: $KEYSTORE_FILE already exists. Never overwrite your release keystore or updates will break!"
  exit 1
fi

read -rsp "Enter KEYSTORE_PASSWORD (min 6 chars): " KEYSTORE_PASSWORD; echo
read -rsp "Enter KEY_PASSWORD (press Enter to match KEYSTORE_PASSWORD): " KEY_PASSWORD; echo
KEY_PASSWORD="${KEY_PASSWORD:-$KEYSTORE_PASSWORD}"

keytool -genkeypair -v \
  -keystore "$KEYSTORE_FILE" \
  -alias "$KEY_ALIAS" \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -storepass "$KEYSTORE_PASSWORD" \
  -keypass "$KEY_PASSWORD" \
  -dname "CN=Anchor Android, OU=OpenSource, O=Anchor, L=Kerala, S=Kerala, C=IN"

echo ""
echo "================================================================"
echo "Keystore created: $KEYSTORE_FILE"
echo "Add these 4 secrets in GitHub -> Settings -> Secrets -> Actions:"
echo "  1. KEY_ALIAS         = $KEY_ALIAS"
echo "  2. KEYSTORE_PASSWORD = (the password you entered)"
echo "  3. KEY_PASSWORD      = (the key password you entered)"
echo "  4. KEYSTORE_BASE64   = (copy single line below)"
echo "================================================================"
base64 -w 0 "$KEYSTORE_FILE" 2>/dev/null || base64 "$KEYSTORE_FILE" | tr -d '\n'
echo ""
echo "================================================================"
echo "IMPORTANT: Back up $KEYSTORE_FILE securely offline and NEVER commit it to git!"
