import java.nio.file.*; import java.util.*; import org.opencv.core.*; import org.opencv.imgcodecs.Imgcodecs; import kr.eye4u.engine.*;
public class ReadTest { static int fail=0;
  static int ed(String a,String b){int[][] d=new int[a.length()+1][b.length()+1];for(int i=0;i<=a.length();i++)for(int j=0;j<=b.length();j++)d[i][j]=i==0?j:j==0?i:Math.min(Math.min(d[i-1][j],d[i][j-1])+1,d[i-1][j-1]+(a.charAt(i-1)==b.charAt(j-1)?0:1));return d[a.length()][b.length()];}
  public static void main(String[] a)throws Exception{ System.loadLibrary("opencv_java4120");
    TextReader r=new TextReader(Files.readAllBytes(Paths.get("assets/models/text_det.onnx")),Files.readAllBytes(Paths.get("assets/models/text_rec_korean.onnx")),new String(Files.readAllBytes(Paths.get("assets/models/text_korean.txt")),"UTF-8"));
    String book="느티나무이야기마을어귀에는오래된느티나무가한그루서있었다.여름이면사람들은그그늘에모여앉아부채를부치며이런저런이야기를나누었다.아이들은나무둘레를뛰어다니다가해가기울면저마다집으로돌아갔다.Page27-TheOldTree,1984";
    String[][] t={{"book",book},{"tilt",book},{"side",book},{"upside",book},{"two","두단으로된책왼쪽단의첫째줄입니다.둘째줄이이어집니다.셋째줄로끝납니다.오른쪽단은나중에읽어야합니다.마지막문장입니다."},{"med","감기약정제1회2정,1일3회식후30분에복용아세트아미노펜500mg유효기간2027.08.15"},{"long",new String(Files.readAllBytes(Paths.get("out/pages/long.txt")),"UTF-8")},{"blank",""}};
    for(String[] x:t){ Mat m=Imgcodecs.imread("out/pages/"+x[0]+".jpg"); long s=System.nanoTime(); TextReader.Page p=r.read(m); String g=String.join("",p.lines).replace(" ",""); int e=ed(g,x[1]); double er=e/(double)Math.max(1,x[1].length()); boolean ok=x[1].isEmpty()?g.isEmpty():er<.05; if(!ok)fail++;
      System.out.printf("%s %s 오류율 %.1f%% 신뢰 %.2f %dms%n",ok?"통과":"실패",x[0],er*100,p.confidence,(System.nanoTime()-s)/1000000); if(a.length>0||!ok||x[0].equals("two")||x[0].equals("med"))System.out.println("   "+TextReader.speech(p)); }
    { TextReader.Page p=r.read(Imgcodecs.imread("out/pages/blur.jpg")); boolean good=TextReader.speech(p).get(0).contains("믿고 읽을 수 없습니다"); if(!good)fail++; System.out.println((good?"통과 ":"실패 ")+"흐린 사진: "+p.lines.size()+"줄 읽음, "+p.dropped+"곳 뺌, 신뢰 "+p.confidence+" "+p.lines); }
    Object[][] y={{"네",1},{"응 열어줘",1},{"예",1},{"119",1},{"아니요",0},{"아니 잘못 말했어",0},{"취소",0},{"의자",-1},{"",-1}}; for(Object[] x:y) if(Command.yes((String)x[0])!=(Integer)x[1]){fail++;System.out.println("실패 대답: "+x[0]);}
    Object[][] c={{"책 읽어줘",1},{"여기 뭐라고 써있어",1},{"책상 있어?",0},{"그림 설명해줘",2},{"책에 있는 그림 설명해줘",2},{"앞쪽 상황 설명해줘",0},{"앞을 자세히 설명해줘",2},{"계속 읽어줘",3},{"그만 읽어",4},{"앞에 뭐 있어",0},{"지금 몇 시야",0},{"영어로 통역해줘",5},{"통역 시작",5},{"불이야!",7},{"연기가 나",7},{"119 불러줘",8},{"살려주세요",8},{"손전등 켜줘",9},{"불 꺼줘",10},{"책 찾아줘",0},{"그만 찾아",0},{"메뉴판 번역해줘",2},{"간판 일본어 번역해줘",2}};
    if(Command.language("일본어로 통역해 줘")!=1||Command.language("통역 시작")!=-1){fail++;System.out.println("실패 언어 고르기");}
    for(Object[] x:c){boolean ok=Command.of((String)x[0])==(Integer)x[1]; if(!ok)fail++; System.out.println((ok?"통과 ":"실패 ")+x[0]);} System.exit(fail);
  }}
