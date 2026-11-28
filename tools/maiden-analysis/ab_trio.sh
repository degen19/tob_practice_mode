#!/bin/sh
# ab_trio.sh PREFIX N : N traced trio batches of 12 into /tmp/PREFIX<i>.log
cd /home/claude/tob_practice_mode || exit 1
i=1
while [ $i -le $2 ]; do sleep 15; TOB_TRIO_TRACE=1 sh tools/bot-batch/batch.sh maiden tools/bot-batch/blank12.params /tmp/$1$i.log > /dev/null; i=$((i+1)); done
