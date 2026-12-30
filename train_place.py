# 벽·문·계단을 알아보는 작은 모델을 학습시킨다. 물건 인식 모델(D-FINE-S)의 중간 결과를 그대로 받아 쓰므로 아주 가볍다.
# 정답: Swin-T UPerNet(ADE20K)의 판단 + DoorDetect 데이터에 사람이 표시한 문
import numpy as np,torch,torch.nn as nn,torch.nn.functional as F,time,sys
B='/home/claude/dl/ade/';S=(80,40,20);K=17
class Place(nn.Module):
    def __init__(s,c=96):
        super().__init__();s.p=nn.ModuleList([nn.Sequential(nn.Conv2d(256,c,1,bias=False),nn.BatchNorm2d(c),nn.ReLU()) for _ in S])
        def b():return nn.Sequential(nn.Conv2d(c,c,3,padding=1,bias=False),nn.BatchNorm2d(c),nn.ReLU())
        s.m=b();s.d=nn.Sequential(nn.Conv2d(c,c,3,padding=4,dilation=4,bias=False),nn.BatchNorm2d(c),nn.ReLU());s.e=b();s.drop=nn.Dropout2d(.15);s.o=nn.Conv2d(c,K,1)
    def forward(s,a,b,c):
        x=F.interpolate(s.p[2](c),size=(40,40),mode='nearest')+s.p[1](b);x=x+s.d(x);x=F.interpolate(x,size=(80,80),mode='nearest')+s.p[0](a);x=x+s.m(x);return s.o(s.drop(s.e(x)))
def target(y,d):
    y=y.float()/255;o=(1-y.sum(1,keepdim=True)).clamp(0,1);t=torch.cat([y,o],1);door=d==1
    # 사람이 문이라고 표시한 곳: 선생이 벽·창문·기타로 본 칸을 문으로 바로잡는다. 표시가 없는 곳의 '문'은 덜 믿는다(수납장 문은 문이 아님)
    a=t.argmax(1);fixit=door&((a==0)|(a==3)|(a==4)|(a==9)|(a==16)|(a==15));dd=t[:,4].clone();cab=d==2
    t[:,16]=t[:,16]+torch.where(cab,dd,torch.where(door,torch.zeros_like(dd),dd*.5));t[:,4]=torch.where(cab,torch.zeros_like(dd),torch.where(door,dd,dd*.5))
    e=F.one_hot(torch.full_like(a,4),K).permute(0,3,1,2).float();return torch.where(fixit[:,None],.8*e+.2*t,t)
if __name__=='__main__':
    torch.manual_seed(0);rng=np.random.default_rng(0);X=[np.load(B+f'x{s}.npy',mmap_mode='r') for s in S];Y=np.load(B+'y.npy');D=np.load(B+'d.npy');n=len(Y)//4
    test=set(rng.permutation(n)[:150].tolist());tr=[i*4+v for i in range(n) if i not in test for v in range(4)]
    a=np.stack([(Y[:,k]>128).mean((1,2)) for k in range(16)],1);w=np.ones(len(Y));w[a[:,5]>.01]+=5;w[a[:,7]>.01]+=2;w[a[:,9]>.02]+=1;w[a[:,8]>.01]+=2;w[(D==1).mean((1,2))>.02]+=1;p=w[tr]/w[tr].sum()
    m=Place();print(sum(q.numel() for q in m.parameters()));E=int(sys.argv[1]);bs=24;st=len(tr)//bs;opt=torch.optim.AdamW(m.parameters(),1.5e-3,weight_decay=.05);sc=torch.optim.lr_scheduler.OneCycleLR(opt,2e-3,total_steps=E*st,pct_start=.1)
    cw=torch.ones(K);cw[5]=3;cw[6]=3;cw[7]=2;cw[8]=2;cw[4]=1.5;cw[9]=1.3;t0=time.time()
    for e in range(E):
        m.train();L=0;ix=np.sort(rng.choice(tr,st*bs,p=p));perm=rng.permutation(len(ix)//8)      # 디스크를 덜 헤매도록 8장씩 이어 읽는다
        for s in range(st):
            j=np.concatenate([ix[q*8:q*8+8] for q in perm[s*3:s*3+3]]);x=[torch.from_numpy(np.asarray(z[j]).astype(np.float32)) for z in X];t=target(torch.from_numpy(Y[j]),torch.from_numpy(D[j]))
            o=m(*x);l=-(t*o.log_softmax(1)*cw[None,:,None,None]).sum(1).mean();opt.zero_grad();l.backward();nn.utils.clip_grad_norm_(m.parameters(),5);opt.step();sc.step();L+=l.item()
        m.eval();I=np.zeros((K,3));hit=gt=fp=0
        with torch.no_grad():
            for i in sorted(test):
                x=[torch.from_numpy(np.asarray(z[i*4:i*4+1]).astype(np.float32)) for z in X];o=m(*x).argmax(1);t=target(torch.from_numpy(Y[i*4:i*4+1]),torch.from_numpy(D[i*4:i*4+1])).argmax(1)
                for k in range(K):I[k]+=[((o==k)&(t==k)).sum(),((o==k)|(t==k)).sum(),(t==k).sum()]
                g=(D[i*4]==1).mean()>.03;q=(o==4).float().mean()>.02;hit+=g and bool(q);gt+=bool(g);fp+=(not g) and bool(q)
        print(e,round(L/st,3),round(time.time()-t0),'IoU',{k:round(I[k,0]/max(1,I[k,1]),2) for k in range(K) if I[k,2]>50},f'문 사진 {hit}/{gt}, 문 없는 사진에서 오인 {fp}/{len(test)-gt}',flush=True);torch.save(m.state_dict(),B+'place.pt')
