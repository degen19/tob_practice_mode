#!/bin/sh
# run_recorder_replay.sh RECORDING.jsonl [SIZE]: a tob-recorder Nylocas room replayed on a local test server (puppet mode,
# see recorder_extract.py) and compared with the real room (compare_replay.py). Run from anywhere; needs the server
# built (./gradlew -q :server:app:classes) and nothing else running it. Work files go to /home/claude/work/replay.
set -e
REPO=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
W=/home/claude/work/replay
mkdir -p $W/scripts $W/logs
[ -f $W/one.params ] || echo "" > $W/one.params
NAME=$(basename "$1" .jsonl)
python3 "$REPO/tools/nylo-sim/replay/recorder_extract.py" "$1" "$W/scripts/$NAME.tsv"
SIZE=${2:-$(grep -c '^player' "$W/scripts/$NAME.tsv")}
cd "$REPO"
while pgrep -f "[G]ameServerKt" >/dev/null; do sleep 2; done
LOG=$W/logs/$NAME.log
(TOB_NYLO_REPLAY=$W/scripts/$NAME.tsv TOB_TRIO_SIZE=$SIZE TOB_TRIO=1 TOB_TRIO_ROOM=nylo TOB_TRIO_PARAMS=$W/one.params GAME_TICK_MS=60 timeout 1700 ./gradlew -q :server:app:run > "$LOG" 2>&1 &)
for i in $(seq 120); do sleep 10; grep -aq "nyloreplay.*end" "$LOG" && break; done
pkill -f "[G]ameServerKt" || true
sleep 2
python3 "$REPO/tools/nylo-sim/replay/compare_replay.py" "$W/scripts/${NAME}_real.json" "$LOG"
