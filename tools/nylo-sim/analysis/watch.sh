#!/bin/sh
# watch.sh <teams:runs> <log> [size]: ::nylo<size> bots by headless watchers, restarting via the potato; prints each run's line
cd /home/claude/tob_practice_mode
while pgrep -f "[G]ameServerKt" >/dev/null; do sleep 2; done
T=${1%%:*}; R=${1##*:}; N=$((T * R))
(GAME_TICK_MS=60 TOB_WATCH=$1 TOB_TRIO_SIZE=${3:-3} timeout 1800 ./gradlew -q :server:app:run > "$2" 2>&1 &)
sleep 30
while [ "$(grep -ac "nylocas trio" "$2")" -lt "$N" ] && pgrep -f "[G]ameServerKt" >/dev/null; do sleep 3; done
pkill -f "[G]ameServerKt"; sleep 2
grep -a "nylocas trio" "$2"
