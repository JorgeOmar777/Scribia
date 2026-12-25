import sys,struct,numpy as np
import os
HERE = os.path.dirname(os.path.abspath(__file__))
D = os.environ.get('GLYPHNET_OUT', os.path.join(HERE, 'out')) + os.sep
def utf(s):
    b=s.encode('utf-8').replace(b'\x00',b'\xc0\x80')   # UTF modificado de Java: solo BMP, sin surrogates
    return struct.pack('>H',len(b))+b
def export(src=D+'weights.npz',dst=os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'assets', 'math', 'glyphnet.bin')):
    z=np.load(src); classes=[str(c) for c in z['classes']]
    w1,b1,w2,b2,w3,b3,w4,b4=[np.asarray(z[k],np.float32) for k in ['w1','b1','w2','b2','w3','b3','w4','b4']]
    c1=w1.shape[3]; c2=w2.shape[3]; hid=w3.shape[1]; C=len(classes)
    out=bytearray()
    out+=struct.pack('>iiiiiii',0x474C5950,1,28,c1,c2,hid,C)
    for c in classes: out+=utf(c)
    for a in (w1,b1,w2,b2,w3,b3,w4,b4): out+=a.astype('>f4').tobytes()
    open(dst,'wb').write(bytes(out)); print('exportado',dst,len(out),'bytes',C,'clases')
if __name__=='__main__': export()
