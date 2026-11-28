#!/bin/sh
# usage: quad_traced.sh LOGPATH  -> traced 12-room 4s batch, recordings in LOGPATH minus .log plus _rec
cd /home/claude/tob_practice_mode || exit 1
sleep 20
TOB_TRIO_SIZE=4 TOB_TRIO_TRACE=1 sh tools/bot-batch/batch.sh maiden tools/bot-batch/blank12.params "$1" > /dev/null
d="${1%.log}_rec"; mkdir -p "$d"; cp .data/recordings/maiden* "$d/"
