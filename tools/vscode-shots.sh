# Render the VS Code catalogue themes (light + dark) with KiwiThemeScreenshotTest. Needs the themes' .vsix
# files from Open VSX in F:/kiwifox-dl/vsix as <publisher>_<name>.vsix. PNGs go to F:/kiwifox-dl/shots-vscode.
# Run with: bash tools/local.sh shots-vscode
set -x
export KIWIFOX_SHOT_DIR=F:/kiwifox-dl/shots-vscode/out
mkdir -p "$KIWIFOX_SHOT_DIR"
cat > /f/kiwifox-dl/shots-vscode/shots.properties <<PROPS
only=vscode-
vscode_dir=F:/kiwifox-dl/vsix
PROPS
. /f/kiwifox/tools/mach-common.sh
ensure_configured && ./mach gradle $GRADLE_FLAGS fenix:testDebugUnitTest --tests "org.mozilla.fenix.kiwifox.KiwiThemeScreenshotTest" -i > /f/kiwifox/shots-vscode.log 2>&1
echo "SHOT_EXIT=$?"
