from PIL import Image,ImageDraw,ImageFont,ImageFilter
import numpy as np,cv2,os
F='/usr/share/fonts/opentype/noto/';os.makedirs('out/pages',exist_ok=True)
serif=lambda s:ImageFont.truetype(F+'NotoSerifCJK-Regular.ttc',s,index=1); sans=lambda s:ImageFont.truetype(F+'NotoSansCJK-Bold.ttc',s,index=1)
def page(cols,title,W=1500,H=1900):
    im=Image.new('RGB',(W,H),(250,247,238));d=ImageDraw.Draw(im);d.text((130,120),title,font=sans(64),fill=(20,20,20))
    cw=(W-260)//len(cols)
    for i,c in enumerate(cols):
        for j,l in enumerate(c): d.text((130+i*cw,280+j*76),l,font=serif(38),fill=(30,30,30))
    return im
def photo(im,name,tilt=0,rot=0,noise=6,blur=.8):
    a=cv2.cvtColor(np.array(im),cv2.COLOR_RGB2BGR);h,w=a.shape[:2]
    bg=np.full((2400,1800,3),(70,90,110),np.uint8);src=np.float32([[0,0],[w,0],[w,h],[0,h]]);dst=np.float32([[170,260],[1640,210+tilt],[1690,2130+tilt],[120,2100]])
    M=cv2.getPerspectiveTransform(src,dst);bg=cv2.warpPerspective(a,M,(1800,2400),bg,borderMode=cv2.BORDER_TRANSPARENT)
    g=np.linspace(.65,1.05,1800)[None,:,None];bg=bg*g;bg=cv2.GaussianBlur(bg,(0,0),blur)+np.random.default_rng(1).normal(0,noise,bg.shape);bg=np.clip(bg,0,255).astype(np.uint8)
    if rot: bg=np.ascontiguousarray(np.rot90(bg,rot//90))
    cv2.imwrite(f'out/pages/{name}.jpg',bg,[1,88])
one=["마을 어귀에는 오래된 느티나무가 한 그루 서 있었다.","여름이면 사람들은 그 그늘에 모여 앉아","부채를 부치며 이런저런 이야기를 나누었다.","아이들은 나무 둘레를 뛰어다니다가","해가 기울면 저마다 집으로 돌아갔다.","Page 27 - The Old Tree, 1984"]
p=page([one],"느티나무 이야기");photo(p,'book');photo(p,'tilt',tilt=70);photo(p,'side',rot=90);photo(p,'upside',rot=180)
photo(page([["왼쪽 단의 첫째 줄입니다.","둘째 줄이 이어집니다.","셋째 줄로 끝납니다."],["오른쪽 단은 나중에","읽어야 합니다.","마지막 문장입니다."]],"두 단으로 된 책"),'two')
m=Image.new('RGB',(1500,1900),(255,255,255));d=ImageDraw.Draw(m)
for j,l in enumerate(["감기약 정제","1회 2정, 1일 3회 식후 30분에 복용","아세트아미노펜 500mg","유효기간 2027.08.15"]): d.text((120,300+j*150),l,font=sans(60),fill=(0,0,0))
photo(m,'med')
cv2.imwrite('out/pages/blank.jpg',np.random.default_rng(2).integers(90,140,(1200,900,3)).astype(np.uint8))

long=["나는 그날 아침 일찍 일어나 창문을 열고 바깥을 내다보았다.","골목에는 밤새 내린 눈이 소복하게 쌓여 있었고 아무도","지나가지 않은 길 위로 고양이 발자국만 나란히 찍혀 있었다.","어머니는 부엌에서 된장국을 끓이고 계셨다. 구수한 냄새가","방 안까지 퍼져 들어왔다. 나는 외투를 걸치고 마당으로","나가 빗자루를 들었다. 눈은 생각보다 무거웠고 손끝은","금세 시렸다. 그래도 대문까지 길을 내고 나니 마음이","한결 가벼워졌다. 그때 옆집 할아버지가 문을 열고 나와","고맙다며 따뜻한 고구마 두 개를 건네주셨다."]
import json;json.dump(long,open('out/pages/long.json','w'))
im=Image.new('RGB',(1500,1900),(250,247,238));d=ImageDraw.Draw(im)
for j,l in enumerate(long*2): d.text((110,120+j*92),l,font=serif(46),fill=(30,30,30))
photo(im,'long');photo(im,'blur',blur=5,noise=12)
open('out/pages/long.txt','w').write(''.join(long*2).replace(' ',''))
