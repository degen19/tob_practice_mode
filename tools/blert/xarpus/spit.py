"""spit.py <glob>...: where everyone stands on spit ticks (Blert .json or bot .jsonl)."""
import json,glob,collections,sys
X,Y=3168,4385
def rd(p): return max(max(-p[0],p[0]-4,0),max(-p[1],p[1]-4,0))
def along(p):
    dx,dy=p
    if dy in(-1,5) and 0<=dx<=4: return dx
    if dx in(-1,5) and 0<=dy<=4: return dy
def load(f): return [json.loads(l) for l in open(f)] if f.endswith('.jsonl') else json.load(open(f))
for pat in sys.argv[1:]:
    c=collections.Counter(); n=0
    for f in glob.glob(pat):
        ev=load(f)
        ph={e['xarpusPhase']:e['tick'] for e in ev if e['type']==140}
        if 1 not in ph or 2 not in ph: continue
        n+=1
        pos=collections.defaultdict(dict); atk=collections.defaultdict(set)
        for e in ev:
            if e['type']==4: pos[e['tick']][e['player']['name']]=(e['xCoord']-X,e['yCoord']-Y)
            if e['type']==5: atk[e['tick']].add(e['player']['name'])
        for e in ev:
            if e['type']==10 and e['npcAttack']['attack']==10 and ph[1]<=e['tick']<ph[2]:
                t=e['tick']
                for nm,p in pos[t].items():
                    d=rd(p); a=along(p)
                    k=('swing ' if nm in atk[t] else '')+('under' if d==0 else f'd{d}'+('' if d!=1 else {0:'edge',4:'edge',2:'mid',1:'adj',3:'adj',None:'corner'}[a]))
                    c[k]+=1
    tot=sum(c.values())
    print(pat,{k:f"{100*v/tot:.0f}%" for k,v in c.most_common(9)})
