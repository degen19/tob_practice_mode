#!/bin/sh
# ab2.sh <name> <rounds> <dirA> <dirB> <size>: interleaved A/B at a party size; each side's dir holds resource
# files (tob/*.tsv) copied into the tree before its 12-room batch
cd /home/claude/tob_practice_mode
R=content/raids/tob-bloat/src/main/resources/tob
for i in $(seq ${START:-1} $2); do
  for side in A B; do
    if [ $side = A ]; then d=$3; else d=$4; fi
    cp $d/*.tsv $R/
    TOB_TRIO_SIZE=$5 sh tools/bot-batch/batch.sh nylo tools/bot-batch/blank12.params /tmp/ab2.log > /home/claude/work/batch/${1}${side}_$i.txt 2>&1
    echo "round $i $side: $(grep -c 'Vasilias at room tick' /home/claude/work/batch/${1}${side}_$i.txt) rooms"
  done
done
cp $3/*.tsv $R/
