"""grid.py <glob>: heatmap of pools around him."""
import json,glob,collections,sys
X,Y=3168,4385
def load(f): return [json.loads(l) for l in open(f)] if f.endswith('.jsonl') else json.load(open(f))
pat=sys.argv[1]; c=collections.Counter(); n=0
for f in glob.glob(pat):
    ev=load(f); n+=1
    c.update({(e['xCoord']-X,e['yCoord']-Y) for e in ev if e['type']==142})
for y in range(10,-7,-1):
    print(''.join(('  ## ' if 0<=x<=4 and 0<=y<=4 else '%4.1f '%(c[(x,y)]/n) if c[(x,y)] else '   . ') for x in range(-6,11)))
