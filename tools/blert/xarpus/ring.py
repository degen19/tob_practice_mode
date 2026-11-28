"""ring.py name=<glob>...: pools per room on the ring/2 out by tile class."""
import json,glob,collections,sys
X,Y=3168,4385
def cls(dx,dy):
    # side-relative coords: a = along side (0..4), d = distance out
    for a,d in ((dx,dy-4),(dx,-dy),(dy,dx-4),(dy,-dx)):
        if 0<=a<=4 and d>=1:
            return {2:'mid',1:'adj',3:'adj',0:'edge',4:'edge'}[a]+str(d) if d<=2 else None
    return 'corner' if max(abs(dx-2),abs(dy-2))==3 else None
def load(f):
    return [json.loads(l) for l in open(f)] if f.endswith('.jsonl') else json.load(open(f))
for label,pat in [(a.split('=')[0],a.split('=')[1]) for a in sys.argv[1:]]:
    c=collections.Counter(); n=0
    for f in glob.glob(pat):
        ev=load(f); n+=1
        sp={(e['xCoord'],e['yCoord']) for e in ev if e['type']==142}
        c.update(k for k in (cls(x-X,y-Y) for x,y in sp) if k)
    print(label,n,{k:round(c[k]/n,1) for k in ['mid1','adj1','edge1','corner','mid2','adj2','edge2']})
