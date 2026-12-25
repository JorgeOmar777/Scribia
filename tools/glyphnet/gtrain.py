import sys,time,json,struct,numpy as np,jax,jax.numpy as jnp
import os
OUT = os.environ.get('GLYPHNET_OUT', os.path.join(os.path.dirname(os.path.abspath(__file__)), 'out'))
os.makedirs(OUT, exist_ok=True)
D = OUT + os.sep
def init(key,C,c1=16,c2=32,hid=96):
    ks=jax.random.split(key,4)
    he=lambda k,s,f: jax.random.normal(k,s)*np.sqrt(2.0/f)
    return dict(w1=he(ks[0],(3,3,1,c1),9),b1=jnp.zeros(c1),w2=he(ks[1],(3,3,c1,c2),9*c1),b2=jnp.zeros(c2),
                w3=he(ks[2],(7*7*c2,hid),7*7*c2),b3=jnp.zeros(hid),w4=he(ks[3],(hid,C),hid),b4=jnp.zeros(C))
def conv(x,w,b):
    return jnp.maximum(jax.lax.conv_general_dilated(x,w,(1,1),'SAME',dimension_numbers=('NHWC','HWIO','NHWC'))+b,0)
def pool(x): return jax.lax.reduce_window(x,-jnp.inf,jax.lax.max,(1,2,2,1),(1,2,2,1),'VALID')
def fwd(p,x,key=None,drop=0.0):
    x=pool(conv(x,p['w1'],p['b1'])); x=pool(conv(x,p['w2'],p['b2']))
    x=x.reshape(x.shape[0],-1); x=jnp.maximum(x@p['w3']+p['b3'],0)
    if key is not None and drop>0:
        m=jax.random.bernoulli(key,1-drop,x.shape); x=x*m/(1-drop)
    return x@p['w4']+p['b4']
def loss_fn(p,x,y,key,C):
    lg=fwd(p,x,key,0.3); oh=jax.nn.one_hot(y,C)*0.95+0.05/C
    return -jnp.mean(jnp.sum(oh*jax.nn.log_softmax(lg),1))
def adam_step(p,m,v,g,t,lr):
    b1,b2,e=0.9,0.999,1e-8
    m=jax.tree_util.tree_map(lambda a,b:b1*a+(1-b1)*b,m,g); v=jax.tree_util.tree_map(lambda a,b:b2*a+(1-b2)*b*b,v,g)
    p=jax.tree_util.tree_map(lambda w,a,b:w-lr*(a/(1-b1**t))/(jnp.sqrt(b/(1-b2**t))+e),p,m,v)
    return p,m,v
def main(epochs=12,seed=0,extra=None):
    z=np.load(D+'data.npz'); X=z['X'].astype(np.float32)[...,None]; Y=z['Y']; classes=[str(c) for c in z['classes']]; C=len(classes)
    if extra is not None:
        ex=np.load(extra); X=np.concatenate([X]+[ex['X'].astype(np.float32)[...,None]]*int(ex['rep']) ); Y=np.concatenate([Y]+[ex['Y']]*int(ex['rep']))
    n=len(X); rng=np.random.default_rng(seed); perm=rng.permutation(n); nv=6000
    va,tr=perm[:nv],perm[nv:]
    p=init(jax.random.PRNGKey(seed),C); m=jax.tree_util.tree_map(jnp.zeros_like,p); v=jax.tree_util.tree_map(jnp.zeros_like,p)
    @jax.jit
    def step(p,m,v,x,y,key,t,lr):
        l,g=jax.value_and_grad(loss_fn)(p,x,y,key,C); p,m,v=adam_step(p,m,v,g,t,lr); return p,m,v,l
    @jax.jit
    def acc(p,x,y): return jnp.sum(jnp.argmax(fwd(p,x),1)==y)
    B=256; spe=len(tr)//B; total=epochs*spe; t=0; key=jax.random.PRNGKey(seed+1)
    for ep in range(epochs):
        t0=time.time(); rng.shuffle(tr); ls=0
        for i in range(spe):
            idx=tr[i*B:(i+1)*B]; t+=1; key,k=jax.random.split(key)
            lr=2e-3*0.5*(1+np.cos(np.pi*t/total))+2e-5
            p,m,v,l=step(p,m,v,jnp.asarray(X[idx]),jnp.asarray(Y[idx]),k,t,lr); ls+=float(l)
        a=sum(int(acc(p,jnp.asarray(X[va[j:j+1000]]),jnp.asarray(Y[va[j:j+1000]]))) for j in range(0,nv,1000))/nv
        print(f'ep {ep+1}/{epochs} loss {ls/spe:.4f} val {a:.4f} {time.time()-t0:.0f}s',flush=True)
        np.savez(D+'weights.npz',classes=np.array(classes),**{k:np.asarray(v) for k,v in p.items()})
if __name__=='__main__':
    main(int(sys.argv[1]) if len(sys.argv)>1 else 12)
