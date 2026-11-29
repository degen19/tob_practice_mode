#!/bin/bash
# nylo_fetch.sh <scale> [count]: the fastest Normal Nylocas rooms of a scale by the waves split (37)
#   -> /home/claude/blertdata/nylo/<scale>/<uuid>.json (+ index.json). Waits out Blert's rate limit.
s=$1; n=${2:-50}; out=/home/claude/blertdata/nylo/$s; mkdir -p $out
curl -s -m 60 "https://blert.io/api/v1/challenges?type=1&mode=11&scale=$s&limit=$n&sort=%2Bsplits:37&extraFields=splits:37&options=fullRecordings" > $out/index.json
for id in $(python3 -I -c "import json,sys;[print(c['uuid']) for c in json.load(open(sys.argv[1]))]" $out/index.json); do
  f=$out/$id.json
  for try in 1 2 3 4; do
    python3 -I -c "import json,sys;sys.exit(0 if isinstance(json.load(open(sys.argv[1])),list) else 1)" $f 2>/dev/null && break
    curl -s -m 120 "https://blert.io/api/v1/raids/tob/$id/events?stage=12" > $f
    python3 -I -c "import json,sys;sys.exit(0 if isinstance(json.load(open(sys.argv[1])),list) else 1)" $f 2>/dev/null || sleep 40
  done
  sleep 0.5
done
echo "scale $s: $(ls $out | grep -vc index) rooms"
