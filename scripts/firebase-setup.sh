#!/bin/bash
# MediNest Firebase setup for project medinest-nexonic. Run in Google Cloud Shell as a project owner.
# Safe to re-run. Prints only public client configuration (no secrets).
P=medinest-nexonic
SHA=BF98451C0AC1351C29E7D4B3B8994B5635DEF6BC
PKG=com.medinest.professional
gcloud config set project $P >/dev/null 2>&1
echo "== enable APIs"
gcloud services enable firebase.googleapis.com firestore.googleapis.com identitytoolkit.googleapis.com \
  firebaserules.googleapis.com securetoken.googleapis.com && echo ok
T=$(gcloud auth print-access-token)
H=(-H "Authorization: Bearer $T" -H "X-Goog-User-Project: $P" -H "Content-Type: application/json")
FB=https://firebase.googleapis.com/v1beta1/projects/$P
appid() { curl -s "${H[@]}" "$FB/androidApps" | python3 -c "import sys,json;a=[x['appId'] for x in json.load(sys.stdin).get('apps',[]) if x.get('packageName')=='$PKG'];print(a[0] if a else '')"; }

echo "== add Firebase"
curl -s -X POST "${H[@]}" "$FB:addFirebase" -d '{}' | head -c 300; echo
sleep 20

echo "== Android app"
APP=$(appid)
if [ -z "$APP" ]; then
  curl -s -X POST "${H[@]}" "$FB/androidApps" -d "{\"packageName\":\"$PKG\",\"displayName\":\"MediNest\"}" | head -c 200; echo
  sleep 15; APP=$(appid)
fi
echo "APP=$APP"
curl -s -X POST "${H[@]}" "$FB/androidApps/$APP/sha" -d "{\"shaHash\":\"$SHA\",\"certType\":\"SHA_1\"}" | head -c 200; echo

echo "== Firestore in Doha (me-central1)"
gcloud firestore databases list 2>&1 | grep -E "locationId" || gcloud firestore databases create --location=me-central1 --type=firestore-native 2>&1 | tail -2

echo "== Firestore security rules (each account sees only its own data)"
RULES=$(curl -s https://raw.githubusercontent.com/nexonic-technologies/MediNest/feat/cloud-accounts/firestore.rules | python3 -c "import sys,json;print(json.dumps(sys.stdin.read()))")
RS=$(curl -s -X POST "${H[@]}" "https://firebaserules.googleapis.com/v1/projects/$P/rulesets" -d "{\"source\":{\"files\":[{\"name\":\"firestore.rules\",\"content\":$RULES}]}}" | python3 -c "import sys,json;d=json.load(sys.stdin);print(d.get('name') or d)")
echo "ruleset: $RS"
curl -s -X POST "${H[@]}" "https://firebaserules.googleapis.com/v1/projects/$P/releases" -d "{\"name\":\"projects/$P/releases/cloud.firestore\",\"rulesetName\":\"$RS\"}" | head -c 200; echo
curl -s -X PATCH "${H[@]}" "https://firebaserules.googleapis.com/v1/projects/$P/releases/cloud.firestore" -d "{\"release\":{\"name\":\"projects/$P/releases/cloud.firestore\",\"rulesetName\":\"$RS\"}}" | head -c 200; echo

echo "== Auth: initialise, enable email/password"
curl -s -X PATCH "${H[@]}" "https://identitytoolkit.googleapis.com/admin/v2/projects/$P/config?updateMask=signIn.email.enabled,signIn.email.passwordRequired" \
  -d '{"signIn":{"email":{"enabled":true,"passwordRequired":true}}}' | python3 -c "import sys,json;d=json.load(sys.stdin);print(d.get('signIn',d))"

echo "== client config"
curl -s "${H[@]}" "$FB/androidApps/$APP/config" | python3 -c "import sys,json,base64;print(base64.b64decode(json.load(sys.stdin)['configFileContents']).decode())" > ~/google-services.json
python3 - <<'PY'
import json, os
j = json.load(open(os.path.expanduser('~/google-services.json')))
c = j['client'][0]
print('PROJECT_NUMBER', j['project_info']['project_number'])
print('BUCKET', j['project_info'].get('storage_bucket'))
print('APP_ID', c['client_info']['mobilesdk_app_id'])
print('API_KEY', c['api_key'][0]['current_key'])
PY
echo DONE
