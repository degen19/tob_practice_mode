#!/bin/sh
# ab3.sh <name> <rounds> <dirA> <dirB> [size]: interleaved A/B; each side's dir holds solo-package .kt files and
# tob/*.tsv resources, copied into the tree (and compiled) before its 12-room batch
cd /home/claude/tob_practice_mode
K=content/raids/tob-bloat/src/main/kotlin/org/rsmod/content/raids/tob/solo
R=content/raids/tob-bloat/src/main/resources/tob
for i in $(seq ${START:-1} $2); do
  for side in A B; do
    if [ $side = A ]; then d=$3; else d=$4; fi
    for f in $d/*.kt; do cp $f $K/; done
    for f in $d/*.tsv; do cp $f $R/; done
    ./gradlew -q :server:app:classes --max-workers=1 > /tmp/ab3c.log 2>&1 || { echo "compile failed $side"; exit 1; }
    TOB_TRIO_SIZE=${5:-3} sh tools/bot-batch/batch.sh nylo tools/bot-batch/blank12.params /tmp/ab3.log > /home/claude/work/batch/${1}${side}_$i.txt 2>&1
    echo "round $i $side: $(grep -c 'Vasilias at room tick' /home/claude/work/batch/${1}${side}_$i.txt) rooms"
  done
done
for f in $4/*.kt; do cp $f $K/; done
for f in $4/*.tsv; do cp $f $R/; done
