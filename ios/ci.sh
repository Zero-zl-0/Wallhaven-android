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
        grep -A 4 -E 'error:|failed \(|Failing tests:|Test Case .* failed|Testing failed:|Assertion Failure|Unable to find a destination|Fatal error|Testing cancelled|failed to|Failed to|timed out|Early unexpected exit|crashed' "$log" | tail -35 | while IFS= read -r issue; do
            echo "::error::${issue:0:1000}"
        done
        exit 1
    fi
    tail -12 "$log"
}
if [[ $stage == device || $stage == all ]]; then
    run_xcode device -configuration Release -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
fi
if [[ $stage == simulator || $stage == all ]]; then
    sdk_version=$(xcrun --sdk iphonesimulator --show-sdk-version)
    device=$(xcrun simctl list devices available -j | python3 -c '
import json,sys
devices = json.load(sys.stdin)["devices"]
sdk = sys.argv[1].replace(".", "-")
ios = [key for key in devices if ".iOS-" in key]
ios.sort(key=lambda key: (key.endswith("iOS-"+sdk), key), reverse=True)
print(next((dev["udid"] for runtime in ios for dev in devices[runtime] if dev["name"].startswith("iPhone")), ""))
' "$sdk_version")
    if [[ -z "$device" ]]; then
        echo "::error::No iPhone simulator available for SDK $sdk_version"
        exit 1
    fi
    echo "$device" > build/simulator
    if ! xcrun simctl bootstatus "$device" -b; then
        echo "::error::Simulator failed to boot for SDK $sdk_version"
        exit 1
    fi
fi
if [[ $stage == test || $stage == all ]]; then
    device=$(cat build/simulator)
    run_xcode tests -configuration Debug -sdk iphonesimulator -destination "platform=iOS Simulator,id=$device" -parallel-testing-enabled NO test
    if ! grep -E "Executed [1-9][0-9]* tests?, with 0 failures" build/tests.log; then
        echo "::error::No passing XCTest suite reported"
        exit 1
    fi
fi
if [[ $stage != package && $stage != all ]]; then exit 0; fi
trap 'echo "::error::Packaging stopped on line $LINENO"' ERR
app=build/DerivedData/Build/Products/Release-iphoneos/Wallhaven.app
version=$(/usr/libexec/PlistBuddy -c "Print CFBundleShortVersionString" "$app/Info.plist")
if [[ ${GITHUB_REF_TYPE:-} == tag && "${GITHUB_REF_NAME}" != "ios-v$version" ]]; then
    echo "::error::版本号与标签不一致"
    exit 1
fi
ipa="Wallhaven-Pixiv-iOS-v$version-unsigned.ipa"
plutil -lint "$app/Info.plist"
plutil -extract NSPhotoLibraryUsageDescription raw "$app/Info.plist"
lipo "$app/Wallhaven" -verify_arch arm64
test -f "$app/Assets.car"
mkdir -p build/Payload
ditto "$app" build/Payload/Wallhaven.app
(cd build && ditto -c -k --keepParent Payload "$ipa" && unzip -tq "$ipa" && shasum -a 256 "$ipa" > "$ipa.sha256")
cat build/*.sha256
