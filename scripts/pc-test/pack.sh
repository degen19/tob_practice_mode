#!/bin/sh
# pack.sh <id> [ref]: the public tree (no bots) of [ref] as /mnt/user-data/outputs/<id>.tgz, for .test\trees on the
# owner's PC (test.ps1 builds and checks it there). FULL=1: the whole tree, bots too (it only goes to the owner's PC).
set -e
id=$1
ref=${2:-HEAD}
here=$(cd "$(dirname "$0")/../.." && pwd)
work=/tmp/pc-test-export
rm -rf "$work" && mkdir -p "$work" && git -C "$work" init -q
git -C "$work" config user.name pc-test && git -C "$work" config user.email pc-test@localhost
if [ -n "${FULL:-}" ]; then git -C "$here" archive "$ref" | tar -x -C "$work"; else "$here/scripts/export-public.sh" "$work" "$ref" > /dev/null; fi
mkdir -p /mnt/user-data/outputs
# tools/blert is replay data the server never reads
tar -czf "/mnt/user-data/outputs/$id.tgz" -C "$work" --exclude=./.git --exclude=./tools/blert --exclude=./docs --exclude=./osrs-dumps --exclude=./tools/wiki-dumping .
ls -la "/mnt/user-data/outputs/$id.tgz"
