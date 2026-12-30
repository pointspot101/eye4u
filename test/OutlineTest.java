import java.nio.file.*; import java.util.*; import org.opencv.core.*; import org.opencv.imgcodecs.Imgcodecs; import org.opencv.imgproc.Imgproc; import kr.eye4u.engine.*;
/** 윤곽이 물체에 맞는지, 물체를 따라가는지, 안내를 얼마나 늦추는지 본다 */
public class OutlineTest { static int fail=0; static void ok(boolean c,String m){System.out.println((c?"통과 ":"실패 ")+m);if(!c)fail++;}
  static MatOfPoint poly(float[] p,Det b){ Point[] q=new Point[p.length/2]; for(int i=0;i<q.length;i++) q[i]=new Point(b.x1+p[2*i]*b.w(),b.y1+p[2*i+1]*b.h()); return new MatOfPoint(q); }
  static Mat mask(float[][] s,Det b,Size z){ Mat m=Mat.zeros(z,CvType.CV_8U); List<MatOfPoint> l=new ArrayList<>(); for(float[] p:s) l.add(poly(p,b)); Imgproc.fillPoly(m,l,new Scalar(255)); return m; }
  static double iou(Mat a,Mat b){ Mat i=new Mat(),u=new Mat(); Core.bitwise_and(a,b,i); Core.bitwise_or(a,b,u); return Core.countNonZero(i)/(double)Core.countNonZero(u); }
  static long mid(List<Long> l){ Collections.sort(l); return l.get(l.size()/2)/1000000; }
  public static void main(String[] z)throws Exception{ System.loadLibrary("opencv_java4120"); Core.setNumThreads(2);
    final Detector d=new Detector(Files.readAllBytes(Paths.get("assets/models/yolox_tiny.onnx"))); final Outliner o=new Outliner(Files.readAllBytes(Paths.get("assets/models/outline.onnx"))); Mat first=null; int n=0,got=0;
    for(String f:new String[]{"t_bus.jpg","t_dog.jpg"}){ Mat m=Imgcodecs.imread("../dl/"+f),s=new Mat(); double k=640.0/Math.max(m.cols(),m.rows()); Imgproc.resize(m,s,new Size(),k,k,Imgproc.INTER_AREA); if(first==null)first=s;
      Guide g=new Guide(); Guide.Result r=null; for(int i=0;i<3;i++) r=g.step(d.detect(s),1000+i*120,s.cols(),s.rows(),500);
      List<Det> at=new ArrayList<>(); for(Guide.Track t:r.tracks) at.add(t.box); long t0=System.nanoTime(); List<float[][]> q=o.trace(s,at); System.out.println(f+" "+(System.nanoTime()-t0)/1000000+"ms, 물체 "+at.size());
      Mat v=s.clone(); for(int i=0;i<at.size();i++){ n++; Guide.Track t=r.tracks.get(i); t.shape(q.get(i),at.get(i),5000); float[][] sh=t.shape(5100); if(sh==null){System.out.println("  윤곽 없음 "+t.info.ko);continue;} got++; int pts=0; for(float[] p:sh)pts+=p.length/2; Mat mk=mask(sh,t.box,s.size()); System.out.printf("  %s 조각 %d 점 %d 상자 대비 %.0f%%%n",t.info.ko,sh.length,pts,100.0*Core.countNonZero(mk)/(t.box.w()*t.box.h()));
        Scalar c=t.inPath?new Scalar(74,213,255):new Scalar(255,214,127); Mat fill=v.clone(); fill.setTo(c,mk); Core.addWeighted(fill,.2,v,.8,0,v); for(float[] p:sh){ List<MatOfPoint> l=Arrays.asList(poly(p,t.box)); Imgproc.polylines(v,l,true,new Scalar(20,20,20),7,Imgproc.LINE_AA); Imgproc.polylines(v,l,true,c,4,Imgproc.LINE_AA);} ok(t.shape(7000)==null,"오래된 윤곽은 버림"); }
      Imgcodecs.imwrite("out/outline_"+f.replace(".jpg",".png"),v);
      // 화면이 움직여도 윤곽이 물체를 따라가는가: 옮긴 영상에서 새로 딴 것과 비교
      Mat a=new Mat(2,3,CvType.CV_64F),mv=new Mat(); a.put(0,0,1.08,0,14,0,1.08,-20); Imgproc.warpAffine(s,mv,a,s.size(),Imgproc.INTER_LINEAR,Core.BORDER_REPLICATE); List<Det> now=d.detect(mv); List<float[][]> fresh=o.trace(mv,now);
      for(int i=0;i<at.size();i++) if(q.get(i)!=null){ Det b=at.get(i),w=new Det(b.cls,1,b.x1*1.08f+14,b.y1*1.08f-20,b.x2*1.08f+14,b.y2*1.08f-20); for(int j=0;j<now.size();j++) if(now.get(j).cls==b.cls&&now.get(j).iou(w)>.7&&fresh.get(j)!=null){ double e=iou(mask(q.get(i),now.get(j),s.size()),mask(fresh.get(j),now.get(j),s.size())); ok(e>.7,String.format("움직인 뒤에도 맞음 %s %.0f%%",Labels.of(b.cls).ko,e*100)); break; } }
    }
    ok(got>=n-1,"윤곽을 딴 물체 "+got+"/"+n);
    ok(o.trace(first,Arrays.asList(new Det(56,.8f,200,20,300,120))).get(0)==null,"없는 물체는 윤곽을 지어내지 않음"); ok(o.trace(first,Arrays.asList(new Det(0,.8f,-3,-3,1,1))).size()==1,"화면 끝의 작은 상자");
    Mat wide=new Mat(); Core.rotate(first,wide,Core.ROTATE_90_CLOCKWISE); ok(o.trace(wide,d.detect(wide)).size()==d.detect(wide).size(),"가로 영상");
    // 앱처럼 나란히 돌릴 때 안내용 인식이 얼마나 늦어지는가
    final Mat s=first; final List<Det> at=d.detect(s); List<Long> alone=new ArrayList<>(),both=new ArrayList<>(); for(int i=0;i<15;i++){ long t=System.nanoTime(); d.detect(s); alone.add(System.nanoTime()-t); }
    final boolean[] run={true}; final int[] cnt={0}; Thread th=new Thread(){ public void run(){ while(run[0]){ long t=System.nanoTime(); o.trace(s.clone(),at); cnt[0]++; try{Thread.sleep((System.nanoTime()-t)/1000000);}catch(InterruptedException e){} } } }; th.start(); long t1=System.nanoTime(); for(int i=0;i<30;i++){ long t=System.nanoTime(); d.detect(s); both.add(System.nanoTime()-t); } double sec=(System.nanoTime()-t1)/1e9; run[0]=false; th.join();
    System.out.printf("안내용 인식 단독 %dms → 윤곽과 함께 %dms, 윤곽 초당 %.1f번%n",mid(alone),mid(both),cnt[0]/sec); System.exit(fail); }}
