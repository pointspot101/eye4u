package kr.eye4u.source; import android.os.Handler; import java.util.*;
/** 가짜 안경. mode로 상황을 바꾼다: ""=정상, hardlock=암호화돼도 거절(제조사 잠금), noenc=암호화 안 됨, dead=무응답 */
class GlassesLink { interface Owner { void up(); void down(String w); void packet(Cyan.Packet p); void status(String s); }
 static GlassesLink one=new GlassesLink(); static GlassesLink get(android.content.Context c){return one;} final Handler h=new Handler(); Owner o; static String mode=""; static List<String> log=Collections.synchronizedList(new ArrayList<>()); static byte[] jpg; int drop, no, zero; Cyan.Joiner j=new Cyan.Joiner();
 void attach(Owner x,String m){h.post(()->{o=x;o.up();});} void detach(Owner x){h.post(()->{if(o==x)o=null;});} String name(){return "AG-A1";} String mac(){return "10:20:30:AA:BB:CC";} int crypt=-1; boolean live; static boolean open, dropped; boolean registered(){return true;} void drop(){dropped=true;o=null;}
 /** 암호화를 맞춘 뒤 then. mode에 따라 결과가 다르다 */
 boolean securing(){return false;}
 void secure(Runnable then){ h.postDelayed(()->{ if(o==null)return;
   if(mode.equals("hardlock")){crypt=1;open=false;} else if(mode.equals("noenc")){crypt=0;open=false;} else if(!mode.equals("dead")){crypt=1;open=true;}
   then.run(); },300); }
 void rx(int cmd,int... v){byte[] b=new byte[v.length];for(int i=0;i<v.length;i++)b[i]=(byte)v[i];raw(cmd,b);} void raw(int cmd,byte[] b){for(Cyan.Packet p:j.feed(Cyan.pack(cmd,b)))if(o!=null)o.packet(p);}
 void chunk(int i){int n=(jpg.length+999)/1000;byte[] d=Arrays.copyOfRange(jpg,i*1000,Math.min(jpg.length,i*1000+1000)),k=new byte[d.length+5];k[0]=1;k[1]=(byte)n;k[3]=(byte)i;System.arraycopy(d,0,k,5,d.length);raw(0xFD,k);}
 void send(int cmd,byte... p){ log.add(Integer.toHexString(cmd)+":"+Arrays.toString(p)); h.postDelayed(()->{ if(o==null||mode.equals("dead"))return;
   if(cmd==0x41&&!open){rx(0x41,3);return;}       // 암호화 전이면 카메라 거절
   if(cmd==0x42)rx(0x42,88,0);
   if(cmd==0x41&&p.length>2&&p[2]==0x14){ if(mode.equals("nolive"))rx(0x41,2,1,0x14,0,0x21); else if(p[3]==2)raw(0x41,new byte[]{2,1,0x14,1,6,0,8,0,'A','G','_','1','2','3','p','a','s','s','w','o','r','d'}); else if(mode.equals("lowbat"))rx(0x41,2,1,0x8A); else if(!mode.equals("noack"))rx(0x41,2,1,0x14,1); }
   if(cmd==0x41&&p.length==2&&p[1]==3)rx(0x73,8,127,0,0,1);
   if(cmd==0x41&&p.length>2&&p[2]==6){ if(mode.equals("busy")&&no++<1){rx(0x41,2,1,6,0,7);return;} rx(0x41,2,1,6,1); h.postDelayed(()->{ if(mode.equals("empty")&&zero++<1){rx(0x73,2,0,0,255,1);return;} int n=(jpg.length+999)/1000; rx(0x73,2,0,n,1,0,mode.equals("fast")?1:0); },100); }
   if(cmd==0xFD){ int n=(jpg.length+999)/1000; if(p[1]==-1){for(int i=0;i<n;i++)if(i!=5)chunk(i);} else { int i=p[1]&255; if(mode.equals("drop")&&i==9&&drop++<1)return; chunk(i);} }
 },5);} }
