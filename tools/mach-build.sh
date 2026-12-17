# Runs in the MozillaBuild shell, in the Firefox tree (tools/local.sh build). Stamps the build for KiwiUpdater
# (number = UTC yyyyMMddHHmm, commit, whether the repo had uncommitted changes: tools/release.sh publishes only
# clean builds), then builds the release APKs.
# KIWI_DEV=1 (tools/local.sh dev): a quick build for the phone: no R8 shrinking (-PdisableOptimization, the
# switch Mozilla's CI uses for test builds), the arm64 APK only (-PbenchmarkTest) and no release lint. It is
# bigger and a little slower at runtime; the stamp marks it "dev" and tools/release.sh refuses it.
. /f/kiwifox/tools/mach-common.sh
KIWI=/f/kiwifox
TAG=$(sed -n "s/^TAG=//p" $KIWI/local.conf | tr -d "\r")
STAMP_DIR=mobile/android/fenix/app/src/main/assets/kiwifox
mkdir -p "$STAMP_DIR"
DIRTY=false; [ -n "$(git -C $KIWI status --porcelain --untracked-files=no)" ] && DIRTY=true
DEV=false; [ "${KIWI_DEV:-}" = 1 ] && DEV=true
printf '{"build": %s, "commit": "%s", "dirty": %s, "dev": %s, "firefox": "%s"}\n' "$(date -u +%Y%m%d%H%M)" "$(git -C $KIWI rev-parse HEAD)" "$DIRTY" "$DEV" "$TAG" \
  > "$STAMP_DIR/build.json"
cat "$STAMP_DIR/build.json"
EXTRA=""
[ "$DEV" = true ] && EXTRA="-PdisableOptimization -PbenchmarkTest -x lintVitalRelease"
ensure_configured && ./mach gradle $GRADLE_FLAGS $EXTRA fenix:assembleRelease
echo "BUILD_EXIT=$?"
