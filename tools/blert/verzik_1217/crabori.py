import os
import pickle,collections,math
R=pickle.load(open(os.environ.get('ROOMS','rooms.pkl'),'rb'))
CR={8381,8382,8383,10841,10842,10843}
def ang(c,p):
    dx=p[0]+0.5-(c[0]+1); dz=p[1]+0.5-(c[1]+1)
    return round(math.atan2(-dx,-dz)*2048/(2*math.pi))%2048
def adiff(a,b): d=abs(a-b)%2048; return min(d,2048-d)
st=collections.Counter(); rows=[]
for fn,ticks in R.items():
    tr=collections.defaultdict(list)
    for k,o in enumerate(ticks):
        pl={p['name']:tuple(p['pos'][:2]) for p in o.get('players',[])}
        for n in o.get('npcs',[]):
            if n['id'] in CR: tr[n['i']].append((o['t'],tuple(n['pos'][:2]),n.get('ori'),n.get('anim'),(n.get('tgt') or {}).get('p'),pl,n.get('dead')))
    for i,t in tr.items():
        moving=[(a,b) for a,b in zip(t,t[1:]) if a[1]!=b[1]]
        st['moves']+=len(moving); st['moves_tgt']+=sum(1 for a,b in moving if b[4])
        # detonation tick: first with anim set
        det=[k for k,r in enumerate(t) if r[3] is not None]
        if not det: st['nodet']+=1; continue
        k=det[0]; r=t[k]
        # stopped ticks before det
        stop=0; j=k-1
        while j>0 and t[j][1]==t[j-1][1] and t[j][4] is None: stop+=1; j-=1
        st['stop%d'%stop]+=1
        last=[x[4] for x in t[:k] if x[4]]
        tgt=last[-1] if last else None
        if tgt and tgt in r[5]:
            prev=t[k-1][5].get(tgt)
            e1=ang(r[1],r[5][tgt]); e0=ang(r[1],prev) if prev else None
            rows.append((fn[11:16],i,r[2],e1,e0,adiff(r[2],e1),adiff(r[2],e0) if e0 is not None else None, t[k-1][2]))
for k,v in sorted(st.items()): print(k,v)
d1=[x[5] for x in rows]; d0=[x[6] for x in rows if x[6] is not None]; dp=[adiff(x[2],x[7]) for x in rows]
print('det ori vs angle to target (det tick) <=40:',sum(d<=40 for d in d1),'/',len(d1))
print('det ori vs angle to target (tick before) <=40:',sum(d<=40 for d in d0),'/',len(d0))
print('det ori == ori tick before:',sum(d==0 for d in dp),'/',len(dp))
for x in rows[:40]: print(x)
