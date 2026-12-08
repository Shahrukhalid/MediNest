#!/bin/bash
# MediNest Cloud self-test: creates two throwaway accounts, checks the security rules, then deletes everything.
# Expected: own write/read 200; another account, no sign-in and other paths 403; key without app headers 403.
K=AIzaSyBthhJYpE8sX-cBJeDCeiesRch2XVKdNL4
HD=(-H "X-Android-Package: com.medinest.professional" -H "X-Android-Cert: BF98451C0AC1351C29E7D4B3B8994B5635DEF6BC" -H "Content-Type: application/json")
ID=https://identitytoolkit.googleapis.com/v1
FS="https://firestore.googleapis.com/v1/projects/medinest-nexonic/databases/(default)/documents"
j() { python3 -c "import sys,json;print(json.load(sys.stdin).get('$1',''))"; }
signup() { curl -s "${HD[@]}" "$ID/accounts:signUp?key=$K" -d "{\"email\":\"selftest-$1-$RANDOM@example.com\",\"password\":\"Self-Test-$RANDOM-x9\",\"returnSecureToken\":true}"; }
A=$(signup a); B=$(signup b)
TA=$(echo "$A" | j idToken); UA=$(echo "$A" | j localId); TB=$(echo "$B" | j idToken)
[ -n "$TA" ] && echo "1 sign-up works:                 yes" || { echo "1 sign-up FAILED: $A"; exit 1; }
code() { curl -s -o /dev/null -w '%{http_code}' "$@"; }
SNAP="$FS/users/$UA/snapshots/selftest"
echo "2 owner writes chunk (200):      $(code -X PATCH -H "Authorization: Bearer $TA" -H 'Content-Type: application/json' "$SNAP/chunks/0" -d '{"fields":{"data":{"bytesValue":"AAEC"}}}')"
echo "3 owner writes record (200):     $(code -X PATCH -H "Authorization: Bearer $TA" -H 'Content-Type: application/json' "$SNAP" -d '{"fields":{"createdAt":{"timestampValue":"2026-01-01T00:00:00Z"},"size":{"integerValue":"3"},"chunks":{"integerValue":"1"},"device":{"stringValue":"test"},"format":{"stringValue":"mnbackup-v1"}}}')"
echo "4 owner reads chunk (200):       $(code -H "Authorization: Bearer $TA" "$SNAP/chunks/0")"
echo "5 other account reads (403):     $(code -H "Authorization: Bearer $TB" "$SNAP/chunks/0")"
echo "6 no sign-in reads (403):        $(code "$SNAP/chunks/0")"
echo "7 extra field rejected (403):    $(code -X PATCH -H "Authorization: Bearer $TA" -H 'Content-Type: application/json' "$SNAP/chunks/1" -d '{"fields":{"data":{"bytesValue":"AA=="},"name":{"stringValue":"x"}}}')"
echo "8 other path rejected (403):     $(code -X PATCH -H "Authorization: Bearer $TA" -H 'Content-Type: application/json' "$FS/other/x" -d '{"fields":{}}')"
echo "9 key without app (403):         $(code -H 'Content-Type: application/json' "$ID/accounts:signUp?key=$K" -d '{"returnSecureToken":true}')"
code -X DELETE -H "Authorization: Bearer $TA" "$SNAP/chunks/0" >/dev/null; code -X DELETE -H "Authorization: Bearer $TA" "$SNAP" >/dev/null
for T in "$TA" "$TB"; do code "${HD[@]}" "$ID/accounts:delete?key=$K" -d "{\"idToken\":\"$T\"}" >/dev/null; done
echo "cleanup done"
