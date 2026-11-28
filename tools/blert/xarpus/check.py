"""check.py <dir>...: per batch - median room tick, rise->screech, ZCBs, screech holds, any other late attack, P3 swing tiles, damage."""
import json,glob,collections,sys,statistics as st
X,Y=3168,4385
SPEED={38:5,85:6,11:6,20:4,19:4,14:7,58:5,62:6,12:2}
def along(p):
    dx,dy=p
    if dy in(-1,5) and 0<=dx<=4: return {0:'end',4:'end',2:'mid',1:'beside',3:'beside'}[dx]
    if dx in(-1,5) and 0<=dy<=4: return {0:'end',4:'end',2:'mid',1:'beside',3:'beside'}[dy]
    if max(abs(dx-2),abs(dy-2))==3: return 'corner'
    return 'under' if 0<=dx<=4 and 0<=dy<=4 else 'away'
for run in sys.argv[1:]:
    import os,re
    dmg=[int(x) for x in re.findall(r'took (\d+)', open(run+'/res.txt').read())] if os.path.exists(run+'/res.txt') else []
    n=0; late=collections.Counter(); hold=0; tiles=collections.Counter(); zcb=[]; T=[]; spl=[]
    for f in glob.glob(run+'/*.jsonl'):
        ev=[json.loads(l) for l in open(f)]; n+=1
        ph={e['xarpusPhase']:e['tick'] for e in ev if e['type']==140}
        S=ph.get(2); T.append(max(e['tick'] for e in ev))
        pos=collections.defaultdict(dict); at=collections.defaultdict(list)
        for e in ev:
            if e['type']==4: pos[e['tick']][e['player']['name']]=(e['xCoord']-X,e['yCoord']-Y)
            if e['type']==5: at[e['player']['name']].append((e['tick'],e['attack']['type']))
        zcb.append(sum(1 for a in at.values() for _,k in a if k==58))
        if S: spl.append(S-ph[1])
        for nm,a in at.items():
            for (t1,k1),(t2,k2) in zip(a,a[1:]):
                x=t2-t1-SPEED.get(k1,5)
                if x>0:
                    if k1==38 and t1+5==S: hold+=1
                    else: late[(k1,x,'P3' if S and t1>=S-5 else 'P2')]+=1
            for t,k in a:
                if S and t>S and nm in pos[t]: tiles[along(pos[t][nm])]+=1
    tt=sum(tiles.values()) or 1
    print(run,'damage/bot',round(st.mean(dmg),1) if dmg else '-','median',st.median(T),'rise->screech',st.median(spl) if spl else '-','ZCB/room',round(sum(zcb)/n,1),'screech holds/room',round(hold/n,2),'other late',dict(late),'P3 swing tiles',{k:f'{100*v/tt:.0f}%' for k,v in tiles.most_common()})
