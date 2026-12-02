#!/bin/sh
# run_list.sh LIST: replays every script named in LIST, one server run each -> logs/<name>.log
cd /home/claude/tob_practice_mode
for name in $(cat /home/claude/work/replay/$1); do
  n=${name%%_*}
  log=/home/claude/work/replay/logs/${name%.tsv}.log
  [ -s "$log" ] && grep -aq "nyloreplay.*end" "$log" && continue
  TOB_TRIO_TRACE=1 TOB_NYLO_REPLAY=/home/claude/work/replay/scripts/$name TOB_TRIO_SIZE=$n timeout 600 sh /home/claude/work/batch.sh nylo /home/claude/work/replay/one.params $log > /dev/null 2>&1
  echo "$name $(grep -a 'nyloreplay.*end' $log | cut -d' ' -f4-) $(date +%H:%M)"
done
echo all done
