#!/usr/bin/env bash
# Makes the upload key for Google Play (play/README.md, step 1): upload-keystore.jks and
# keystore.properties in the project root. Both are git-ignored. The password is typed here and
# goes only into those two files; keep it in the password manager and back up both files.
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -e upload-keystore.jks ] || [ -e keystore.properties ]; then
  echo "upload-keystore.jks ili keystore.properties već postoji; ništa nije promenjeno." >&2
  exit 1
fi
KEYTOOL="${JAVA_HOME:-/snap/android-studio/current/jbr}/bin/keytool"

read -rsp "Lozinka za upload ključ (najmanje 8 znakova): " pass; echo
read -rsp "Ponovi lozinku: " again; echo
if [ "$pass" != "$again" ]; then echo "Lozinke se ne poklapaju." >&2; exit 1; fi
if [ "${#pass}" -lt 8 ]; then echo "Lozinka je kraća od 8 znakova." >&2; exit 1; fi

umask 077
RCH_UPLOAD_PASS="$pass" "$KEYTOOL" -genkeypair -keystore upload-keystore.jks -storetype PKCS12 \
  -alias upload -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=Aleksandar Djordjevic, C=RS" \
  -storepass:env RCH_UPLOAD_PASS -keypass:env RCH_UPLOAD_PASS

# A PKCS12 keystore has one password for the store and the key.
printf 'storeFile=upload-keystore.jks\nstorePassword=%s\nkeyAlias=upload\nkeyPassword=%s\n' "$pass" "$pass" > keystore.properties
unset pass again

echo
echo "Napravljeno: upload-keystore.jks i keystore.properties. Otisci (trebaju u koraku 3):"
"$KEYTOOL" -list -v -keystore upload-keystore.jks -alias upload \
  -storepass "$(sed -n 's/^storePassword=//p' keystore.properties)" | grep -E "SHA1:|SHA256:"
