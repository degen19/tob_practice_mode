#!/bin/sh
# run.sh RECORDING.jsonl ROOM [SIZE]: one room of a tob-recorder raid replayed on a local test server (RoomReplay.kt) and
# compared with the real room (compare.py). Needs the server built and nothing else running it.
set -e
REPO=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
W=/home/claude/work/replay/rooms
mkdir -p $W
NAME=$(basename "$1" .jsonl)_$2
python3 "$REPO/tools/room-replay/extract.py" "$1" "$2" "$W/$NAME.tsv"
SIZE=${3:-$(grep -c '^player' "$W/$NAME.tsv")}
ROOMKEY=$(echo "$2" | tr 'A-Z' 'a-z')
cd "$REPO"
while pgrep -f "[G]ameServerKt" >/dev/null; do sleep 2; done
LOG=$W/$NAME.log
(TOB_ROOM_REPLAY=$W/$NAME.tsv TOB_TRIO_SIZE=$SIZE TOB_TRIO=1 TOB_TRIO_ROOM=$ROOMKEY GAME_TICK_MS=60 timeout 1700 ./gradlew -q :server:app:run > "$LOG" 2>&1 &)
for i in $(seq 120); do sleep 10; grep -aq "trio .*replay" "$LOG" && break; done
pkill -f "[G]ameServerKt" || true
sleep 2
python3 "$REPO/tools/room-replay/compare.py" "$2" "$W/${NAME}_real.json" "$LOG"
