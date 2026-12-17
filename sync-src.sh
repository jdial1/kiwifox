# Copy kiwifox-src/ (and theme JSON assets with their header image folders) over the already-applied
# Firefox tree, without re-running apply_kiwifox.py (which needs a pristine tree). Use after editing
# files under kiwifox-src/ or theme/.
cd "$(dirname "$0")"
TREE=$(sed -n "s/^TREE=//p" local.conf | tr -d "\r")
cp -r kiwifox-src/. "$TREE"/
A="$TREE"/mobile/android/fenix/app/src/main/assets/kiwifox/themes
cp theme/*.json "$A"/
for d in theme/*/; do [ -d "$d" ] && cp -r "$d" "$A"/; done
echo synced
