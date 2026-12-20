#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
stage=${1:-all}
mkdir -p build
if [[ $stage == project || $stage == all ]]; then
    xcodebuild -version
    command -v xcodegen >/dev/null || HOMEBREW_NO_AUTO_UPDATE=1 brew install xcodegen
    xcodegen generate
fi
run_xcode() {
    local log="build/$1.log"
    shift
    if ! xcodebuild -project Wallhaven.xcodeproj -scheme Wallhaven -derivedDataPath build/DerivedData -destination-timeout 60 "$@" >"$log" 2>&1; then
        tail -100 "$log"
        grep -E 'error:|failed \(|Failing tests:|Test Case .* failed|Testing failed:|Assertion Failure|Unable to find a destination|Fatal error|Testing cancelled' "$log" | sort -u | head -30 | while IFS= read -r issue; do
            echo "::error::${issue:0:1000}"
        done
        exit 1
    fi
    tail -12 "$log"
}
if [[ $stage == device || $stage == all ]]; then
    run_xcode device -configuration Release -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
fi
if [[ $stage == test || $stage == all ]]; then
    device=$(xcodebuild -project Wallhaven.xcodeproj -scheme Wallhaven -showdestinations | python3 -c '
import re,sys
devices = [re.search(r"id:\s*([a-fA-F0-9-]{36})", line) for line in sys.stdin
           if "iOS Simulator" in line and "iPhone" in line and "error:" not in line]
print(next(m.group(1) for m in devices if m))
')
    xcrun simctl boot "$device" || true
    run_xcode tests -configuration Debug -destination "platform=iOS Simulator,id=$device" -parallel-testing-enabled NO test
    grep -E "Executed [1-9][0-9]* tests?, with 0 failures" build/tests.log
fi
if [[ $stage != package && $stage != all ]]; then exit 0; fi
app=build/DerivedData/Build/Products/Release-iphoneos/Wallhaven.app
version=$(/usr/libexec/PlistBuddy -c "Print CFBundleShortVersionString" "$app/Info.plist")
if [[ ${GITHUB_REF_TYPE:-} == tag && "${GITHUB_REF_NAME}" != "ios-v$version" ]]; then
    echo "::error::版本号与标签不一致"
    exit 1
fi
ipa="Wallhaven-Pixiv-iOS-v$version-unsigned.ipa"
plutil -lint "$app/Info.plist"
plutil -extract NSPhotoLibraryUsageDescription raw "$app/Info.plist"
lipo -verify_arch arm64 "$app/Wallhaven"
test -f "$app/Assets.car"
mkdir -p build/Payload
ditto "$app" build/Payload/Wallhaven.app
(cd build && ditto -c -k --keepParent Payload "$ipa" && unzip -tq "$ipa" && shasum -a 256 "$ipa" > "$ipa.sha256")
cat build/*.sha256
