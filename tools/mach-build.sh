# Runs in the MozillaBuild shell, in the Firefox tree (tools/local.sh build). Stamps the build for KiwiUpdater
# (number = UTC yyyyMMddHHmm, commit, whether the repo had uncommitted changes: tools/release.sh publishes only
# clean builds), then builds the release APKs.
. /f/kiwifox/tools/mach-common.sh
KIWI=/f/kiwifox
TAG=$(sed -n "s/^TAG=//p" $KIWI/local.conf | tr -d "\r")
STAMP_DIR=mobile/android/fenix/app/src/main/assets/kiwifox
mkdir -p "$STAMP_DIR"
DIRTY=false; [ -n "$(git -C $KIWI status --porcelain --untracked-files=no)" ] && DIRTY=true
printf '{"build": %s, "commit": "%s", "dirty": %s, "firefox": "%s"}\n' "$(date -u +%Y%m%d%H%M)" "$(git -C $KIWI rev-parse HEAD)" "$DIRTY" "$TAG" \
  > "$STAMP_DIR/build.json"
cat "$STAMP_DIR/build.json"
ensure_configured && ./mach gradle $GRADLE_FLAGS fenix:assembleRelease
echo "BUILD_EXIT=$?"
