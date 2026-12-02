#!/bin/sh
# export-public.sh <clone-of-public-repo> [ref]
# Replaces the public mirror's files with [ref] (HEAD by default) minus everything in public-exclude.txt, drops the bot
# gamevals from .data, refuses if any bot code is left, then commits. Pushing is left to the caller.
set -e
dest=$1
ref=${2:-HEAD}
here=$(cd "$(dirname "$0")/.." && pwd)
[ -d "$dest/.git" ] || { echo "usage: $0 <git clone of the public repo> [ref]" >&2; exit 2; }
cd "$dest"
git ls-files -z | xargs -0 -r rm -f
git -C "$here" archive "$ref" | tar -x -C "$dest"
while read -r path; do [ -n "$path" ] && rm -rf "$dest/$path"; done < "$here/scripts/public-exclude.txt"
names=$(sed -n 's/^\([a-z0-9_]*\) *=.*/\1/p' "$here/content/other/bots/src/main/resources/gamevals.toml")
for f in .data/gamevals/*.rscm; do
    for n in $names; do sed -i "/^$n=/d" "$f"; done
done
classes=$(grep -rhoE '^(data |enum |sealed |abstract |internal |private )*(class|object|interface) [A-Z][A-Za-z0-9]+' \
    "$here/content/other/bots" "$here/content/raids/tob-bots" --include=*.kt | awk '{print $NF}' | sort -u)
leaks=""
for c in $classes; do
    [ ${#c} -ge 6 ] || continue
    hits=$(grep -rlw --include=*.kt --include=*.kts --include=*.patch --include=*.sh --include=*.py --include=*.js --include=*.mjs "$c" . 2>/dev/null | grep -v '^./.git/' || true)
    [ -n "$hits" ] && leaks="$leaks\n$c: $hits"
done
for n in $names; do
    hits=$(grep -rlw "$n" . 2>/dev/null | grep -v '^./.git/' || true)
    [ -n "$hits" ] && leaks="$leaks\n$n: $hits"
done
if [ -n "$leaks" ]; then printf "bot code left in the export:$leaks\n" >&2; exit 1; fi
git add -A
if git diff --cached --quiet; then echo "No changes since the last export."; else
    git commit -q -m "Sync with dev $(git -C "$here" rev-parse --short "$ref")" && git log --oneline -1
fi
