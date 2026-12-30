import java.nio.file.*; import java.util.*;
import org.opencv.core.*; import org.opencv.imgcodecs.Imgcodecs; import org.opencv.imgproc.Imgproc;
import kr.eye4u.engine.*;
public class EngineTest {
  static int fail=0; static void ok(boolean c,String m){System.out.println((c?"  통과 ":"  실패 ")+m); if(!c)fail++;}
  static final int W=480,H=640; static final double F=500;
  static Det at(int cls,double d,double lat,double rh,double rw){ double h=F*rh/d,w=F*rw/d,cx=W/2.0+F*lat/d,cy=H/2.0+20; 
    return new Det(cls,.8f,(float)Math.max(0,cx-w/2),(float)Math.max(0,cy-h/2),(float)Math.min(W,cx+w/2),(float)Math.min(H,cy+h/2)); }
  interface Sc{ List<Det> at(double t);}
  static List<String> run(double sec,Sc s,int[] close){ Guide g=new Guide(); List<String> o=new ArrayList<>();
    for(long t=0;t<sec*1000;t+=120){ Guide.Result r=g.step(s.at(t/1000.0),1000+t,W,H,F); if(r.tooClose&&close!=null)close[0]++; if(r.say!=null)o.add(String.format("%.1f초 %s%s",t/1000.0,r.say.text,r.say.urgent?" [긴급]":""));}
    return o; }
  static byte[] nv21(Mat bgr){ Mat y=new Mat(); Imgproc.cvtColor(bgr,y,Imgproc.COLOR_BGR2YUV_I420); int w=bgr.cols(),h=bgr.rows(); byte[] i=new byte[w*h*3/2]; y.get(0,0,i); byte[] n=i.clone(); int q=w*h/4; for(int k=0;k<q;k++){n[w*h+2*k]=i[w*h+q+k]; n[w*h+2*k+1]=i[w*h+k];} return n; }
  public static void main(String[] a) throws Exception{
    System.loadLibrary("opencv_java4120"); Core.setNumThreads(2);
    for(String m:new String[]{"nano","tiny"}){ Detector d=new Detector(Files.readAllBytes(Paths.get("assets/models/yolox_"+m+".onnx")));
      for(String f:new String[]{"t_bus.jpg","t_dog.jpg"}){ Mat img=Imgcodecs.imread("../dl/"+f); long t=System.nanoTime(); List<Det> r=d.detect(img); t=System.nanoTime()-t;
        System.out.println(m+" "+f+" "+t/1000000+"ms");
        for(Det x:r){ System.out.printf("   %s %.2f [%.0f %.0f %.0f %.0f]%n",Labels.of(x.cls).ko,x.score,x.x1,x.y1,x.x2,x.y2);}
        // 폰 카메라처럼 눕혀서 NV21로 넘겨도 같은 결과인가
        Mat s=new Mat(); Imgproc.resize(img,s,new Size(img.cols()/4*2,img.rows()/4*2)); Mat rot=new Mat(); Core.rotate(s,rot,Core.ROTATE_90_COUNTERCLOCKWISE);
        Mat up=Detector.upright(new Frame(Frame.NV21,rot.cols(),rot.rows(),nv21(rot),90,500,0)); List<Det> r2=d.detect(up);
        ok(up.cols()==s.cols()&&Math.abs(r2.size()-r.size())<=1&&!r2.isEmpty()&&r2.get(0).iou(new Det(0,0,r.get(0).x1/2,r.get(0).y1/2,r.get(0).x2/2,r.get(0).y2/2))>.7 || r2.size()>0&&r2.stream().anyMatch(z->Math.abs(z.cx()*2-r.get(0).cx())<30),"NV21·회전 입력 "+r2.size()+"/"+r.size());
        ok(!Detector.blind(img),"밝은 사진은 정상");
      }}
    ok(Detector.blind(new Mat(480,640,CvType.CV_8UC3,new Scalar(5,5,5))),"가린 렌즈 감지");
    int[] c={0};
    List<String> o=run(8,t->Arrays.asList(at(0,Math.max(.8,8-t),0,1.65,.5)),c); System.out.println("걸어서 사람에게 접근: "+o); ok(o.size()>=3&&o.size()<=6&&c[0]>0&&o.get(o.size()-1).contains("바로 앞"),"단계별 안내와 근접 경고");
    o=run(10,t->Arrays.asList(at(0,3,-1.5,1.65,.5)),null); System.out.println("왼쪽에 서 있는 사람: "+o); ok(o.size()==1&&o.get(0).contains("왼쪽"),"한 번만 말함");
    o=run(5,t->Arrays.asList(at(0,3,-.5,1.65,.5),at(0,3.3,.1,1.65,.5),at(0,3.1,.4,1.65,.5)),null); System.out.println("사람 셋: "+o); ok(o.size()<=2&&o.get(0).contains("정면")&&o.get(0).contains("2명"),"묶어서 말함");
    o=run(4,t->Arrays.asList(at(0,2,0,1.65,.5),at(2,Math.max(2,18-5*t),1.8,1.5,1.8)),null); System.out.println("사람 앞에 있고 차가 달려옴: "+o); ok(o.stream().anyMatch(s->s.contains("자동차 다가옴")&&s.contains("긴급")),"다가오는 차 우선");
    o=run(5,t->Arrays.asList(at(2,Math.max(2,10-1.2*t),1.8,1.5,1.8)),null); System.out.println("주차된 차로 걸어감: "+o); ok(o.stream().noneMatch(s->s.contains("다가옴")),"내가 걷는 것을 '다가옴'으로 오인하지 않음");
    int[] hh={0,14,16,-14,-16,44,46,-46,90,-90,180,-180}, ex={12,12,1,12,11,1,2,10,3,9,6,6}; boolean all=true; for(int i=0;i<hh.length;i++) all&=Guide.clock(hh[i])==ex[i]; ok(all,"각도→시각 변환");
    ok(Guide.direction(-20,0).equals("11시 왼쪽")&&Guide.direction(0,0).equals("12시 정면")&&Guide.direction(12,0).equals("12시 약간 오른쪽")&&Guide.direction(20,1).equals("1시 방향")&&Guide.direction(-20,2).equals("왼쪽"),"세 가지 말하기 방식");
    o=run(6,t->Arrays.asList(at(0,2,-.9+.3*t,1.65,.5)),null); System.out.println("앞을 가로질러 가는 사람: "+o); ok(o.size()>=2&&o.size()<=4&&o.get(0).contains("11시 왼쪽"),"움직이면 방향을 새로 말함");
    o=run(5,t->Arrays.asList(at(0,2,-.54+.03*Math.sin(t*20),1.65,.5)),null); System.out.println("11시와 12시 경계에서 흔들림: "+o); ok(o.size()<=2,"경계에서 말을 번복하지 않음");
    Calendar c1=new GregorianCalendar(2026,11,29,15,5); Scene sc=new Scene(1000,false,26);
    sc.items.add(new Scene.Item(Labels.of(0),2.1,-20,false)); sc.items.add(new Scene.Item(Labels.of(0),2.6,-22,false)); sc.items.add(new Scene.Item(Labels.of(2),6,18,false)); sc.items.add(new Scene.Item(Labels.of(56),3,0,false));
    String[][] qa={{"앞에 뭐 있어?","11시 왼쪽, 사람 2명, 2미터"},{"전방 상황이 어때","의자"},{"지금 몇 시야?","지금은 오후 3시 5분입니다"},{"몇시","오후 3시 5분"},{"사람 몇 시 방향이야","11시 왼쪽, 사람 2명"},{"사람 몇 시에 있어","11시"},{"차 있어?","1시 오른쪽, 자동차, 6미터"},{"왼쪽에 뭐 있어","사람 2명"},{"1시 방향에 뭐 있어","자동차"},{"열한 시 방향","사람"},{"여섯 시 방향에 뭐 있어","보이지 않는 쪽"},{"두 시 방향에 뭐 있어","보이지 않는 쪽"},{"10시 방향","보이지 않는 쪽"},{"버스 와?","버스가 없습니다"},{"계단 있어?","알아본 계단이 없습니다"},{"지금 건너도 돼?","판단해 드릴 수 없습니다"},{"뒤에 누가 있어","뒤쪽은 볼 수 없습니다"},{"오늘 무슨 요일이야","12월 29일 화요일"},{"앞에 상황이 어떤지 지금 몇 시인지 알려줘","오후 3시 5분입니다. 11시"},{"노래 틀어줘","아직 답할 수 없습니다"},{"의자 어디 있어","12시 정면, 의자, 3미터"},{"몇 시 방향에 있어","11시"}};
    for(String[] x:qa){ String r=Answer.to(x[0],sc,1200,c1,0,null); ok(r.contains(x[1]),"\""+x[0]+"\" → "+r); }
    ok(!Answer.to("앞에 뭐 있어",sc,1200,c1,0,null).contains("오후"),"상황만 물으면 시각은 말하지 않음");
    ok(Answer.to("앞에 뭐 있어",null,0,c1,0,null).contains("시작을 먼저")&&Answer.to("앞에 뭐 있어",sc,9000,c1,0,null).contains("영상이 끊겨")&&Answer.to("앞에 뭐 있어",new Scene(1000,true,26),1200,c1,0,null).contains("가려졌거나"),"못 보는 상태에서는 못 본다고 답함");
    ok(Answer.to("앞에 뭐 있어",new Scene(1000,false,26),1200,c1,0,null).contains("못 본 것이 있을 수"),"없을 때 안전하다고 말하지 않음");
    { Guide g=new Guide(); g.conversation=true; int person=0,car=0,beep=0; for(long t=0;t<4000;t+=120){ Guide.Result r=g.step(Arrays.asList(at(0,1,0,1.65,.5),at(2,Math.max(2,18-5*t/1000.0),1.8,1.5,1.8)),1000+t,W,H,F); if(r.tooClose)beep++; if(r.say!=null){ if(r.say.text.contains("사람"))person++; if(r.say.text.contains("다가옴")&&r.say.urgent)car++; } } ok(person==0&&beep==0&&car>0,"통역 중: 마주 선 상대는 조용히, 다가오는 차는 경고"); }
    { Guide g=new Guide(); g.task(Arrays.asList("컵"),Collections.<String>emptyList()); List<String> u=new ArrayList<>(); for(long t=0;t<20000;t+=120){ List<Det> d=new ArrayList<>(); if(t>11000)d.add(at(41,1.5,-.6+.05*(t-11000)/1000.0,.1,.08)); if(t>15000)d.add(at(0,1,0,1.65,.5)); Guide.Result r=g.step(d,1000+t,W,H,F); if(r.say!=null)u.add(String.format("%.1f초 %s",t/1000.0,r.say.text)); } System.out.println("컵 찾기: "+u); ok(u.get(0).contains("아직 안 보입니다")&&u.stream().filter(x->x.contains("컵")).count()>=2&&u.stream().anyMatch(x->x.contains("사람, 바로 앞")),"못 찾으면 알리고, 찾으면 방향을 이어 말하고, 급한 경고는 끼어듦"); }
    o=run(4,t->Arrays.asList(at(41,1,0,.1,.08)),null); ok(o.isEmpty(),"평소에는 컵을 말하지 않음");
    { Guide g=new Guide(); g.task(Collections.<String>emptyList(),Arrays.asList("의자")); List<String> u=new ArrayList<>(); for(long t=0;t<6000;t+=120){ Guide.Result r=g.step(Arrays.asList(at(0,3,-.9,1.65,.5),at(56,3,.2,.9,.5),at(2,Math.max(2,22-5*t/1000.0),1.8,1.5,1.8)),1000+t,W,H,F); if(r.say!=null)u.add(r.say.text);} System.out.println("의자만: "+u); ok(u.stream().noneMatch(x->x.contains("사람"))&&u.stream().anyMatch(x->x.contains("의자"))&&u.stream().anyMatch(x->x.contains("다가옴")),"골라 들어도 다가오는 차는 경고"); }
    String[][] tk={{"의자 찾아줘","의자를 찾겠습니다"},{"내 컵 좀 찾아 줘","컵을 찾겠습니다"},{"핸드폰 찾아줘","휴대폰을 찾겠습니다"},{"사람만 알려줘","사람만 알려"},{"차만 알려줘","차만 알려"},{"원래대로 해줘","평소처럼"},{"그만 찾아","평소처럼"}};
    for(String[] x:tk){ Task t=Task.of(x[0]); ok(t!=null&&t.unknown==null&&t.speech().contains(x[1]),"\""+x[0]+"\" → "+(t==null?null:t.speech())); }
    ok(Task.of("엘리베이터 찾아줘").unknown.equals("엘리베이터")&&Task.of("앞에 뭐 있어")==null,"모르는 물건은 AI로 넘김");
    for(String x:new String[]{"앞에 뭐 있어?","지금 몇 시야?","사람 몇 시 방향이야","전방 상황이 어때","왼쪽에 의자 있어","오늘 무슨 요일이야","지금 건너도 돼?","차 있어?"}) ok(Answer.simple(x),"폰에서 답함: "+x);
    for(String x:new String[]{"저 간판 무슨 가게야?","앞에 있는 사람 무슨 옷 입었어?","이 옷 무슨 색이야","이 음식 이름이 뭐야","오늘 뭐 먹을까","빈자리 있어?"}) ok(!Answer.simple(x),"AI로 보냄: "+x);
    { Guide g=new Guide(); Guide.Result r=null; for(int i=0;i<3;i++) r=g.step(Arrays.asList(at(0,2,-.9,1.65,.5),at(0,3,0,1.65,.5),at(56,2.5,.2,.9,.5)),1000+i*120,W,H,F);
      TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul")); String s=LogFormat.seen(1798511463000L,r.tracks,W,H,new double[]{37.566535,126.977969,8}), n=LogFormat.seen(1798511463000L,r.tracks,W,H,null); System.out.print(LogFormat.SEEN+s);
      String[] l=s.split("\r\n"); boolean cols=l.length==3; int want=LogFormat.SEEN.trim().split(",",-1).length; for(String x:(s+n).split("\r\n")) cols&=x.split(",",-1).length==want; ok(cols&&s.contains("사람,2,1,")&&s.contains("사람,2,2,")&&s.contains("의자,1,1,12시")&&s.contains("37.566535,126.977969,8")&&l[0].matches("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d,.*"),"감지 기록 형식");
      String u=LogFormat.used(1798511463000L,"말한 명령","=1+1, \"앞\"에\n뭐 있어"); System.out.print(u); ok(u.trim().endsWith("\"'=1+1, \"\"앞\"\"에 뭐 있어\""),"쉼표·따옴표·수식 처리"); }
    Random R=new Random(1); o=run(10,t->R.nextInt(3)==0?Collections.<Det>emptyList():Arrays.asList(at(0,3*(1+.12*R.nextGaussian()),-1.5,1.65,.5)),null); System.out.println("흔들리고 끊기는 인식: "+o); ok(o.size()<=2,"수다스럽지 않음");
    o=run(3,t->Math.abs(t-1.2)<.05?Arrays.asList(at(0,2,0,1.65,.5)):Collections.<Det>emptyList(),null); ok(o.isEmpty(),"한 번 스친 오인식은 무시");
    o=run(5,t->Collections.<Det>emptyList(),null); ok(o.isEmpty(),"아무것도 없으면 조용함");
    System.out.println(fail==0?"전체 통과":"실패 "+fail); System.exit(fail);
  }}
