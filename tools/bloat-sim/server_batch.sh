#!/bin/bash
# Run N bot rooms of a team size on the local test server and copy the recordings to OUTDIR.
# usage: server_batch.sh SIZE N OUTDIR   (then: python3 behaviour.py server SIZE OUTDIR/*.jsonl)
# usage: batch.sh SIZE N OUTDIR
cd "$(git -C "$(dirname "$0")" rev-parse --show-toplevel)"
pkill -f GameServerKt; sleep 2
before=$(ls .data/recordings | wc -l)
( TOB_TRIO=$2 TOB_TRIO_ROOM=bloat TOB_TRIO_SIZE=$1 GAME_TICK_MS=60 timeout 560 server/app/build/install/app/bin/app > /tmp/batch.log 2>&1 & )
sleep 90
for i in $(seq 47); do [ "$(grep -c 'Bloat killed\|wiped' /tmp/batch.log)" -ge $2 ] && break; sleep 10; done
pkill -f GameServerKt
rm -rf $3; mkdir -p $3
n=$(grep -c 'Bloat killed\|wiped' /tmp/batch.log)
ls -t .data/recordings/bloat-*.jsonl | head -$n | xargs -I{} cp {} $3/
grep "Bloat killed\|wiped" /tmp/batch.log | sed 's/.*trio //' > $3/results.txt
python3 - $3/results.txt <<'PY'
import re,statistics,sys
ls=open(sys.argv[1]).read().splitlines()
t=sorted(int(re.search(r'tick (\d+)',l).group(1)) for l in ls if 'killed' in l)
d=[int(re.search(r'downs (\d+)',l).group(1)) for l in ls if 'killed' in l]
pn=[int(re.search(r'pnecks used (\d+)',l).group(1)) for l in ls if 'killed' in l]
print(len(ls),'rooms, kills',len(t),'median',statistics.median(t) if t else '-','best',t[:3],'1-down',sum(1 for x in d if x==1),'pnecks median',statistics.median(pn) if pn else '-')
PY
