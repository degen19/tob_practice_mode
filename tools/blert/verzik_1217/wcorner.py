import os,pickle,collections
R=pickle.load(open(os.environ.get('ROOMS','rooms.pkl'),'rb'))
P3={8374,10835}
def inside(p,v): return v[0]<=p[0]<v[0]+7 and v[1]<=p[1]<v[1]+7
st=collections.Counter(); ex=[]
for fn,ticks in R.items():
    spin=None; prev={}
    for o in ticks:
        v=[n for n in o.get('npcs',[]) if n['id'] in P3]
        if any(e['e']=='anim' and e.get('actor',{}).get('id') in P3 and e['anim']==8127 for e in o.get('ev',[])): spin=o['t']
        cur={p['name']:tuple(p['pos'][:2]) for p in o.get('players',[])}
        if v and spin is not None and 1<=o['t']-spin<=30:
            vp=v[0]['pos']
            for n,p1 in cur.items():
                p0=prev.get(n)
                if not p0 or p0==p1 or inside(p0,vp) or inside(p1,vp): continue
                dx,dz=p1[0]-p0[0],p1[1]-p0[1]
                if abs(dx)==1 and abs(dz)==1:
                    cut = inside((p1[0],p0[1]),vp) or inside((p0[0],p1[1]),vp)
                    st['diag1 cut' if cut else 'diag1 clear']+=1
                    if cut: ex.append((fn[11:16],o['t']-spin,n[:5],p0,p1,vp[:2]))
                elif max(abs(dx),abs(dz))==1: st['straight1']+=1
                else: st['run2']+=1
        prev=cur
print(st); print(ex[:20])
