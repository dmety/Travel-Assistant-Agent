package com.travelassistant.client;

import java.awt.image.BufferedImage;

/** Small deterministic 256-colour Sixel encoder; no files or third-party image programs. */
final class SixelImage {
  private SixelImage() {}
  static String encode(BufferedImage source, int maxWidth, int maxHeight) {
    double ratio=Math.min(1,Math.min(maxWidth/(double)source.getWidth(),maxHeight/(double)source.getHeight()));
    int w=Math.max(1,(int)(source.getWidth()*ratio)), h=Math.max(1,(int)(source.getHeight()*ratio));
    BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
    var g=image.createGraphics(); g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);g.drawImage(source,0,0,w,h,null); g.dispose();
    int[][] palette=new int[256][3];
    for(int c=0;c<216;c++)palette[c]=new int[]{c/36*51,c/6%6*51,c%6*51};
    for(int c=216;c<256;c++) { int gray=(int)Math.round((c-216)*255.0/39);palette[c]=new int[]{gray,gray,gray}; }
    int[] lookup=new int[32768];java.util.Arrays.fill(lookup,-1);
    int[][] pixels=new int[h][w];
    for(int y=0;y<h;y++)for(int x=0;x<w;x++) {
      int rgb=image.getRGB(x,y),r=(rgb>>16)&255,green=(rgb>>8)&255,b=rgb&255;
      int key=(r>>3)*1024+(green>>3)*32+(b>>3);
      if(lookup[key]<0) {
        int best=0,distance=Integer.MAX_VALUE;
        for(int c=0;c<256;c++) {
          int dr=r-palette[c][0],dg=green-palette[c][1],db=b-palette[c][2];
          int d=dr*dr+dg*dg+db*db;
          if(d<distance) { distance=d;best=c; }
        }
        lookup[key]=best;
      }
      pixels[y][x]=lookup[key];
    }
    StringBuilder out=new StringBuilder("\u001bP0;1;0q\"1;1;"+w+";"+h);
    for(int c=0;c<256;c++)out.append('#').append(c).append(";2;").append(Math.round(palette[c][0]*100f/255)).append(';').append(Math.round(palette[c][1]*100f/255)).append(';').append(Math.round(palette[c][2]*100f/255));
    for(int y=0;y<h;y+=6) {
      boolean[] used=new boolean[256];
      for(int dy=0;dy<6 && y+dy<h;dy++)for(int x=0;x<w;x++)used[pixels[y+dy][x]]=true;
      for(int c=0;c<256;c++)if(used[c]) {
        out.append('#').append(c);
        int previous=-1,count=0;
        for(int x=0;x<w;x++) {
          int bits=0;
          for(int dy=0;dy<6 && y+dy<h;dy++)if(pixels[y+dy][x]==c)bits|=1<<dy;
          int ch=63+bits;
          if(ch==previous)count++;else { run(out,previous,count); previous=ch;count=1; }
        }
        run(out,previous,count);out.append('$');
      }
      out.append('-');
    }
    return out.append("\u001b\\").toString();
  }
  private static void run(StringBuilder out,int ch,int count) {
    if(count>3)out.append('!').append(count).append((char)ch);
    else for(int i=0;i<count;i++)out.append((char)ch);
  }
}
