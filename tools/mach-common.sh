# Sourced by tools/mach-*.sh in the MozillaBuild shell, in the Firefox tree.

# Gradle settings that Firefox's gradle.properties does not set (it already has parallel, configuration cache
# and a 7 GB heap): the local build cache, so unchanged modules come from cache after the tree is reset, and
# a bigger Kotlin compile daemon. Passed here, not in ~/.gradle, so other Gradle projects stay as they are.
GRADLE_FLAGS="--build-cache -Pkotlin.daemon.jvmargs=-Xmx4g"

# `mach build` (configure + prebuilt GeckoView download) only when the objdir is new, or was configured for
# another Firefox tag or another mozconfig. Kotlin and resource changes do not need it.
ensure_configured() {
  local tag key marker=objdir-kiwifox/.kiwifox-configured
  tag=$(sed -n 's/^TAG=//p' /f/kiwifox/local.conf | tr -d '\r')
  key="$tag $(md5sum < /f/kiwifox/mozconfig | cut -c1-32)"
  if [ -f objdir-kiwifox/config.status ] && [ "$(cat "$marker" 2>/dev/null)" = "$key" ]; then
    echo "mach build skipped: objdir already configured for $tag"
    return 0
  fi
  ./mach build || return 1
  echo "$key" > "$marker"
}
