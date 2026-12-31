package com.yuklive.app.video.ndi;
import java.nio.ByteBuffer;
public class Ndi {
  static native String load(); static native String version();
  static native long openSender(byte[] n); static native void closeSender(long h); static native int viewers(long h); static native int tally(long h);
  static native void sendVideo(long h, ByteBuffer y, ByteBuffer u, ByteBuffer v, int ys, int uvs, int uvp, int w, int hh, int fps, boolean up);
  static native void sendAudio(long h, short[] pcm, int n, int ch, int rate);
  static native long openReceiver(byte[] n, byte[] url, boolean low); static native void closeReceiver(long h);
  static native int next(long h, int t, int[] info); static native int samples(long h, short[] out); static native int pixel(long h, int x, int y);
  static void run(String label, int mode, boolean flip) throws Exception {
    final int W=1280,H=720, ys=W+64, uvs=mode==2?W/2+32:W+64, step=mode==2?1:2;
    ByteBuffer y=ByteBuffer.allocateDirect(ys*H), uv=ByteBuffer.allocateDirect(uvs*H/2+16), uv2=ByteBuffer.allocateDirect(uvs*H/2+16);
    // kiri atas merah, sisanya biru (BT.709 terbatas): merah Y63 U102 V240; biru Y32 U240 V118
    for(int r=0;r<H;r++) for(int c=0;c<W;c++) y.put(r*ys+c,(byte)(r<H/2&&c<W/2?63:32));
    final ByteBuffer u,v;
    if(mode==0){ u=uv; uv.position(1); v=uv.slice(); uv.position(0);} else if(mode==1){ v=uv; uv.position(1); u=uv.slice(); uv.position(0);} else {u=uv; v=uv2;}
    for(int r=0;r<H/2;r++) for(int c=0;c<W/2;c++){ boolean red=r<H/4&&c<W/4; u.put(r*uvs+c*step,(byte)(red?102:240)); v.put(r*uvs+c*step,(byte)(red?240:118)); }
    long s=openSender("Kamera Uji".getBytes("UTF-8")); if(s==0) throw new Error("sender 0");
    Thread.sleep(500);
    long rx=openReceiver(null,"127.0.0.1:5961".getBytes(),false);
    final boolean[] go={true}; short[] pcm=new short[2048]; for(int i=0;i<1024;i++){pcm[2*i]=(short)16384;pcm[2*i+1]=(short)-8192;}
    Thread t=new Thread(()->{ while(go[0]){ sendVideo(s,y,u,v,ys,uvs,step,W,H,30,flip); sendAudio(s,pcm,1024,2,48000); try{Thread.sleep(21);}catch(Exception e){} } }); t.start();
    int[] info=new int[4]; int vid=0,aud=0,maxV=0,px=0,px2=0; int[] vi=null,ai=null; short[] got=new short[9600];
    long end=System.currentTimeMillis()+6000;
    while(System.currentTimeMillis()<end){ int k=next(rx,200,info); if(k==1){vid++;vi=info.clone();px=pixel(rx,W/4,H/4);px2=pixel(rx,3*W/4,3*H/4);} if(k==2){aud++;ai=info.clone();samples(rx,got);} maxV=Math.max(maxV,viewers(s)); }
    go[0]=false; t.join(); System.out.printf("%s: video=%d %s px=%06x px2=%06x audio=%d %s L=%d R=%d viewers=%d tally=%d%n",label,vid,java.util.Arrays.toString(vi),px,px2,aud,java.util.Arrays.toString(ai),got[10],got[11],maxV,tally(s));
    closeReceiver(rx); closeSender(s); Thread.sleep(500);
    int a=flip?px2:px, b=flip?px:px2; if(vid<60||aud<60||maxV!=1||(a>>16)<200||(a&255)>60||(b&255)<200||(b>>16)>60||Math.abs(got[10]-16384)>200||Math.abs(got[11]+8192)>200) throw new Error("SALAH "+label);
  }
  public static void main(String[] a) throws Exception { System.load(a[0]); System.out.println("load: "+load()+" "+version());
    run("NV12",0,false); run("NV21",1,false); run("I420",2,false); run("NV12 terbalik",0,true); run("I420 terbalik",2,true); System.out.println("NDI BENAR"); System.exit(0); }
}
