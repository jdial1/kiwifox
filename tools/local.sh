#!/usr/bin/env bash
# Local KiwiFox builds on this PC, in the Firefox tree named in local.conf (TAG, TREE). Run from Git Bash:
#   bash tools/local.sh setup     shallow-clone Firefox TAG into TREE (or move TREE to TAG) and bootstrap mach
#   bash tools/local.sh compile   apply KiwiFox to the clean tree and compile the Kotlin (debug variant, -Werror
#                                 as in CI; KIWI_VARIANT=Release for the release variant)
#   bash tools/local.sh build     apply, stamp and build the release APKs (signed with ~/.android/debug.keystore,
#                                 the key CI signs with, so they install as updates)
#   bash tools/local.sh shots-vscode  render the VS Code catalogue themes (tools/vscode-shots.sh)
#   bash tools/local.sh dev       quick phone build: apply, build the arm64 APK without R8 shrinking and release
#                                 lint, and install it on the adb phone (several times faster than build; not for
#                                 releases)
#   bash tools/local.sh test [P]  apply and run the KiwiFox unit tests (P: a Gradle --tests pattern, for example
#                                 org.mozilla.fenix.kiwifox.CssIconExtractorTest)
#   bash tools/local.sh install   install the arm64 APK of the last build on the adb phone (ADB_SERIAL to pick one)
#   bash tools/local.sh release   publish the last build as a GitHub release (tools/release.sh: committed, pushed)
# mach runs in the MozillaBuild shell (run-mach.cmd); its output goes to local-<command>.log in the repo root.
set -euo pipefail
cd "$(dirname "$0")/.."
conf() { sed -n "s/^$1=//p" local.conf | tr -d '\r'; }
TAG=$(conf TAG)
TREE=$(conf TREE)
APKS=$TREE/objdir-kiwifox/gradle/build/mobile/android/fenix/app/outputs/apk/release

# Runs a script from tools/ in the MozillaBuild shell, in TREE; passes when the script printed <MARK>_EXIT=0.
mach_script() {
  local script=$1 mark=$2 log=local-$3.log
  echo "running $script in $TREE (log: $log)"
  cmd.exe //c "F:\\kiwifox\\run-mach.cmd /f/kiwifox/tools/$script" </dev/null >"$log" 2>&1 || true
  if grep -q "^${mark}_EXIT=0" "$log"; then
    echo "$3: OK"
  else
    grep -E "^e: |error:|FAILURE|What went wrong" "$log" | head -40 || true
    echo "$3: FAILED (see $log)"
    exit 1
  fi
}

# The tree back to upstream TAG, then KiwiFox applied (apply_kiwifox.py anchors need pristine files).
apply_tree() {
  [ -d "$TREE/.git" ] || { echo "no Firefox tree at $TREE: run 'bash tools/local.sh setup'"; exit 1; }
  # KiwiFox changes only mobile/android: resetting just that folder skips a check of the whole Firefox tree.
  # core.fsmonitor (set by setup) makes Git's checks fast on Windows.
  git -C "$TREE" checkout -q -- mobile/android
  # KiwiFox's own added files; ignored files (objdir, Gradle caches) stay.
  git -C "$TREE" clean -fdq -- mobile/android
  python apply_kiwifox.py "$TREE" app.json >local-apply.log 2>&1 || { tail -5 local-apply.log; exit 1; }
  echo "applied KiwiFox $(git rev-parse --short HEAD)$( [ -n "$(git status --porcelain --untracked-files=no)" ] && echo ' + uncommitted changes') to $TAG"
}

case "${1:-}" in
  setup)
    if [ ! -d "$TREE/.git" ]; then
      # Long paths: some Firefox test files pass Windows' 260-character limit and fail the checkout.
      git -c core.longpaths=true clone --depth 1 -b "$TAG" https://github.com/mozilla-firefox/firefox "$TREE"
      git -C "$TREE" config core.longpaths true
      git -C "$TREE" config core.fsmonitor true
      git -C "$TREE" config core.untrackedCache true
    elif [ "$(git -C "$TREE" rev-parse -q --verify "refs/tags/$TAG^{commit}" || true)" != "$(git -C "$TREE" rev-parse HEAD)" ]; then
      git -C "$TREE" fetch --depth 1 origin tag "$TAG"
      git -C "$TREE" checkout -q -f "$TAG"
      git -C "$TREE" clean -fdq -- mobile/android
    fi
    mach_script mach-bootstrap.sh BOOTSTRAP setup
    ;;
  compile)
    apply_tree
    mach_script mach-compile.sh COMPILE compile
    ;;
  test)
    apply_tree
    export KIWI_TESTS=${2:-org.mozilla.fenix.kiwifox.*}
    mach_script mach-test.sh TEST test
    grep -E "tests completed|FAILED$" local-test.log | head -20 || true
    ;;
  shots-vscode)
    apply_tree
    mach_script vscode-shots.sh SHOT shots-vscode
    ;;
  contrast)
    apply_tree
    mach_script contrast-audit.sh AUDIT contrast
    ;;
  previews)
    apply_tree
    mach_script catalog-previews.sh PREVIEW previews
    cp /f/kiwifox-dl/previews/out/catalog-previews.json /f/kiwifox/kiwifox-src/mobile/android/fenix/app/src/main/assets/kiwifox/catalog-previews.json
    echo "copied catalog-previews.json into the app assets"
    ;;
  dev)
    start=$SECONDS
    apply_tree
    KIWI_DEV=1 mach_script mach-build.sh BUILD dev
    adb ${ADB_SERIAL:+-s "$ADB_SERIAL"} install -r "$APKS/fenix-arm64-v8a-release.apk" </dev/null
    echo "dev build and install: $(( (SECONDS - start) / 60 )) min $(( (SECONDS - start) % 60 )) s"
    ;;
  build)
    apply_tree
    mach_script mach-build.sh BUILD build
    ls -la "$APKS"/*.apk
    ;;
  install)
    apk=$(ls "$APKS"/fenix-arm64-v8a-release.apk)
    adb ${ADB_SERIAL:+-s "$ADB_SERIAL"} install -r "$apk"
    ;;
  release)
    bash tools/release.sh
    ;;
  *)
    sed -n '2,15p' "$0"
    exit 1
    ;;
esac
