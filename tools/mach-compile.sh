# Runs in the MozillaBuild shell, in the Firefox tree (tools/local.sh compile). Compiles the Kotlin of the debug
# variant: the same main sources and the same -Werror (Mozilla's conventions plugin sets it on every Kotlin
# compile) as CI's release build, without R8 and release lint, so it ends in seconds to a few minutes.
# KIWI_VARIANT=Release compiles the release variant instead.
. /f/kiwifox/tools/mach-common.sh
ensure_configured && ./mach gradle $GRADLE_FLAGS "fenix:compile${KIWI_VARIANT:-Debug}Kotlin"
echo "COMPILE_EXIT=$?"
