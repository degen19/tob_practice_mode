#!/bin/sh
# ab.sh <name> <rounds> <dirA> <dirB>: interleaved A/B, each round one 12-room batch per side; a side's dir holds
# NyloCrew.kt, NyloPolicy.kt and nylo_policy.tsv, copied into the tree and compiled before its batch
cd /home/claude/tob_practice_mode
S=content/raids/tob-bloat/src/main
put() { cp $1/NyloCrew.kt $1/NyloPolicy.kt $S/kotlin/org/rsmod/content/raids/tob/solo/; cp $1/nylo_policy.tsv $S/resources/tob/; }
for i in $(seq ${START:-1} $2); do
  for side in A B; do
    if [ $side = A ]; then put $3; else put $4; fi
    sh tools/bot-batch/batch.sh nylo tools/bot-batch/blank12.params /tmp/ab.log > /home/claude/work/batch/${1}${side}_$i.txt 2>&1
    cp /tmp/ab.log /dev/null
    grep 'nylocas trio' /home/claude/work/batch/${1}${side}_$i.txt > /dev/null || true
    echo "round $i $side: $(grep -c 'Vasilias at room tick' /home/claude/work/batch/${1}${side}_$i.txt) rooms"
  done
done
put $4
