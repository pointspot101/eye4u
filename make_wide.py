# D-FINE-S Objects365(Apache-2.0, 365종)를 OpenCV DNN이 읽을 수 있는 ONNX로 바꾼다.
# OpenCV에 없는 GridSample을 같은 계산(네 귀퉁이 가중 평균)으로 풀어 쓴다.
# 사용: python make_wide.py D-FINE폴더 dfine_s_obj365.pth 결과.onnx
import sys,torch,onnx
R,CK,OUT=sys.argv[1:4];sys.path.insert(0,R);PLACE=sys.argv[4]      # train_place.py가 만든 place.pt
from src.core import YAMLConfig
import torch.nn.functional as F
real=F.grid_sample
def grid(v,g,mode='bilinear',padding_mode='zeros',align_corners=False):
    b,c,h,w=[int(x) for x in v.shape];q,p=int(g.shape[1]),int(g.shape[2]);f=v.reshape(b,c,h*w)
    x=((g[...,0]+1)*w-1)*.5;y=((g[...,1]+1)*h-1)*.5;x0=torch.floor(x);y0=torch.floor(y);o=0
    for dx in(0,1):
        for dy in(0,1):
            xi=x0+dx;yi=y0+dy;wt=(1-(x-xi).abs())*(1-(y-yi).abs());cx=xi.clamp(0,w-1);cy=yi.clamp(0,h-1)
            ok=(1-(xi-cx).abs().clamp(0,1))*(1-(yi-cy).abs().clamp(0,1))        # 화면 밖이면 0
            i=(cy*w+cx).to(torch.int64).reshape(b,1,q*p).expand(b,c,q*p)
            o=o+torch.gather(f,2,i).reshape(b,c,q,p)*(wt*ok).reshape(b,1,q,p)
    return o
import onnx,numpy as np,sys
from onnx import helper as H,numpy_helper as nh,shape_inference
def fix(src,dst):
    m=shape_inference.infer_shapes(onnx.load(src));g=m.graph
    sh={v.name:[d.dim_value for d in v.type.tensor_type.shape.dim] for v in list(g.value_info)+list(g.output)+list(g.input)}
    C={i.name:nh.to_array(i) for i in g.initializer}
    for n in g.node:
        if n.op_type=='Constant':C[n.output[0]]=nh.to_array(n.attribute[0].t)
    out=[];k=0
    for n in g.node:
        if n.op_type in('Unsqueeze','Squeeze','Flatten') and n.output[0] in sh and all(sh[n.output[0]]):
            k+=1;nm=f'shape_fix_{k}';g.initializer.append(nh.from_array(np.array(sh[n.output[0]],np.int64),nm));out.append(H.make_node('Reshape',[n.input[0],nm],list(n.output),name=n.name+'_r'))
        elif n.op_type=='Gemm':
            a={x.name:H.get_attribute_value(x) for x in n.attribute};w=C[n.input[1]];w=w.T if a.get('transB') else w;k+=1;g.initializer.append(nh.from_array(np.ascontiguousarray(w),f'w_{k}'))
            out.append(H.make_node('MatMul',[n.input[0],f'w_{k}'],[n.output[0]+'_mm'],name=n.name+'_mm'));out.append(H.make_node('Add',[n.output[0]+'_mm',n.input[2]],list(n.output),name=n.name+'_add'))
        elif n.op_type=='Tile':
            k+=1;nm=f'shape_fix_{k}';g.initializer.append(nh.from_array(np.array(sh[n.output[0]],np.int64),nm));out.append(H.make_node('Expand',[n.input[0],nm],list(n.output),name=n.name))
        else:out.append(n)
    del g.node[:];g.node.extend(out);used={i for n in g.node for i in n.input};ini=[i for i in g.initializer if i.name in used];del g.initializer[:];g.initializer.extend(ini);onnx.checker.check_model(m);onnx.save(m,dst)
    return sh
if __name__=='__main__':
    c=YAMLConfig(R+'/configs/dfine/objects365/dfine_hgnetv2_s_obj365.yml',resume=CK);c.yaml_cfg['HGNetv2']['pretrained']=False
    k=torch.load(CK,map_location='cpu',weights_only=False);c.model.load_state_dict(k['ema']['module'] if 'ema' in k else k['model']);m=c.model.deploy().eval()
    class W(torch.nn.Module):
        def __init__(s):
            super().__init__();s.m=m;from train_place import Place;s.p=Place();s.p.load_state_dict(torch.load(PLACE,map_location='cpu'))
        def forward(s,x):
            f=s.m.encoder(s.m.backbone(x));o=s.m.decoder(f);return o['pred_logits'],o['pred_boxes'],s.p(*f)
    w=W().eval();x=torch.rand(1,3,640,640)
    with torch.no_grad():
        a=w(x);F.grid_sample=grid;b=w(x);print('바꾸기 전후 차이',[float((p-q).abs().max()) for p,q in zip(a,b)])
        torch.onnx.export(w,(x,),OUT,input_names=['input'],output_names=['logits','boxes','place'],opset_version=16,do_constant_folding=True,dynamo=False)
    import onnxsim;s,ok=onnxsim.simplify(onnx.load(OUT));assert ok;onnx.save(s,OUT)
    from collections import Counter;print(len(s.graph.node),Counter(n.op_type for n in s.graph.node))
    fix(OUT,OUT)      # OpenCV가 못 읽거나 틀리게 계산하는 Unsqueeze·Tile·Gemm을 바꾼다
