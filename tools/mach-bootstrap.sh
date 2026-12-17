# Runs in the MozillaBuild shell, in the Firefox tree (tools/local.sh setup): the Android SDK, JDK and Gradle mach
# needs, then one artifact build so Gradle tasks can run (prebuilt GeckoView: only Kotlin and resources compile).
. /f/kiwifox/tools/mach-common.sh
./mach --no-interactive bootstrap --application-choice "GeckoView/Firefox for Android Artifact Mode" \
  && ensure_configured
echo "BOOTSTRAP_EXIT=$?"
