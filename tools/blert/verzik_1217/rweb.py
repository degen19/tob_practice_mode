import os
import pickle,collections,json
R=pickle.load(open(os.environ.get('ROOMS','rooms.pkl'),'rb'))
P3={8374,10835}
for fn,ticks in R.items():
    spin=None; prevpos=None
    for o in ticks:
        v=[n for n in o.get('npcs',[]) if n['id'] in P3]
        if not v: continue
        v=v[0]
        for e in o.get('ev',[]):
            if e['e']=='anim' and e.get('actor',{}).get('id') in P3:
                if spin is not None and o['t']-spin<60 or e['anim']==8127:
                    print(fn[4:20],o['t'],'anim',e['anim'], 'rel', o['t']-spin if spin else '')
                if e['anim']==8127: spin=o['t']
            if e['e']=='collision' and spin is not None and o['t']-spin<60:
                print(fn[4:20],o['t'],'collision rel',o['t']-spin, str(e)[:200])
        if spin is not None and 0<o['t']-spin<60 and prevpos and prevpos!=v['pos']:
            print(fn[4:20],o['t'],'MOVE rel',o['t']-spin,v['pos'])
        prevpos=v['pos']
