import os
import json,glob,collections
def sgn(a): return (a>0)-(a<0)
st=collections.Counter(); ex=[]
for s in (2,3,4,5):
  for f in glob.glob(os.path.join(os.environ.get('BLERT_VERZIK','data/verzik'),str(s),'*.json')):
    ev=json.load(open(f))
    vpos={}; atk=[]
    for e in ev:
        if e['type']==8 and e['npc']['id']==8374: vpos[e['tick']]=(e['xCoord'],e['yCoord'])
        elif e['type']==10 and e['npc']['id']==8374: atk.append((e['tick'],e['npcAttack']['attack']))
    for W,a in atk:
        if a!=22: continue
        p=vpos.get(W-1) or vpos.get(W)
        T=W
        while p and p!=(3165,4309) and T<W+10:
            q=vpos.get(T)
            if q is None: break
            if q!=p:
                pred=(sgn(3165-p[0]),sgn(4309-p[1]))
                step=(q[0]-p[0],q[1]-p[1])
                st['match' if step==pred else 'other']+=1
                if step!=pred: ex.append((f[-12:],W,T,p,q,pred))
                p=q
            T+=1
print(st); print(ex[:10])
