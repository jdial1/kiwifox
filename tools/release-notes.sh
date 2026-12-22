# Release notes lines for the commits in a git range (e.g. build-202612200043..HEAD): each commit's title
# as "- title", then the "- " lines of its message body as "  - detail" (wrapped lines joined), without
# the Co-Authored-By trailers. KiwiFox's change log (KiwiChangelog.kt) shows both levels.
# Used by tools/release.sh and .github/workflows/build.yml:  bash tools/release-notes.sh <range>
git log --format='%x01%s%n%b' "$@" | awk '
  function flush() { if (detail != "") { print "  - " detail; detail = "" } }
  /^\x01/ { flush(); print "- " substr($0, 2); next }
  /^Co-Authored-By:/ { next }
  /^- / { flush(); detail = substr($0, 3); next }
  /^  +[^ -]/ { if (detail != "") { sub(/^ +/, ""); detail = detail " " $0 }; next }
  { flush() }
  END { flush() }
'
