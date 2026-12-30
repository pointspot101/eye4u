# RTMDet-Ins-tiny(Apache-2.0)에서 휴대폰 엔진이 처리하지 못하는 뒷부분을 떼어낸다. 크기는 640으로 적혀 있지만 32의 배수면 다른 크기도 들어간다.
# 사용: python3 make_outline.py 원본.onnx 결과.onnx
import sys,onnx,numpy as np
from onnx import helper as H,numpy_helper as nh,TensorProto as T
m=onnx.load(sys.argv[1]);g=m.graph
for n in g.node:
    if n.op_type=='Resize' and 'mask_head' in n.name:
        big='Resize_1' in n.name;s=4. if big else 2.
        g.initializer.append(nh.from_array(np.array([1,1,s,s],np.float32),n.name+'_scale'))
        g.initializer.append(nh.from_array(np.array([],np.float32),n.name+'_roi'))
        del n.input[:];n.input.extend(['/neck/out_convs.%d/activate/Mul_output_0'%(2 if big else 1),n.name+'_roi',n.name+'_scale'])
out=[]
for i in range(3):
    o='L%d'%(8*2**i);out.append(o)
    g.node.append(H.make_node('Concat',['/bbox_head/rtm_%s.%d/Conv_output_0'%(k,i) for k in('cls','reg','kernel')],[o],axis=1,name='cat'+o))
g.node.append(H.make_node('Identity',['/bbox_head/mask_head/projection/Conv_output_0'],['feat'],name='featout'));out.append('feat')
need=set(out);keep=[]
for n in reversed(g.node):
    if any(o in need for o in n.output):keep.append(n);need.update(n.input)
del g.node[:];g.node.extend(reversed(keep))
del g.output[:];g.output.extend([H.make_tensor_value_info(o,T.FLOAT,[1,253 if o!='feat' else 8,o+'h',o+'w']) for o in out])
ini=[i for i in g.initializer if i.name in need];del g.initializer[:];g.initializer.extend(ini);del g.value_info[:]
onnx.checker.check_model(m);onnx.save(m,sys.argv[2]);print(len(g.node),'nodes')
