package kr.eye4u;
import com.sun.net.httpserver.*; import java.net.*; import org.json.*;
/** 앱이 중계 서버에 보내는 것과 받는 것을 시험한다. 인자로 주소를 주면 그 서버와도 주고받는다. */
public class AiTest { static int code; static String body, reply, id; static int fail=0; static final String U="http://127.0.0.1:18080", ID="0b1c2d3e-0000-4000-8000-000000000001";
  static void ok(boolean c,String m){System.out.println((c?"통과 ":"실패 ")+m);if(!c)fail++;}
  static String go(){ try{return PictureAi.describe(U,ID,"/9j/AA","왼쪽 그림 설명해줘");}catch(PictureAi.Problem p){return "문제: "+p.getMessage();} }
  public static void main(String[] a)throws Exception{ HttpServer s=HttpServer.create(new InetSocketAddress("127.0.0.1",18080),0);
    s.createContext("/",h->{id=h.getRequestHeaders().getFirst("x-eye4u-id");body=new String(h.getRequestBody().readAllBytes(),"UTF-8");byte[] r=reply.getBytes("UTF-8");h.sendResponseHeaders(code,r.length);h.getResponseBody().write(r);h.close();}); s.start();
    code=200;reply="{\"say\":\"**가운데**에 나무가 있습니다.\"}"; String r=go(); JSONObject q=new JSONObject(body);
    ok(r.equals("가운데에 나무가 있습니다."),r); ok(ID.equals(id)&&q.getString("kind").equals("describe")&&q.getString("image").equals("/9j/AA")&&q.getString("question").contains("왼쪽"),"그림 설명 요청 형식");
    reply="{\"say\":\"Where is the restroom?\"}"; r=PictureAi.translate(U,ID,"Korean","English","화장실이 어디예요?"); q=new JSONObject(body); ok(r.startsWith("Where")&&!q.has("image")&&q.getString("words").startsWith("화장실"),"통역은 사진을 보내지 않음");
    reply="{\"say\":\"컵을 찾겠습니다.\",\"seek\":[\"컵\"],\"only\":[],\"normal\":false}"; PictureAi.Reply z=PictureAi.ask(U,ID,"/9j/AA","컵 어디 있어","컵, 의자","의자","","오후 3시"); q=new JSONObject(body); ok(z.seek.size()==1&&z.seek.get(0).equals("컵")&&!z.normal&&q.getString("names").contains("의자")&&q.getString("now").equals("오후 3시"),"자유 질문");
    code=429;reply="{\"error\":\"오늘 쓸 수 있는 AI 질문 횟수를 다 썼습니다\",\"code\":\"day\"}";r=go();ok(r.contains("횟수를 다"),"서버의 이유를 그대로 읽음 → "+r);
    code=502;reply="<html>";r=go();ok(r.contains("502"),"이유 없는 오류 → "+r); code=302;reply="";r=go();ok(r.startsWith("문제"),"다른 주소로 넘기면 따라가지 않음");
    code=200;for(String t:new String[]{"{}","oops",""}){reply=t;r=go();ok(r.startsWith("문제"),"빈 답·깨진 답 → "+r);}
    reply="{\"ok\":true,\"name\":\"eye4u\",\"ready\":true}";ok(PictureAi.check(U)==2,"서버 준비됨");reply="{\"ok\":true,\"name\":\"eye4u\",\"ready\":false}";ok(PictureAi.check(U)==1,"서버 준비 안 됨");reply="{\"name\":\"x\"}";ok(PictureAi.check(U)==0,"다른 서버 거절");
    s.stop(0);ok(go().contains("인터넷")&&PictureAi.check(U)==0,"연결 없음");
    if(a.length>0){ r=PictureAi.describe(a[0],ID,a[1],"설명해줘"); ok(!r.isEmpty(),"실제 중계 서버: 그림 → "+r); z=PictureAi.ask(a[0],ID,a[1],"컵 찾아줘","컵","","","지금"); ok(!z.say.isEmpty(),"실제 중계 서버: 질문 → "+z.say+z.seek); r=PictureAi.translate(a[0],ID,"Korean","English","안녕하세요"); ok(!r.isEmpty(),"실제 중계 서버: 통역 → "+r); try{PictureAi.describe(a[0],ID,"QUJD","x");ok(false,"사진 아님");}catch(PictureAi.Problem p){ok(p.getMessage().length()>5,"실제 중계 서버: 거절 이유 → "+p.getMessage());} }
    System.exit(fail);}}
