import csv,numpy as np,sys
from sklearn.linear_model import LogisticRegression
from sklearn.model_selection import GroupKFold
from sklearn.metrics import roc_auc_score
import os
r=[x for x in csv.DictReader(open('dinh_train.tsv'),delimiter='\t') if x['size'] in os.environ.get('DINH_SIZES','23')]
NAMES=['mid','late','bigs','freshBigs','twoBigs','smalls','freshSmalls','bigAdj','adj','oldBig','meleeHp','others','over','cyc0','cyc1','cyc2','cyc3','cleanup','trio']
def feats(x):
    g=lambda k:float(x[k]); c=int(x['cycle'])
    w=int(x['wave']) if 'wave' in x else 0
    return [1.0 if 10<=w<=19 else 0.0,1.0 if 20<=w<=30 else 0.0,g('bigs'),g('freshBigs'),1.0 if g('bigs')>=2 else 0.0,g('smalls'),g('freshSmalls'),g('bigAdj'),g('adj'),
            min(g('minBigAge'),60)/60 if g('bigs')>0 else 0.0,g('meleeHp')/10,g('others'),g('over'),
            *[1.0 if c==i else 0.0 for i in range(4)],g('cleanup'),1.0 if x['size']=='3' else 0.0]
X=np.array([feats(x) for x in r]); y=np.array([int(x['y']) for x in r]); grp=np.array([x['room'] for x in r]); size=np.array([x['size'] for x in r])
C=float(sys.argv[1]) if len(sys.argv)>1 else 1.0
p=np.zeros(len(y))
for tr,te in GroupKFold(5).split(X,y,grp):
    m=LogisticRegression(C=C,max_iter=4000,class_weight='balanced').fit(X[tr],y[tr]); p[te]=m.predict_proba(X[te])[:,1]
for s in sorted(set(size)): k=size==s; print('size',s,'CV AUC',round(roc_auc_score(y[k],p[k]),3))
m=LogisticRegression(C=C,max_iter=4000,class_weight='balanced').fit(X,y)
print('bias',round(m.intercept_[0],3)); [print(f'{n:12} {w:+.3f}') for n,w in zip(NAMES,m.coef_[0])]
# threshold per size: rate of predicted-positive ticks per room matching Blert's spec count
full=m.predict_proba(X)[:,1]
for s in sorted(set(size)):
    k=size==s; rooms=len(set(grp[k])); specs=y[k].sum()
    for th in (0.5,0.6,0.7,0.8,0.85,0.9,0.95):
        sel=(full>=th)&k; print(f' size {s} th {th}: {sel.sum()/rooms:.1f} ticks/room above, recall {((full>=th)&k&(y==1)).sum()/specs:.2f}, blert specs/room {specs/rooms:.2f}')
np.save('dinh_w.npy',np.concatenate([[m.intercept_[0]],m.coef_[0]]))
