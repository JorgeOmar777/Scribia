"""Datos para el lector de simbolos: plantillas de letra de Ian y Jorge + aumentos."""
import os, json, numpy as np, cv2
HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, '..', '..'))
OUT = os.environ.get('GLYPHNET_OUT', os.path.join(HERE, 'out'))
ROOT = os.path.join(REPO, 'app', 'src', 'main', 'python', 'tipografias')
TWINS=set('CKOPSUVWXZ')          # mayuscula igual a su minuscula (se decide por tamano, no por forma)
KEEP_UP=set('ABDEFGHJLMNQRTY')
OPS={'plus':'+','minus':'-','equals':'=','times':'×','divide':'÷','noteq':'≠','lt':'<','gt':'>','slash':'/',
     'pipe':'|','lparen':'(','rparen':')','lbracket':'[','rbracket':']','lbrace':'{','rbrace':'}',
     'apostrophe':"'",'comma':',','period':'.','colon':':','check':'√','integral':'∫','infinity':'∞','pi':'π'}
JUNK='#'
def slug_class(slug):
    if slug.startswith('digit_'): return slug[6:]
    if slug.startswith('lower_'): return slug[6:]
    if slug.startswith('upper_'):
        c=slug[6:]
        if c in TWINS: return c.lower()
        if c in KEEP_UP: return c
        return None
    return OPS.get(slug)

def load_templates(fonts=('Ian','Jorge')):
    by={}
    for f in fonts:
        gdir=os.path.join(ROOT,f,'glyphs')
        for slug in sorted(os.listdir(gdir)):
            p=os.path.join(gdir,slug)
            if not os.path.isdir(p): continue
            cl=slug_class(slug)
            if cl is None: continue
            for fn in sorted(os.listdir(p)):
                if not fn.endswith('.png'): continue
                im=cv2.imread(os.path.join(p,fn),cv2.IMREAD_GRAYSCALE)
                if im is None: continue
                im=im.astype(np.float32)/255.0
                ys,xs=np.nonzero(im>0.3)
                if len(ys)==0: continue
                im=im[ys.min():ys.max()+1,xs.min():xs.max()+1]
                by.setdefault(cl,[]).append((f,im))
    return by

def axis_weights(n_in,n_out):
    W=np.zeros((n_out,n_in),np.float32); sc=n_in/n_out
    for i in range(n_out):
        a=i*sc; b=(i+1)*sc
        for j in range(int(np.floor(a)),min(int(np.ceil(b)),n_in)):
            ov=min(b,j+1)-max(a,j)
            if ov>0: W[i,j]=ov
        W[i]/=W[i].sum()
    return W
_wc={}
def resample_area(c,oh,ow):
    h,w=c.shape
    ky=(h,oh); kx=(w,ow)
    if ky not in _wc: _wc[ky]=axis_weights(h,oh)
    if kx not in _wc: _wc[kx]=axis_weights(w,ow)
    return _wc[ky]@c@_wc[kx].T

SIDE=28; FIT=22
def fit_canvas(binmask):
    """binmask: 2D 0/1 recorte (cualquier tamano). Devuelve 28x28 float con el simbolo escalado a 22 px (lado mayor)."""
    ys,xs=np.nonzero(binmask>0)
    if len(ys)==0: return np.zeros((SIDE,SIDE),np.float32)
    c=binmask[ys.min():ys.max()+1,xs.min():xs.max()+1].astype(np.float32)
    h,w=c.shape; s=FIT/max(h,w)
    ow=max(1,int(round(w*s))); oh=max(1,int(round(h*s)))
    r=resample_area(c,oh,ow)
    out=np.zeros((SIDE,SIDE),np.float32)
    oy=(SIDE-oh)//2; ox=(SIDE-ow)//2
    out[oy:oy+oh,ox:ox+ow]=r
    return out

def warp(img,rng,rot=6.0,shear=0.3,sxr=(0.7,1.35),syr=(0.8,1.25)):
    h,w=img.shape; pad=int(0.6*max(h,w))+10
    big=np.zeros((h+2*pad,w+2*pad),np.float32); big[pad:pad+h,pad:pad+w]=img
    H,W=big.shape; c=np.array([W/2,H/2],np.float32)
    ang=np.clip(np.deg2rad(rng.normal(0,rot)),-0.35,0.35)
    sh=rng.uniform(-shear,shear)
    sx=np.exp(rng.uniform(np.log(sxr[0]),np.log(sxr[1]))); sy=np.exp(rng.uniform(np.log(syr[0]),np.log(syr[1])))
    R=np.array([[np.cos(ang),-np.sin(ang)],[np.sin(ang),np.cos(ang)]],np.float32)
    A=R@np.array([[1,sh],[0,1]],np.float32)@np.diag([sx,sy]).astype(np.float32)
    M=np.zeros((2,3),np.float32); M[:,:2]=A; M[:,2]=c-A@c
    return cv2.warpAffine(big,M,(W,H),flags=cv2.INTER_LINEAR)

