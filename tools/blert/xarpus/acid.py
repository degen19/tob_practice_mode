"""acid.py <glob>...: ticks stood in acid, splats landed on, ticks under him, by phase."""
import json,glob,collections,sys
X,Y=3168,4385
for pat in sys.argv[1:]:
    tot=collections.Counter(); n=0
    for f in glob.glob(pat):
        ev=([json.loads(l) for l in open(f)] if f.endswith('.jsonl') else json.load(open(f))); n+=1
        ph={e['xarpusPhase']:e['tick'] for e in ev if e['type']==140}
        pos=collections.defaultdict(dict); spl=collections.defaultdict(set)
        for e in ev:
            if e['type']==4: pos[e['tick']][e['player']['name']]=(e['xCoord']-X,e['yCoord']-Y)
            if e['type']==142: spl[e['tick']].add((e['xCoord']-X,e['yCoord']-Y))
        if not pos: n-=1; continue
        pools=set(); end=max(pos)
        for t in range(end+1):
            for nme,p in pos[t].items():
                ph_=('P2' if t<ph.get(2,10**9) else 'P3') if t>=ph.get(1,10**9) else 'P1'
                if p in spl[t]: tot[ph_+' splat on']+=1
                if p in pools: tot[ph_+' pool ticks']+=1
                if 0<=p[0]<=4 and 0<=p[1]<=4: tot[ph_+' under']+=1
            pools|=spl[t]
    np=len(pos[max(pos)]) or 1
    print(pat,{k:round(v/n,1) for k,v in sorted(tot.items())})
