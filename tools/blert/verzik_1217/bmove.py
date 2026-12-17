import os
import json,glob,collections,sys
S=7
def sgn(a): return (a>0)-(a<0)
def boxd(px,pz,x,z,s=S):
    return max(max(x-px,0,px-(x+s-1)),max(z-pz,0,pz-(z+s-1)))
stats=collections.Counter(); ex=collections.defaultdict(list)
files=[f for s in sys.argv[1:] for f in glob.glob(os.path.join(os.environ.get('BLERT_VERZIK','data/verzik'),str(s),'*.json'))]
for f in files:
    try: ev=json.load(open(f))
    except: continue
    if not isinstance(ev,list): continue
    vpos={}; ppos=collections.defaultdict(dict); atk={}
    for e in ev:
        if e['type']==8 and e['npc']['id']==8374: vpos[e['tick']]=(e['xCoord'],e['yCoord'])
        elif e['type']==4: ppos[e['tick']][e['player']['name']]=(e['xCoord'],e['yCoord'])
        elif e['type']==10 and e['npc']['id']==8374: atk[e['tick']]=e['npcAttack']
    if not vpos: continue
    ticks=sorted(vpos); tgt=None; special_until=-1
    for T in ticks:
        a=atk.get(T)
        if a:
            if a.get('target'): tgt=a['target']
            if a['attack']==22: special_until=T+45
            if a['attack']==23: special_until=T+14
        if T-1 not in vpos or tgt is None: continue
        if T<=special_until: continue
        p=ppos.get(T-1,{}).get(tgt)
        if not p: continue
        v0=vpos[T-1]; v1=vpos[T]
        d=boxd(p[0],p[1],*v0)
        step=(v1[0]-v0[0],v1[1]-v0[1])
        inx = v0[0]<=p[0]<v0[0]+S; inz = v0[1]<=p[1]<v0[1]+S
        kind = 'under' if d==0 else ('corner' if d==1 and not inx and not inz else ('beside' if d==1 else 'far'))
        if kind=='far':
            pred=(sgn(p[0]-v0[0]),sgn(p[1]-v0[1]))
            k2 = 'moved' if step!=(0,0) else 'still'
            stats[(kind,k2,'match' if step==pred else 'other')]+=1
            if step!=(0,0) and step!=pred: ex[kind].append((f[-12:],T,v0,p,step,pred))
        else:
            stats[(kind,step)]+=1
            if kind=='corner': ex['corner'].append((f[-12:],T,v0,p,step))
for k,v in sorted(stats.items(),key=lambda x:str(x)): print(k,v)
for k in ex:
    print(k, ex[k][:15])
