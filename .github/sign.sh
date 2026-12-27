#!/usr/bin/env bash
# Signe l'APK avec la nouvelle clé, gardée dans le coffre de GitHub (secret ELITE_KEY : « mot de passe:fichier en base64 »).
# L'ancienne clé (app/debug.keystore) ne sert plus qu'à prouver la suite : l'APK porte un certificat « ancienne -> nouvelle »,
# donc une app déjà installée (Android 9 et plus) se met à jour sans être désinstallée.
set -euo pipefail
APK="$1"; WANT="$2"
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
D=$(mktemp -d); chmod 700 "$D"; trap 'rm -rf "$D"' EXIT
export KEYPASS="${ELITE_KEY%%:*}"
printf '%s' "${ELITE_KEY#*:}" | tr -d ' \r\n' | base64 -d > "$D/new.p12"
OLD=(--ks app/debug.keystore --ks-key-alias androiddebugkey --ks-pass pass:android)
NEW=(--ks "$D/new.p12" --ks-key-alias elitetv --ks-pass env:KEYPASS)
"$BT/apksigner" rotate --out "$D/lineage" --old-signer "${OLD[@]}" --new-signer "${NEW[@]}"
"$BT/apksigner" sign --out "$D/out.apk" --lineage "$D/lineage" --rotation-min-sdk-version 28 "${OLD[@]}" --next-signer "${NEW[@]}" "$APK"
# Vérification : Android 9 et plus voient la nouvelle clé, et c'est bien la bonne.
"$BT/apksigner" verify -v --print-certs --min-sdk-version 28 "$D/out.apk" | grep -iE "^Verified|certificate SHA-256" | tee "$D/v"
grep -qi "$WANT" "$D/v" || { echo "::error::Signed with an unexpected key"; exit 1; }
"$BT/apksigner" lineage --in "$D/out.apk" --print-certs -v | grep -iE "SHA-256|capabilit|rollback|installed data" || true
mv "$D/out.apk" "$APK"
