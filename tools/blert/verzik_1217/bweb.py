import os
import json,glob,collections,sys
S=7
def inside(p,v): return v[0]<=p[0]<v[0]+S and v[1]<=p[1]<v[1]+S
st=collections.Counter(); rows=[]
for s in (2,3,4,5):
  for f in glob.glob(os.path.join(os.environ.get('BLERT_VERZIK','data/verzik'),str(s),'*.json')):
    ev=json.load(open(f))
    vpos={}; ppos=collections.defaultdict(dict); atk=[]
    for e in ev:
        if e['type']==8 and e['npc']['id']==8374: vpos[e['tick']]=(e['xCoord'],e['yCoord'])
        elif e['type']==4: ppos[e['tick']][e['player']['name']]=(e['xCoord'],e['yCoord'])
        elif e['type']==10 and e['npc']['id']==8374: atk.append((e['tick'],e['npcAttack']['attack']))
    for k,(W,a) in enumerate(atk):
        if a!=22: continue
        nxt=atk[k+1] if k+1<len(atk) else None
        A=next((T for T in range(W,W+30) if vpos.get(T)==(3165,4309)),None)
        if A is None: continue
        M=next((T for T in range(A+1,A+80) if T in vpos and vpos[T]!=vpos[A]),None)
        # first tick after A+20 with any player under her
        U=next((T for T in range(A+25,A+50) if any(inside(p,vpos.get(T,vpos[A])) for p in ppos.get(T,{}).values())),None)
        rows.append((s,f[-12:-5],W,A-W,(M-A) if M else None,(nxt[0]-A, nxt[1]) if nxt else None,(U-A) if U else None))
for r in rows: print(r)
c=collections.Counter((r[4]) for r in rows); print('first move after arrival',sorted(c.items(),key=lambda x:(x[0] is None,x[0] or 0)))
c=collections.Counter((r[5][0] if r[5] else None) for r in rows); print('next attack after arrival',sorted(c.items(),key=lambda x:(x[0] is None,x[0] or 0)))
c=collections.Counter((r[3]) for r in rows); print('walk ticks',sorted(c.items()))
