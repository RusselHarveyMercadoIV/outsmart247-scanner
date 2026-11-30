# Generates the app's sounds. Run from the repo root: python3 tools/make_sounds.py
import math,random,struct,wave
R=32000
def mk(n): return [0.0]*int(R*n)
def tone(b,at,f,d,v,f2=None,parts=((1,1),(2,.25)),atk=.003,k=5):
    ph=0
    for i in range(int(d*R)):
        t=i/R; fr=f+((f2 or f)-f)*t/d; ph+=2*math.pi*fr/R
        env=min(1,t/atk)*math.exp(-k*t/d)*min(1,(d-t)/.006)
        j=int(at*R)+i
        if j<len(b): b[j]+=v*env*sum(a*math.sin(ph*m) for m,a in parts)
def noise(b,at,d,v,seed=1):
    r=random.Random(seed); last=0
    for i in range(int(d*R)):
        x=r.uniform(-1,1); y=x-last; last=x; j=int(at*R)+i
        if j<len(b): b[j]+=v*y*math.exp(-6*i/(d*R))
BELL=((1,1),(2.76,.45),(5.4,.2))
def scan(b): tone(b,0,1760,.085,.8,k=2.2)
def new(b): tone(b,0,587,.13,.7,k=3); tone(b,.15,440,.2,.7,k=4)
def more(b): tone(b,0,900,.05,.5,1250,k=3)
def less(b): tone(b,0,900,.05,.5,620,k=3)
def sale(b):
    noise(b,0,.05,.35); tone(b,0,190,.07,.5,110,k=4); noise(b,.085,.035,.25,2)
    tone(b,.12,1568,.55,.6,parts=BELL); tone(b,.2,2093,.6,.55,parts=BELL)
def approved(b):
    for i,f in enumerate((784,988,1319)): tone(b,i*.1,f,.16 if i<2 else .42,.6,k=3 if i<2 else 5)
def saved(b): tone(b,0,659,.12,.55,k=3); tone(b,.1,988,.3,.55)
def removed(b): tone(b,0,520,.17,.6,200,k=3,parts=((1,1),))
def error(b): 
    for a in (0,.17): tone(b,a,220,.13,.6,k=1.5,parts=((1,1),(3,.4),(5,.18)))
L=dict(scan=.1,new=.37,more=.06,less=.06,sale=.82,approved=.65,saved=.42,removed=.19,error=.32)
G=dict(more=.35,less=.35,removed=.6,saved=.7)
for n,l in L.items():
    b=mk(l); globals()[n](b); p=max(map(abs,b)); g=G.get(n,.85)/p
    with wave.open('android/app/src/main/res/raw/sfx_'+n+'.wav','wb') as w:
        w.setparams((1,2,R,0,'NONE','')); w.writeframes(b''.join(struct.pack('<h',int(x*g*32767)) for x in b))
