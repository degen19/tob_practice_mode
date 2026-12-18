# Offline rule replay: our VerzikSolo P3 rules fed with each recorded room's player tiles, targets and her attack
# choices; every tick where our rule's outcome differs from the recorded one is counted.
import os,pickle,collections,sys
R=pickle.load(open(os.environ.get('ROOMS','rooms.pkl'),'rb'))
P3={8374,10835}; CR={8381,8382,8383,10841,10842,10843}
ATK={8123:'melee',8124:'magic',8125:'ranged',8126:'yellows',8127:'webs',8128:'death'}
def sgn(a): return (a>0)-(a<0)
def boxd(p,v,s=7): return max(max(v[0]-p[0],0,p[0]-(v[0]+s-1)),max(v[1]-p[1],0,p[1]-(v[1]+s-1)))
def inbox(p,v,s=7): return v[0]<=p[0]<v[0]+s and v[1]<=p[1]<v[1]+s
ARENA=(3150,3184,4297,4334)
def free7(v):  # her footprint inside the walkable room (the throne steps stop her at z+6 <= 4322)
    return v[0]>=3152 and v[0]+6<=3182 and v[1]>=4299 and v[1]+6<=4322
def step_toward(v,t):
    sx,sz=sgn(t[0]-v[0]),sgn(t[1]-v[1])
    for dx,dz in ((sx,sz),(sx,0),(0,sz)):
        if (dx or dz) and free7((v[0]+dx,v[1]+dz)): return (dx,dz)
    return (0,0)
mm=collections.Counter(); ex=collections.defaultdict(list)
for fn,ticks in R.items():
    tgt=None; spin=None; special_until=-1; prev=None; lastatk=None; atks=0
    seq=[]
    for o in ticks:
        v=[n for n in o.get('npcs',[]) if n['id'] in P3]
        if not v: prev=None; continue
        v=v[0]; T=o['t']
        an=[e['anim'] for e in o.get('ev',[]) if e['e']=='anim' and e.get('actor',{}).get('id') in P3 and e['anim']!=-1]
        pl={p['name']:tuple(p['pos'][:2]) for p in o.get('players',[])}
        clicks=[e.get('option') for e in o.get('ev',[]) if e['e']=='click']
        cur=dict(T=T,v=tuple(v['pos'][:2]),anim=an[0] if an else None,tgt=(v.get('tgt') or {}).get('p'),pl=pl,ptgt={p['name']:(p.get('tgt') or {}).get('id') for p in o.get('players',[])})
        seq.append(cur)
    # walk the ticks
    special_until=-1; tgt=None; last_attack=None; webs_at=None
    busy=set()
    for x in seq:
        if x['anim']==8127: busy|=set(range(x['T']-5,x['T']+31))
        if x['anim']==8126: busy|=set(range(x['T'],x['T']+15))
    for i in range(1,len(seq)):
        a,b=seq[i-1],seq[i]
        if b['tgt']: tgt=b['tgt']
        kind=ATK.get(b['anim'])
        if kind=='death': break
        if kind=='webs': spin=b['T']; special_until=spin+30
        if b['anim']==8125 and False: pass
        # attack timing: gap from her previous attack
        if kind in ('melee','magic','ranged','yellows'):
            if last_attack is not None:
                g=b['T']-last_attack[0]
                mm[('gap after',last_attack[1],g)]+=1
            last_attack=(b['T'],kind)
        if kind=='webs': 
            if last_attack: mm[('gap to webspin',b['T']-last_attack[0])]+=1
            last_attack=(b['T']+40,'(web end)')  # our rule: attack 40 after spin
        if b['T'] in busy or tgt is None or tgt not in a['pl']: continue
        p=a['pl'][tgt]; v0=a['v']; v1=b['v']; step=(v1[0]-v0[0],v1[1]-v0[1])
        d=boxd(p,v0)
        corner = d==1 and not (v0[0]<=p[0]<v0[0]+7) and not (v0[1]<=p[1]<v0[1]+7)
        if d>1: pred=step_toward(v0,p); k='chase'
        elif corner:
            dx,dz=sgn(p[0]-v0[0]),sgn(p[1]-v0[1])
            pred=(dx,0) if free7((v0[0]+dx,v0[1])) else ((0,dz) if free7((v0[0],v0[1]+dz)) else (0,0)); k='corner'
        elif d==0:
            red = a['ptgt'].get(tgt) is not None or b['ptgt'].get(tgt) is not None
            pred='still' if red else 'out'; k='under'
            got='still' if step==(0,0) else 'out'
            mm[(k,'pred',pred,'got',got)]+=1
            if pred!=got: ex[k].append((fn[11:16],b['T'],v0,p,step,'red' if red else ''))
            continue
        else: pred=(0,0); k='beside'
        ok = pred==step
        mm[(k,'ok' if ok else 'MISMATCH')]+=1
        if not ok: ex[k].append((fn[11:16],b['T'],v0,p,step,pred))
for k,c in sorted(mm.items(),key=str): print(k,c)
for k in ex: print(k,len(ex[k]),ex[k][:12])
