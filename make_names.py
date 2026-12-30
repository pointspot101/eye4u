# EfficientNetV2-S ImageNet-21k(Apache-2.0)을 휴대폰용으로 나눈다: 몸통은 ONNX, 마지막 이름표는 8비트 표(head.bin), 한국어 이름은 names_ko.txt와 WordNet 갈래에서 만든다.
# 사용: python make_names.py s.pth WordNet폴더 결과폴더
import sys,torch,timm,numpy as np,onnx,nltk
from timm.data import ImageNetInfo
CK,WN,OUT=sys.argv[1:4];nltk.data.path.insert(0,WN)
from nltk.corpus import wordnet as W
I=ImageNetInfo('imagenet21k');KO={}
for e in open('names_ko.txt').read().replace('\n','|').split('|'):
    if '=' in e:k,v=e.split('=');KO[W.synset(k)]=v
def up(s,me=False):
    if s in KO and not me:return s
    q=[s];seen=set()
    while q:
        n=[]
        for x in q:
            for h in x.hypernyms()+x.instance_hypernyms():
                if h in KO:return h
                if h not in seen:seen.add(h);n.append(h)
        q=n
names=[];par={}
def gid(s):
    v=KO[s]
    if v not in names:names.append(v);par[v]=None;u=up(s,True);par[v]=KO[u] if u is not None and KO[u]!=v else None;u is not None and gid(u)
    return names.index(v)
rows=[];g=[]
for i in range(21843):
    try:s=W.synset_from_pos_and_offset('n',int(I.index_to_label_name(i)[1:]))
    except Exception:continue
    u=up(s)
    if u is not None:rows.append(i);g.append(gid(u))
for v in names:       # 고리가 생기면 끊는다
    seen={v};k=par[v]
    while k:
        if k in seen:par[v]=None;break
        seen.add(k);k=par[k]
open(OUT+'/names.txt','w').write(','.join(names)+'\n'+','.join(str(names.index(par[v]) if par[v] else -1) for v in names)+'\n'+','.join(map(str,g)))
m=timm.create_model('tf_efficientnetv2_s.in21k',pretrained=False,exportable=True);m.load_state_dict(torch.load(CK,map_location='cpu',weights_only=False));m.eval()
w=m.classifier.weight.detach().numpy()[rows];b=m.classifier.bias.detach().numpy()[rows];sc=np.abs(w).max(1)/127
with open(OUT+'/head.bin','wb') as f:f.write(np.stack([sc,b],1).astype('<f4').tobytes());f.write(np.round(w/sc[:,None]).astype(np.int8).tobytes())
m.reset_classifier(0);torch.onnx.export(m,(torch.rand(1,3,300,300),),OUT+'/names_full.onnx',input_names=['input'],output_names=['f'],opset_version=16,dynamo=False)
import onnxsim;s,_=onnxsim.simplify(onnx.load(OUT+'/names_full.onnx'));onnx.save(s,OUT+'/names_full.onnx')
from collections import Counter;print(len(names),len(rows),Counter(n.op_type for n in s.graph.node))
