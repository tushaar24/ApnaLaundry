#!/bin/sh
# Xcode Cloud: runs after xcodebuild in every action (even a failed one).
# For a Build action made for "Any iOS Simulator Device", zip MyLaundry.app and upload it to
# Revyl, so the build can be run on Revyl's iOS simulators. Revyl only takes simulator builds
# (.app / zipped .app), never a device .ipa — so archives (TestFlight / App Store) are skipped.
#
# Workflow environment variables (Xcode Cloud → workflow → Environment):
#   REVYL_API_KEY     (mark it Secret)   Revyl API key
#   REVYL_IOS_APP_ID                     the Revyl app id of "MyLaundry iOS"
set -eu

[ "${CI_XCODEBUILD_ACTION:-}" = "build" ] || exit 0
if [ "${CI_XCODEBUILD_EXIT_CODE:-1}" != "0" ]; then
  echo "xcodebuild failed; nothing to send to Revyl."
  exit 0
fi
if [ -z "${REVYL_API_KEY:-}" ] || [ -z "${REVYL_IOS_APP_ID:-}" ]; then
  echo "REVYL_API_KEY / REVYL_IOS_APP_ID not set on this workflow; skipping the Revyl upload."
  exit 0
fi

app="$(find "$CI_DERIVED_DATA_PATH/Build/Products" -maxdepth 2 -type d \
  -path '*-iphonesimulator/MyLaundry.app' | head -n 1)"
if [ -z "$app" ]; then
  echo "No simulator MyLaundry.app found. Is this Build action set to 'Any iOS Simulator Device'?"
  exit 0
fi

zip="$CI_WORKSPACE_PATH/MyLaundry-simulator.zip"
ditto -c -k --sequesterRsrc --keepParent "$app" "$zip"

if ! command -v revyl >/dev/null; then
  python3 -m pip install --user --quiet revyl
  PATH="$(python3 -c 'import site; print(site.USER_BASE)')/bin:$PATH"
fi

version="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$app/Info.plist")"
set -- build upload --file "$zip" --app "$REVYL_IOS_APP_ID" \
  --version "$version-xc$CI_BUILD_NUMBER" --branch base --json --yes \
  --repo tushaar24/ApnaLaundry --commit "$CI_COMMIT"
[ -n "${CI_PULL_REQUEST_NUMBER:-}" ] && set -- "$@" --pr "$CI_PULL_REQUEST_NUMBER"
revyl "$@"
echo "Uploaded $version (Xcode Cloud build $CI_BUILD_NUMBER, ${CI_COMMIT}) to Revyl."
