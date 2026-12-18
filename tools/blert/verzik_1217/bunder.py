import os
import json,glob,collections
S=7
def inside(p,v): return v[0]<=p[0]<v[0]+S and v[1]<=p[1]<v[1]+S
st=collections.Counter()
for s in (2,3,4,5):
  for f in glob.glob(os.path.join(os.environ.get('BLERT_VERZIK','data/verzik'),str(s),'*.json')):
    ev=json.load(open(f))
    vpos={}; ppos=collections.defaultdict(dict); atk={}
    for e in ev:
        if e['type']==8 and e['npc']['id']==8374: vpos[e['tick']]=(e['xCoord'],e['yCoord'])
        elif e['type']==4: ppos[e['tick']][e['player']['name']]=(e['xCoord'],e['yCoord'])
        elif e['type']==10 and e['npc']['id']==8374: atk[e['tick']]=e['npcAttack']
    spec=set()
    for T,a in atk.items():
        if a['attack']==22: spec|=set(range(T,T+33))
        if a['attack']==23: spec|=set(range(T,T+15))
    tgt=None
    for T in sorted(vpos):
        a=atk.get(T)
        if a and a.get('target'): tgt=a['target']
        if T in spec or tgt is None: continue
        if not all(k in vpos for k in (T-2,T-1,T+1)): continue
        p2=ppos.get(T-2,{}).get(tgt); p1=ppos.get(T-1,{}).get(tgt); p0=ppos.get(T,{}).get(tgt)
        if not (p2 and p1 and p0): continue
        if inside(p1,vpos[T-1]) and not inside(p2,vpos[T-2]):
            isatk = T in atk
            m0 = vpos[T]!=vpos[T-1]
            k=('atk' if isatk else 'noatk','move@T' if m0 else 'still@T')
            if not m0 and inside(p0,vpos[T]):
                m1 = vpos[T+1]!=vpos[T]
                k=k+(('T+1 atk' if T+1 in atk else 'T+1 noatk'),'move@T+1' if m1 else 'still@T+1')
            elif not m0: k=k+('left',)
            st[k]+=1
for k,v in sorted(st.items()): print(k,v)
