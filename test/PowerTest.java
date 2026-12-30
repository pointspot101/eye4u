import kr.eye4u.engine.*;
public class PowerTest { static int fail=0; static void ok(boolean c,String m){System.out.println((c?"통과 ":"실패 ")+m);if(!c)fail++;}
  static byte[] pic(int v){byte[] b=new byte[768];java.util.Arrays.fill(b,(byte)v);return b;}
  /** 가만히 두기: ms 동안 100ms마다 센서와 영상 */
  static long quiet(Pace p,long t,long ms,double amp,int drift){ for(long e=t+ms;t<e;t+=100){p.shake(0,0,9.81+(t/100%2==0?amp:-amp),t);if(t%400==0)p.view(pic(100+(int)(t/400*drift%100)),t);}return t;}
  public static void main(String[] a){ Pace p=new Pace(0); long t=quiet(p,0,2500,.1,0); ok(p.gap(t)==180,"처음 3초는 원래 속도"); t=quiet(p,t,2000,.1,0); ok(p.gap(t)==400,"가만히 있으면 천천히"); 
    p.shake(0,0,12,t);ok(p.gap(t)==180,"흔들리면 바로 복귀"); t=quiet(p,t,5000,1.5,0);ok(p.gap(t)==180,"걷는 동안 원래 속도"); t=quiet(p,t,6000,.1,0);ok(p.gap(t)==400,"멈추면 다시 천천히");
    p.busy(t);ok(p.gap(t)==180,"물체가 보이면 바로 복귀"); t=quiet(p,t,6000,.1,5);ok(p.gap(t)==180,"흔들림 없이 이동(휠체어)해도 영상으로 앎"); t=quiet(p,t,6000,.1,0);ok(p.gap(t)==400&&p.gap(t+2500)==180,"센서가 끊기면 원래 속도"); Pace n=new Pace(0);n.view(pic(9),0);ok(n.gap(60000)==180,"센서가 없는 폰은 쉬지 않음");
    Power w=new Power(); ok(w.step(80,false,0,false,0)==null,"80%는 조용"); String s=w.step(30,false,0,false,1); ok(s!=null&&s.contains("30"),""+s); ok(w.step(29,false,0,false,2)==null&&!w.thrift(),"같은 단계는 한 번만"); s=w.step(15,false,0,true,3); ok(s.contains("그대로")&&w.thrift(),""+s); s=w.step(5,false,0,false,4);ok(s.contains("충전"),""+s); ok(w.step(4,false,0,false,5)==null,"되풀이 안 함"); w.step(20,true,0,false,6);ok(!w.thrift(),"충전하면 절전 해제"); ok(w.step(15,false,0,false,7)!=null,"충전 뒤 다시 알림"); 
    w=new Power(); s=w.step(3,false,0,false,0);ok(s.contains("3퍼센트")&&w.step(3,false,0,false,1)==null,"낮은 상태로 시작해도 한 번만");
    w=new Power(); ok(w.step(90,false,2,true,0)==null&&w.thrift(),"발열 2단계: 말없이 화면 계산 쉼"); ok(w.step(90,false,3,true,1)!=null&&w.step(90,false,3,true,2)==null,"3단계 한 번 알림"); ok(w.step(90,false,4,true,3)!=null,"4단계 알림"); w.step(90,false,0,true,30000);ok(w.thrift(),"식은 직후에는 유지"); w.step(90,false,0,true,70000);ok(!w.thrift(),"1분 식으면 해제");
    w=new Power(); w.step(90,false,0,false,0); w.step(84,false,0,true,1800000-1); s=w.log(); ok(s!=null&&s.contains("음성")&&s.contains("12%"),""+s); ok(w.log()==null,"기록은 한 번"); w.finish(83,1800000+60000); ok(w.log()==null,"10분 미만은 계산 안 함");
    ok(Command.of("화면 켜 줘")==Command.SCREEN_ON&&Command.of("화면 꺼줘")==Command.SCREEN_OFF&&Command.of("음성 모드로 해줘")==Command.SCREEN_OFF,"화면 명령"); ok(Command.of("컴퓨터 화면 꺼져 있어?")==Command.ASK&&Command.of("화면에 뭐라고 써있어")==Command.READ&&Command.of("불 켜줘")==Command.LIGHT_ON,"비슷한 말은 구분");
    System.exit(fail);}}
