#!/bin/bash
# runall.sh [rooms...]: run each room once with PROJLOG in the scratch tree, logs to proj/server/<room>.log
OUT=$(cd "$(dirname "$0")" && pwd)/server; mkdir -p "$OUT"
cd "${SCRATCH:?set SCRATCH to a server checkout with projlog.patch applied}" || exit 1
ROOMS=${*:-maiden nylo bloat xarpus sote verzik}
printf '\n\n' > /tmp/params2
run() {
    local room=$1 done=$2; shift 2
    pkill -f GameServerKt; sleep 2
    (env PROJLOG=1 GAME_TICK_MS=60 "$@" timeout 600 ./gradlew -q :server:app:run > $OUT/$room.log 2>&1 &)
    for i in $(seq 1 120); do sleep 5; [ $(grep -ac "$done" $OUT/$room.log) -ge ${NEED:-1} ] && break; done
    pkill -f GameServerKt
    echo "$room: $(grep -ac PROJLOG $OUT/$room.log) proj, $(grep -ac ANIMLOG $OUT/$room.log) anim, $(grep -ac Exception $OUT/$room.log) exc"
}
for r in $ROOMS; do
    case $r in
        maiden|nylo|xarpus) NEED=2 run $r "$( [ $r = nylo ] && echo nylocas || echo $r ) trio" TOB_TRIO=2 TOB_TRIO_ROOM=$r TOB_TRIO_SIZE=3 TOB_TRIO_PARAMS=/tmp/params2 ;;
        bloat) NEED=2 run bloat "bloat trio" TOB_TRIO=2 TOB_TRIO_ROOM=bloat ;;
        sote) run sote "vsote selftest done" SOTE_SELFTEST=3/s1,5/pneck/s35 ;;
        verzik) run verzik "P2 at\|selftest done" TOB_SELFTEST=verzik ;;
    esac
done
