import json,sys,gzip,pickle,os
VZ=set(range(8369,8376))|set(range(10830,10837))
out={}
for f in sys.argv[1:]:
    op=gzip.open if f.endswith('.gz') else open
    ticks=[];on=False
    for line in op(f,'rt'):
        if '"type":"tick"' not in line[:20]: 
            if '"type":"scene"' in line[:20] and on: pass
            continue
        if not on:
            if not any(('"id":%d,'%k) in line for k in (8370,10830,8374,10835,8372,10832)): continue
            on=True
        o=json.loads(line)
        ticks.append(o)
    if ticks: out[os.path.basename(f)]=ticks; print(f,len(ticks),file=sys.stderr)
pickle.dump(out,open(os.environ.get('ROOMS','rooms.pkl'),'wb'))
