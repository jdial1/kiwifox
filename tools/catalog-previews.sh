# Write the catalogue toolbar previews (KiwiThemeScreenshotTest "write catalogue previews") from the local
# AMO .xpi files, .vsix files and catalogue repos to F:/kiwifox-dl/previews/out/catalog-previews.json.
# Run with: bash tools/local.sh previews (it copies the file into the app assets).
set -x
export KIWIFOX_SHOT_DIR=F:/kiwifox-dl/previews/out
export KIWIFOX_AMO_DIR=F:/kiwifox-dl/amo/xpi
export KIWIFOX_CATALOG_DIR=F:/kiwifox-dl/catalog
mkdir -p "$KIWIFOX_SHOT_DIR"
cat > /f/kiwifox-dl/previews/shots.properties <<PROPS
vscode_dir=F:/kiwifox-dl/vsix
PROPS
. /f/kiwifox/tools/mach-common.sh
ensure_configured && ./mach gradle $GRADLE_FLAGS fenix:testDebugUnitTest --tests "org.mozilla.fenix.kiwifox.KiwiThemeScreenshotTest.write*" -i > /f/kiwifox/previews.log 2>&1
echo "PREVIEW_EXIT=$?"
