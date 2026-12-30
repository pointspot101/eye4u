# 모델의 큰 숫자표를 절반 크기(16비트)로 저장한다. OpenCV가 읽을 때 32비트로 되돌린다. 사용: python slim.py 원본.onnx 결과.onnx
import sys,onnx,numpy as np
from onnx import numpy_helper as nh
m=onnx.load(sys.argv[1])
for i in m.graph.initializer:
    if i.data_type==1 and np.prod(i.dims)>2000:
        a=nh.to_array(i)
        if np.abs(a).max()<60000:i.CopyFrom(nh.from_array(a.astype(np.float16),i.name))
onnx.save(m,sys.argv[2])
