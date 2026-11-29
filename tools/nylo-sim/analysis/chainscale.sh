#!/bin/sh
# chainscale.sh <scale> <name> <from k> <to k>: training chunks in the branch sim, <name><k-1>.json -> <name><k>.json
cd /home/claude/tob_practice_mode/tools/nylo-sim
S=$1; N=$2
for k in $(seq $3 $4); do
  prev=/home/claude/work/$N$((k - 1)).json
  [ -f $prev ] || { echo "no $prev, stopping"; exit 1; }
  timeout 560 node train.js scale=$S gens=400 pop=48 seeds=16 init=$prev out=/home/claude/work/$N$k.json > /home/claude/work/$N$k.log 2>&1
  [ -f /home/claude/work/$N$k.json ] || cp $prev /home/claude/work/$N$k.json
  echo "chunk $k: $(node -e "const j=require('/home/claude/work/$N$k.json');console.log('gen',j.gen,'val',j.val.boss)")"
done