def thicken(out,rng,stroke):
    sig=rng.uniform(0.3,1.5)
    out=cv2.GaussianBlur(out,(0,0),sig)
    t=rng.uniform(0.2,0.7)
    b=(out>t).astype(np.uint8)
    r=rng.random()
    if r<0.35:
        k=int(rng.choice([3,3,5])); b=cv2.dilate(b,cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(k,k)))
    elif r<0.45:
        b=cv2.erode(b,cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(3,3)))
    if rng.random()<0.12:  # pequeno hueco en el trazo
        ys,xs=np.nonzero(b)
        if len(ys):
            i=rng.integers(len(ys)); p=(int(xs[i]),int(ys[i])); a=rng.uniform(0,np.pi); L=4
            q=(int(p[0]+L*np.cos(a)),int(p[1]+L*np.sin(a)))
            cv2.line(b,(p[0]-int(L*np.cos(a)),p[1]-int(L*np.sin(a))),q,0,int(rng.choice([1,2])))
    return b

def aug_sample(img,rng):
    return fit_canvas(thicken(warp(img,rng),rng,6))

def junk_sample(by,rng):
    kind=rng.integers(0,5)
    keys=list(by.keys())
    def glyph():
        cl=keys[rng.integers(len(keys))]; return by[cl][rng.integers(len(by[cl]))][1]
    if kind==0:   # tachon diagonal solo
        L=int(rng.uniform(40,160)); H=int(rng.uniform(25,160))
        m=np.zeros((H+20,L+20),np.uint8)
        cv2.line(m,(10,10+int(rng.integers(0,H))),(10+L,10+int(rng.integers(0,H))),1,int(rng.integers(3,8)))
        return fit_canvas(m)
    if kind==1:   # simbolo tachado
        g=glyph(); h,w=g.shape; m=np.zeros((int(h*1.6)+20,int(w*1.8)+20),np.float32)
        oy=(m.shape[0]-h)//2; ox=(m.shape[1]-w)//2; m[oy:oy+h,ox:ox+w]=g
        b=(m>0.4).astype(np.uint8)
        x0=int(rng.uniform(0,0.3)*m.shape[1]); x1=int(rng.uniform(0.7,1)*m.shape[1])
        cv2.line(b,(x0,int(rng.uniform(0.6,0.95)*m.shape[0])),(x1,int(rng.uniform(0.05,0.4)*m.shape[0])),1,int(rng.integers(3,8)))
        return fit_canvas(thicken(b.astype(np.float32),rng,6))
    if kind==2:   # garabato
        W=int(rng.uniform(40,200)); H=int(rng.uniform(30,160)); m=np.zeros((H,W),np.uint8)
        pts=np.stack([rng.uniform(0,W,rng.integers(4,10)),rng.uniform(0,H,rng.integers(4,10))] if False else
                     [rng.uniform(0,W,6),rng.uniform(0,H,6)],1).astype(np.int32)
        cv2.polylines(m,[pts],False,1,int(rng.integers(3,7)))
        return fit_canvas(m)
    if kind==3:   # dos simbolos pegados
        a=glyph(); b=glyph()
        ha,wa=a.shape; hb,wb=b.shape; hh=max(ha,hb)
        off=int(wa*rng.uniform(0.35,0.9)); m=np.zeros((hh+10,max(wa,off+wb)+10),np.float32)
        m[5+(hh-ha)//2:5+(hh-ha)//2+ha,5:5+wa]=np.maximum(m[5+(hh-ha)//2:5+(hh-ha)//2+ha,5:5+wa],a)
        m[5+(hh-hb)//2:5+(hh-hb)//2+hb,5+off:5+off+wb]=np.maximum(m[5+(hh-hb)//2:5+(hh-hb)//2+hb,5+off:5+off+wb],b)
        return fit_canvas(thicken(warp(m,rng,rot=4,shear=0.2,sxr=(0.8,1.2),syr=(0.85,1.15)),rng,6))
    # mancha
    W=int(rng.uniform(30,120)); H=int(rng.uniform(30,120)); m=np.zeros((H,W),np.uint8)
    cv2.ellipse(m,(W//2,H//2),(max(4,W//2-3),max(4,H//2-3)),int(rng.uniform(0,180)),0,360,1,-1)
    m=(cv2.GaussianBlur(m.astype(np.float32),(0,0),3)+rng.normal(0,0.25,m.shape)>0.5).astype(np.uint8)
    return fit_canvas(m)

def build(n_per=1500,n_junk=3500,seed=1,fonts=('Ian','Jorge')):
    rng=np.random.default_rng(seed)
    by=load_templates(fonts)
    classes=sorted(by.keys(),key=lambda c:(c.isdigit() is False, c))
    classes=classes+[JUNK]
    X=[];Y=[]
    for ci,cl in enumerate(classes[:-1]):
        base=[im for _,im in by[cl]]
        for k in range(n_per):
            im=base[k%len(base)]
            X.append(aug_sample(im,rng)); Y.append(ci)
    for k in range(n_junk):
        X.append(junk_sample(by,rng)); Y.append(len(classes)-1)
    X=np.stack(X).astype(np.float16); Y=np.array(Y,np.int32)
    return X,Y,classes,by

if __name__=='__main__':
    import sys,time
    t=time.time()
    X,Y,classes,by=build(n_per=int(sys.argv[1]) if len(sys.argv)>1 else 1500)
    print('classes',len(classes),''.join(classes)); print(X.shape,time.time()-t)
    os.makedirs(OUT, exist_ok=True)
    np.savez_compressed(os.path.join(OUT, 'data.npz'),X=X,Y=Y,classes=np.array(classes))
