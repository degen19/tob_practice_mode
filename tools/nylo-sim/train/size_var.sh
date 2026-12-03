#!/bin/sh
# size_var.sh SIZE LABEL BATCHES [ENV=VAL ...]: rooms of SIZE with extra env, logs /tmp/es_LABEL_SIZE_i.log
N=$1; L=$2; B=$3; shift 3
cd /home/claude/tob_practice_mode
for i in $(seq 1 $B); do
  env "$@" TOB_TRIO_TRACE=1 TOB_TRIO_SIZE=$N timeout 1500 sh /home/claude/work/batch.sh nylo tools/bot-batch/blank12.params /tmp/es_${L}_${N}_$i.log > /home/claude/work/batch/${L}_${N}_$i.txt 2>&1
done
echo "$L $N done $(date +%H:%M)"
