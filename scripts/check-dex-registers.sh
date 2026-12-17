#!/usr/bin/env bash
# Lists the app's methods that use 240+ registers in a debug / preview APK.
#
# Why: past 256 registers D8 (debug builds, no R8) shuffles values through low registers, and for
# NewOrderScreen it emitted a non-object move for a String. ART then rejects the whole class:
# "VerifyError ... copy1 v0<-v291 type=Precise Reference: java.lang.String" (9 Nov and 17 Dec 2026).
# Release builds go through R8 and are far smaller, so Play users don't see it, but every debug /
# preview build crashes on that screen. Split big composables before they reach 256.
#
# Usage: scripts/check-dex-registers.sh [app/build/outputs/apk/preview/app-preview.apk]
set -euo pipefail
apk="${1:-app/build/outputs/apk/preview/app-preview.apk}"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
dexdump="$(ls -d "$sdk"/build-tools/*/dexdump | sort -V | tail -1)"
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
unzip -q -o "$apk" 'classes*.dex' -d "$tmp"
found=0
for f in "$tmp"/classes*.dex; do
  while read -r regs cls method; do
    echo "$regs registers  $cls.$method"; [ "$regs" -ge 256 ] && found=1
  done < <("$dexdump" -d "$f" 2>/dev/null | awk '/Class descriptor/{c=$4} /^      name/{m=$3} /registers     :/{ if ($3>=240) print $3, c, m }' | grep dailyworks || true)
done
[ "$found" -eq 0 ] && echo "OK: no app method at 256+ registers" || { echo "FAIL: a method is at 256+ registers (VerifyError risk)"; exit 1; }
