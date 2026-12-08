#!/bin/bash
# MediNest Cloud hardening for project medinest-nexonic. Run in Google Cloud Shell as a project owner. Safe to re-run.
P=medinest-nexonic
SHA=bf98451c0ac1351c29e7d4b3b8994b5635def6bc
PKG=com.medinest.professional
gcloud config set project $P >/dev/null 2>&1
T=$(gcloud auth print-access-token)
H=(-H "Authorization: Bearer $T" -H "X-Goog-User-Project: $P" -H "Content-Type: application/json")
gcloud services enable apikeys.googleapis.com >/dev/null 2>&1

echo "== API keys: only the signed MediNest Android app, only the APIs it needs"
for K in $(gcloud services api-keys list --format="value(name)"); do
  NAME=$(gcloud services api-keys describe "$K" --format="value(displayName)")
  echo "key: $NAME"
  gcloud services api-keys update "$K" \
    --allowed-application=sha1_fingerprint=$SHA,package_name=$PKG \
    --api-target=service=identitytoolkit.googleapis.com \
    --api-target=service=securetoken.googleapis.com \
    --api-target=service=firestore.googleapis.com 2>&1 | tail -1
done

echo "== Auth: email/password on, email enumeration protection on"
curl -s -X PATCH "${H[@]}" \
  "https://identitytoolkit.googleapis.com/admin/v2/projects/$P/config?updateMask=signIn.email.enabled,signIn.email.passwordRequired,emailPrivacyConfig.enableImprovedEmailPrivacy" \
  -d '{"signIn":{"email":{"enabled":true,"passwordRequired":true}},"emailPrivacyConfig":{"enableImprovedEmailPrivacy":true}}' \
  | python3 -c "import sys,json;d=json.load(sys.stdin);e=d.get('signIn',{}).get('email',d);print('email sign-in:',e.get('enabled') if isinstance(e,dict) else e);print('enumeration protection:',(d.get('emailPrivacyConfig') or {}).get('enableImprovedEmailPrivacy'))"

echo "== Firestore: delete protection, daily backups kept 7 days"
gcloud firestore databases update --database='(default)' --delete-protection 2>&1 | grep -E "deleteProtectionState|ERROR" | head -2
gcloud firestore backups schedules list --database='(default)' 2>/dev/null | grep -q recurrence \
  || gcloud firestore backups schedules create --database='(default)' --recurrence=daily --retention=7d 2>&1 | tail -2

echo "== Rules in force"
curl -s "${H[@]}" "https://firebaserules.googleapis.com/v1/projects/$P/releases/cloud.firestore" | python3 -c "import sys,json;print(json.load(sys.stdin).get('rulesetName'))"
echo DONE
