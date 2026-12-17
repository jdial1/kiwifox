# Runs in the MozillaBuild shell, in the Firefox tree (tools/local.sh test). Runs Fenix's debug unit tests of
# the classes in KIWI_TESTS (a Gradle --tests pattern; default: all KiwiFox tests).
. /f/kiwifox/tools/mach-common.sh
ensure_configured && ./mach gradle $GRADLE_FLAGS fenix:testDebugUnitTest --tests "${KIWI_TESTS:-org.mozilla.fenix.kiwifox.*}"
echo "TEST_EXIT=$?"
