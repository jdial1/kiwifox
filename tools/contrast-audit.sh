# Check every theme's text and icon contrast (KiwiThemeScreenshotTest "audit text contrast of every theme"):
# bundled, catalogue (F:/kiwifox-dl/catalog), AMO (F:/kiwifox-dl/amo/xpi) and VS Code (F:/kiwifox-dl/vsix)
# themes, light and dark. Writes F:/kiwifox-dl/contrast/out/contrast-audit.txt.
# Run with: bash tools/local.sh contrast
set -x
export KIWIFOX_SHOT_DIR=F:/kiwifox-dl/contrast/out
export KIWIFOX_AMO_DIR=F:/kiwifox-dl/amo/xpi
export KIWIFOX_CATALOG_DIR=F:/kiwifox-dl/catalog
mkdir -p "$KIWIFOX_SHOT_DIR"
cat > /f/kiwifox-dl/contrast/shots.properties <<PROPS
vscode_dir=F:/kiwifox-dl/vsix
PROPS
. /f/kiwifox/tools/mach-common.sh
ensure_configured && ./mach gradle $GRADLE_FLAGS fenix:testDebugUnitTest --tests "org.mozilla.fenix.kiwifox.KiwiThemeScreenshotTest.audit*" -i > /f/kiwifox/contrast.log 2>&1
echo "AUDIT_EXIT=$?"
