package com.travelassistant.client;
import static org.junit.jupiter.api.Assertions.*;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;
class SixelImageTest {
  @Test void encodesBoundedImageWithValidFramingAndRunLengths() {
    var image=new BufferedImage(20,12,BufferedImage.TYPE_INT_RGB);
    String encoded=SixelImage.encode(image,10,6);
    assertTrue(encoded.startsWith("\u001bP0;1;0q\"1;1;10;6"));
    assertTrue(encoded.endsWith("\u001b\\"));
    assertTrue(encoded.contains("!10~"));
  }
  @Test void lightGrayMapLabelsAreNotQuantizedToWhite() {
    var image=new BufferedImage(1,1,BufferedImage.TYPE_INT_RGB);
    image.setRGB(0,0,0xDCDCDC);
    String encoded=SixelImage.encode(image,1,1);
    assertTrue(encoded.contains("#250@$"),"浅灰应保留灰度，不能漂白成背景白色");
    assertFalse(encoded.contains("#215@$"));
  }
  @Test void multilineChineseInputKeepsEveryCharacterAndEmptyLines() {
    String input="用户 > 首末日只休息\n\n故宫安排第二天，预算6000元😀";
    var lines=ConsoleUI.wrap(input,16);
    assertTrue(lines.contains(""));
    assertEquals(input.replace("\n",""),String.join("",lines));
    assertTrue(lines.stream().allMatch(l -> ConsoleUI.displayWidth(l)<=16));
  }
  @Test void viewerAcceptsApplicationAndModifiedArrowSequences() throws Exception {
    var bytes=new java.io.ByteArrayInputStream("\u001bOA\u001bOB\u001bOC\u001bOD\u001b[1;5A+-nprq".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    try(var terminal=new org.jline.terminal.impl.DumbTerminal("keys","xterm",bytes,new java.io.ByteArrayOutputStream(),java.nio.charset.StandardCharsets.UTF_8)) {
      for(String key:new String[]{"\u001b[A","\u001b[B","\u001b[C","\u001b[D","\u001b[A","+","-","n","p","r","q"})assertEquals(key,ConsoleUI.readViewerKey(terminal));
    }
  }
  @Test void userCanExitWhileMapProviderIsBlocked() throws Exception {
    var output=new java.io.ByteArrayOutputStream();
    var input=new java.io.ByteArrayInputStream("\u001b[?62;4c\u001b[6;20;10tq".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    try(var terminal=new org.jline.terminal.impl.DumbTerminal("cancel","xterm",input,output,java.nio.charset.StandardCharsets.UTF_8);var ui=ConsoleUI.plain()) {
      terminal.setSize(new org.jline.terminal.Size(80,30));
      var term=ConsoleUI.class.getDeclaredField("terminal");term.setAccessible(true);term.set(ui,terminal);
      var full=ConsoleUI.class.getDeclaredField("fullscreen");full.setAccessible(true);full.set(ui,true);
      assertTimeoutPreemptively(java.time.Duration.ofSeconds(2),()->ui.viewMap(action->{Thread.sleep(30_000);throw new IllegalStateException("timeout");}));
      assertTrue(output.toString(java.nio.charset.StandardCharsets.UTF_8).contains("Enter 发送"));
    }
  }
  @Test void imageViewerProbesSixelAndRestoresTextAfterExit() throws Exception {
    var output=new java.io.ByteArrayOutputStream();
    var input=new java.io.PipedInputStream();
    var keys=new java.io.PipedOutputStream(input);
    keys.write("\u001b[?62;4c\u001b[6;20;10t".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    var actions=new java.util.concurrent.CopyOnWriteArrayList<String>();
    var waiting=new Thread(() -> {
      try {
        String[] steps={"x+","-","\u001bOA","n","p","r","q"};
        for(int i=0;i<steps.length;i++) {
          long deadline=System.nanoTime()+3_000_000_000L;
          while(System.nanoTime()<deadline && output.toString(java.nio.charset.StandardCharsets.UTF_8).split("q 返回",-1).length-1<i+1)Thread.sleep(5);
          keys.write(steps[i].getBytes(java.nio.charset.StandardCharsets.UTF_8));keys.flush();
        }
      }catch(Exception e){throw new RuntimeException(e);}
    });waiting.setDaemon(true);waiting.start();
    try(var terminal=new org.jline.terminal.impl.DumbTerminal("image-test","xterm",input,output,java.nio.charset.StandardCharsets.UTF_8);
        var ui=ConsoleUI.plain()) {
      terminal.setSize(new org.jline.terminal.Size(80,30));
      var term=ConsoleUI.class.getDeclaredField("terminal");term.setAccessible(true);term.set(ui,terminal);
      var full=ConsoleUI.class.getDeclaredField("fullscreen");full.setAccessible(true);full.set(ui,true);
      ui.viewMap(action->{actions.add(action);return new ConsoleUI.MapFrame(new BufferedImage(20,12,BufferedImage.TYPE_INT_RGB),"测试地图","顺序示意");});
      String rendered=output.toString(java.nio.charset.StandardCharsets.UTF_8);
      assertTrue(rendered.contains("\u001b[c"));assertTrue(rendered.contains("\u001bP0;1;0q"));
      assertTrue(rendered.contains("顺序示意"));assertTrue(rendered.contains("Enter 发送"));
      assertEquals(java.util.List.of("initial","+","-","\u001b[A","n","p","r"),actions);
    }
  }
}
