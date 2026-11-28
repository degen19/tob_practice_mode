#!/bin/sh
# run.sh <size> <teams> <outdir>: one server run of <teams> Xarpus bot teams of <size> (run from the repo root).
# Writes <outdir>/res.txt (one result line a team) and copies the rooms' recordings into <outdir>.
SIZE=$1; N=$2; OUT=$3
mkdir -p "$OUT"; LOG="$OUT/server.log"
pkill -f "[G]ameServerKt"; sleep 1
rm -f .data/recordings/xarpus-*
(TOB_TRIO_TRACE=${TRACE:-} GAME_TICK_MS=60 TOB_TRIO=$N TOB_TRIO_ROOM=xarpus TOB_TRIO_SIZE=$SIZE timeout 3000 ./gradlew -q :server:app:run --no-configuration-cache > "$LOG" 2>&1 &)
i=0
while [ "$(grep -ac "xarpus trio" "$LOG")" -lt "$N" ] && [ $i -lt 900 ]; do sleep 3; i=$((i+1)); done
pkill -f "[G]ameServerKt"; sleep 2
grep -a "xarpus trio" "$LOG" | sed 's/.*xarpus trio //' > "$OUT/res.txt"
cp .data/recordings/xarpus-* "$OUT/" 2>/dev/null
cat "$OUT/res.txt"
