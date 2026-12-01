package com.travelassistant.client;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import org.junit.jupiter.api.Test;

/**
 * 控制台排版回归测试。
 *
 * <p>只测纯函数与纯文本降级，不依赖真实终端、不发起网络请求。
 * 中文双宽字符是 Windows 黑框下最容易错位的地方，这里用显示宽度逐项断言。
 */
class ConsoleUITest {

  @Test void copiedNoticeExpiresWithoutAnotherKeystroke() throws Exception {
    try(var ui=ConsoleUI.plain()) {
      var writer=ConsoleUI.class.getDeclaredField("clipboardWriter");writer.setAccessible(true);writer.set(ui,(java.util.function.Consumer<String>)value -> {});
      var notice=ConsoleUI.class.getDeclaredField("clipboardNotice");notice.setAccessible(true);
      ui.copyText("测试");assertTrue(notice.get(ui).toString().contains("已复制"));
      long deadline=System.nanoTime()+4_000_000_000L;
      while(System.nanoTime()<deadline && !notice.get(ui).toString().isEmpty())Thread.sleep(20);
      assertEquals("",notice.get(ui));
    }
  }

  @Test void mouseSelectionDuringStreamingDoesNotLoseTypedAheadInput() throws Exception {
    var copied=new java.util.concurrent.atomic.AtomicReference<String>();
    String events="\u001b[<0;1;2M\u001b[<32;5;2M\u001b[<0;5;2m保留输入";
    var output=new ByteArrayOutputStream();
    try(var terminal=new org.jline.terminal.impl.DumbTerminal("stream-select","xterm",new ByteArrayInputStream(events.getBytes(StandardCharsets.UTF_8)),output,StandardCharsets.UTF_8);var ui=ConsoleUI.plain()) {
      terminal.setSize(new org.jline.terminal.Size(80,24));
      for(var pair:java.util.Map.of("terminal",(Object)terminal,"fullscreen",true,"clipboardWriter",(java.util.function.Consumer<String>)copied::set).entrySet()) {
        var field=ConsoleUI.class.getDeclaredField(pair.getKey());field.setAccessible(true);field.set(ui,pair.getValue());
      }
      ui.println("甲乙丙丁戊己");ui.beginResponseInput();
      var field=ConsoleUI.class.getDeclaredField("queuedInput");field.setAccessible(true);var queued=(StringBuilder)field.get(ui);
      long deadline=System.nanoTime()+2_000_000_000L;
      while(System.nanoTime()<deadline) {synchronized(queued){if(queued.toString().contains("保留输入"))break;}Thread.sleep(5);}
      ui.endResponseInput();
      assertEquals("甲乙",copied.get());assertEquals("保留输入",queued.toString());
    }
  }

  @Test void selectionCopiesChineseAcrossSoftWrapWithoutDecorationOrExtraNewline() throws Exception {
    var copied=new java.util.concurrent.atomic.AtomicReference<String>();
    var output=new ByteArrayOutputStream();
    try(var terminal=new org.jline.terminal.impl.DumbTerminal("select","xterm",new ByteArrayInputStream(new byte[0]),output,StandardCharsets.UTF_8);var ui=ConsoleUI.plain()) {
      terminal.setSize(new org.jline.terminal.Size(20,24));
      for(var pair:java.util.Map.of("terminal",(Object)terminal,"fullscreen",true,"clipboardWriter",(java.util.function.Consumer<String>)copied::set).entrySet()) {
        var field=ConsoleUI.class.getDeclaredField(pair.getKey());field.setAccessible(true);field.set(ui,pair.getValue());
      }
      String message="甲乙丙丁戊己庚辛壬癸子丑寅卯";ui.println(message);
      var select=ConsoleUI.class.getDeclaredMethod("selectConversation",org.jline.terminal.MouseEvent.class);select.setAccessible(true);
      select.invoke(ui,new org.jline.terminal.MouseEvent(org.jline.terminal.MouseEvent.Type.Pressed,org.jline.terminal.MouseEvent.Button.Button1,java.util.EnumSet.noneOf(org.jline.terminal.MouseEvent.Modifier.class),0,1));
      select.invoke(ui,new org.jline.terminal.MouseEvent(org.jline.terminal.MouseEvent.Type.Released,org.jline.terminal.MouseEvent.Button.Button1,java.util.EnumSet.noneOf(org.jline.terminal.MouseEvent.Modifier.class),4,2));
      assertEquals(message.substring(0,11),copied.get());
    }
  }

  @Test void mouseWheelAfterPreviousCommandNeverRecallsInputHistory() throws Exception {
    var output=new ByteArrayOutputStream();
    var input=new ByteArrayInputStream("help\r未发送内容\u001b[<64;30;8M\r".getBytes(StandardCharsets.UTF_8));
    var tracking=new java.util.ArrayList<org.jline.terminal.Terminal.MouseTracking>();
    try(var terminal=new org.jline.terminal.impl.DumbTerminal("mouse-test","xterm",input,output,StandardCharsets.UTF_8) {
      @Override public boolean trackMouse(org.jline.terminal.Terminal.MouseTracking mode) { tracking.add(mode);return true; }
    }) {
      terminal.setSize(new org.jline.terminal.Size(80,24));
      var editor=org.jline.reader.LineReaderBuilder.builder().terminal(terminal).build();
      var scroll=new java.util.concurrent.atomic.AtomicInteger();
      ConsoleUI.configureConversationMouse(editor,scroll::addAndGet);
      assertEquals("help",editor.readLine("> "));
      assertEquals("未发送内容",editor.readLine("> "));
      assertEquals(3,scroll.get());
      assertEquals(2,tracking.stream().filter(t -> t==org.jline.terminal.Terminal.MouseTracking.Normal).count());
    }
  }

  @Test void wrapKeepsDatesTimesAndAmountsWholeWhenTheyFit() {
    for(String token:List.of("2026-12-12","08:30","171.0")) {
      var lines=ConsoleUI.wrap("较长前缀文字"+token,12);
      assertTrue(lines.stream().anyMatch(line -> line.contains(token)));
      assertTrue(lines.stream().allMatch(line -> ConsoleUI.displayWidth(line)<=12));
    }
    assertEquals("123456789012345",String.join("",ConsoleUI.wrap("123456789012345",4)));
  }

  @Test
  void maskedInputDoesNotLeakOrKeepItsPromptForTheNextCommand() throws Exception {
    String secret = "probe-only-123";
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (var terminal = new org.jline.terminal.impl.DumbTerminal("test", "dumb",
        new ByteArrayInputStream((secret + "\rhelp\r").getBytes(StandardCharsets.UTF_8)),
        output, StandardCharsets.UTF_8)) {
      var attributes = terminal.getAttributes();
      attributes.setLocalFlag(org.jline.terminal.Attributes.LocalFlag.ECHO, true);
      terminal.setAttributes(attributes);
      assertEquals(secret, ConsoleUI.readMasked(terminal, terminal.writer(), "密码: "));
      assertTrue(terminal.echo());
      var reader = org.jline.reader.LineReaderBuilder.builder().terminal(terminal).build();
      assertEquals("help", reader.readLine("admin > "));
      assertFalse(output.toString(StandardCharsets.UTF_8).contains(secret));
      assertEquals(1, output.toString(StandardCharsets.UTF_8).split("密码:", -1).length - 1);
      assertTrue(output.toString(StandardCharsets.UTF_8).contains("admin >"));
      assertFalse(reader.getHistory().iterator().next().line().contains(secret));
    }
  }

  @Test
  void maskedInputSupportsBackspaceAndRestoresTerminalAfterCancellation() throws Exception {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (var terminal = new org.jline.terminal.impl.DumbTerminal("test", "dumb",
        new ByteArrayInputStream("abc\177X\rhidden\003help\r".getBytes(StandardCharsets.UTF_8)),
        output, StandardCharsets.UTF_8)) {
      assertEquals("abX", ConsoleUI.readMasked(terminal, terminal.writer(), "密码: "));
      var before = terminal.getAttributes().getLocalFlags();
      org.junit.jupiter.api.Assertions.assertThrows(org.jline.reader.UserInterruptException.class,
          () -> ConsoleUI.readMasked(terminal, terminal.writer(), "密码: "));
      assertEquals(before, terminal.getAttributes().getLocalFlags());
      assertEquals("help", org.jline.reader.LineReaderBuilder.builder().terminal(terminal).build().readLine("未登录 > "));
      assertFalse(output.toString(StandardCharsets.UTF_8).contains("hidden"));
    }
  }

  @Test
  void maskedInputReturnsNullOnEndOfInputWithoutLeakingPartialPassword() throws Exception {
    ByteArrayOutputStream output = new ByteArrayOutputStream();
    try (var terminal = new org.jline.terminal.impl.DumbTerminal("test", "dumb",
        new ByteArrayInputStream("unfinished".getBytes(StandardCharsets.UTF_8)), output, StandardCharsets.UTF_8)) {
      org.junit.jupiter.api.Assertions.assertNull(ConsoleUI.readMasked(terminal, terminal.writer(), "密码: "));
      assertFalse(output.toString(StandardCharsets.UTF_8).contains("unfinished"));
    }
  }

  @Test
  void displayWidthHandlesAsciiCjkAndCombiningMarks() {
    assertEquals(0, ConsoleUI.displayWidth(null));
    assertEquals(0, ConsoleUI.displayWidth(""));
    assertEquals(3, ConsoleUI.displayWidth("abc"));
    assertEquals(4, ConsoleUI.displayWidth("杭州"));
    assertEquals(2, ConsoleUI.displayWidth("，"));
    assertEquals(12, ConsoleUI.displayWidth("杭州 West 湖"));
  }

  @Test
  void displayWidthHandlesEmojiAndControlCharacters() {
    assertEquals(2, ConsoleUI.displayWidth("😀"));
    assertEquals(0, ConsoleUI.displayWidth("\t"));
    assertEquals(0, ConsoleUI.displayWidth("\u001b"));
    // e + 组合锐音符：组合记号不占格。
    assertEquals(1, ConsoleUI.displayWidth("e\u0301"));
    assertEquals(5, ConsoleUI.displayWidth("A中😀"));
  }

  @Test
  void padRightUsesDisplayWidthNotLength() {
    assertEquals("杭州  ", ConsoleUI.padRight("杭州", 6));
    assertEquals(6, ConsoleUI.displayWidth(ConsoleUI.padRight("杭州", 6)));
    assertEquals("abcdef", ConsoleUI.padRight("abcdef", 3));
    assertEquals("   ", ConsoleUI.padRight(null, 3));
  }

  @Test
  void truncateKeepsResultWithinWidthLimit() {
    assertEquals("杭州", ConsoleUI.truncateToWidth("杭州", 8));
    assertEquals("", ConsoleUI.truncateToWidth("杭州", 0));
    String longText = "这是一个非常非常长的景点名称用来测试列宽上限与省略号";
    String cut = ConsoleUI.truncateToWidth(longText, 12);
    assertTrue(ConsoleUI.displayWidth(cut) <= 12);
    assertTrue(cut.endsWith("…"));
    assertTrue(ConsoleUI.displayWidth(cut) > 0);
    // 混合中英文时不能把中文从中间劈开。
    String mixed = ConsoleUI.truncateToWidth("西湖 West Lake 风景名胜区", 9);
    assertTrue(ConsoleUI.displayWidth(mixed) <= 9);
  }

  @Test
  void renderTableAlignsCjkColumns() {
    String table = ConsoleUI.renderTable(
        List.of("名称", "城市"),
        List.of(List.of("西湖", "杭州"), List.of("A", "B")));
    String[] lines = table.split("\n", -1);
    assertEquals(4, lines.length);
    // 两列各 4 格，列间 2 格，总宽 10。
    assertEquals(10, ConsoleUI.displayWidth(lines[0]));
    assertEquals(10, ConsoleUI.displayWidth(lines[1]));
    assertEquals(10, ConsoleUI.displayWidth(lines[2]));
    assertEquals(10, ConsoleUI.displayWidth(lines[3]));
    assertTrue(lines[1].matches("-+"));
    assertTrue(lines[2].contains("西湖"));
    assertTrue(lines[2].contains("杭州"));
    assertFalse(table.contains("\u001b"));
  }

  @Test
  void renderTableCapsOverlongCellsWithoutAnsi() {
    String longName = "这是一个非常非常长的景点名称用来测试列宽上限与省略号处理是否正确";
    String table = ConsoleUI.renderTable(
        List.of("名称", "城市"),
        List.of(List.of(longName, "杭州")));
    String[] lines = table.split("\n", -1);
    assertEquals(3, lines.length);
    assertTrue(ConsoleUI.displayWidth(lines[2]) <= 36 + 2 + 4);
    assertTrue(lines[2].contains("…"));
    assertFalse(table.contains("\u001b"));
  }

  @Test
  void renderTableHandlesEmptyInputAndShortRows() {
    assertEquals("", ConsoleUI.renderTable(List.of(), List.of()));
    String table = ConsoleUI.renderTable(
        List.of("A", "B", "C"), List.of(List.of("1")));
    String[] lines = table.split("\n", -1);
    assertEquals(3, lines.length);
    assertEquals(ConsoleUI.displayWidth(lines[0]), ConsoleUI.displayWidth(lines[2]));
  }

  @Test
  void clipboardImageIsEncodedAsBoundedJpegDataUrl() throws Exception {
    var image = new java.awt.image.BufferedImage(64, 48, java.awt.image.BufferedImage.TYPE_INT_ARGB);
    var graphics = image.createGraphics();
    try { graphics.setColor(java.awt.Color.BLUE); graphics.fillRect(0, 0, 64, 48); }
    finally { graphics.dispose(); }
    String dataUrl = ConsoleUI.encodeClipboardImage(image);
    assertTrue(dataUrl.startsWith("data:image/jpeg;base64,"));
    byte[] bytes = java.util.Base64.getDecoder().decode(dataUrl.substring(dataUrl.indexOf(',') + 1));
    assertTrue(bytes.length <= 2 * 1024 * 1024);
    var decoded = ImageIO.read(new ByteArrayInputStream(bytes));
    assertEquals(64, decoded.getWidth());
    assertEquals(48, decoded.getHeight());
  }

  @Test
  void plainUiNeverEmitsEscapeSequences() {
    PrintStream original = System.out;
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    try (PrintStream capture = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
      System.setOut(capture);
      try (ConsoleUI ui = ConsoleUI.plain()) {
        assertFalse(ui.isInteractive());
        assertFalse(ui.isColorEnabled());
        ui.println("== 景点详情 ==");
        ui.println("■ 已接受邀请");
        ui.println("  · 这是一条提示");
        ui.title("服务状态");
        ui.subheading("旅行攻略草案 · 逐日摘要");
        ui.paragraph("天气先说\n第二行");
        ui.kv("城市", "杭州");
        ui.table(List.of("名称"), List.of(List.of("西湖")));
      }
    } finally {
      System.setOut(original);
    }
    String output = buffer.toString(StandardCharsets.UTF_8);
    assertFalse(output.contains("\u001b"));
    assertTrue(output.contains("== 景点详情 =="));
    assertTrue(output.contains("■ 已接受邀请"));
    assertTrue(output.contains("▸ 旅行攻略草案"));
    assertTrue(output.contains("天气先说"));
    assertTrue(output.contains("  第二行"));
    assertTrue(output.contains("城市"));
    assertTrue(output.contains("杭州"));
  }

  @Test
  void styleLineOnlyWrapsSgrWhenColorEnabled() {
    assertEquals("\u001b[1;33m标题\u001b[0m", ConsoleUI.styleLine("标题", "\u001b[1;33m", true));
    assertEquals("标题", ConsoleUI.styleLine("标题", "\u001b[1;33m", false));
    assertEquals("标题", ConsoleUI.styleLine("标题", "", true));
    // ANSI 只在拼接后出现，宽度仍按纯文本计算，不会撑歪表格列。
    assertEquals(4, ConsoleUI.displayWidth(ConsoleUI.styleLine("标题", "\u001b[1;33m", true)));
  }

  @Test
  void interactiveFallsBackSafelyWithoutRealTerminal() {
    // 单测环境通常没有 tty：构造不应抛异常，且颜色必须关闭。
    assertDoesNotThrow(() -> {
      try (ConsoleUI ui = ConsoleUI.interactive("help", "exit")) {
        assertFalse(ui.isColorEnabled());
        // 不在此处调用 readLine：无 tty 时它可能阻塞等待输入。
      }
    });
  }

  @Test
  void printlnAndPrintStripServerInjectedEscapes() {
    PrintStream original = System.out;
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    try (PrintStream capture = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
      System.setOut(capture);
      try (ConsoleUI ui = ConsoleUI.plain()) {
        // 服务端文本里夹带 CSI 颜色、OSC 标题、清屏与光标归位——都必须被剥离。
        ui.println("\u001b[31m伪造成功\u001b[0m");
        ui.println("正常\u001b]0;PWNED\u0007文本");
        ui.print("\u001b[2J清屏\u001b[H");
        ui.println("第一行\r覆盖\u0007叮\u0000尾");
      }
    } finally {
      System.setOut(original);
    }
    String output = buffer.toString(StandardCharsets.UTF_8);
    // println 在 Windows 下自带 "\r\n" 行尾，先归一化再检查是否还有「行内注入的回车」。
    String normalized = output.replace("\r\n", "\n");
    assertFalse(output.contains("\u001b"), "服务端注入的 ESC 必须被剥离");
    assertFalse(normalized.contains("\r"), "回车会被用来覆盖行首伪造输出");
    assertFalse(output.contains("\u0007"), "BEL 必须被剥离");
    assertFalse(output.contains("\u0000"), "NUL 必须被剥离");
    assertFalse(output.contains("PWNED"), "OSC 标题载荷必须整段剥离");
    assertTrue(output.contains("伪造成功"));
    assertTrue(output.contains("正常"));
    assertTrue(output.contains("文本"));
    assertTrue(output.contains("清屏"));
    assertTrue(output.contains("第一行覆盖"));
  }

  @Test
  void sanitizeStripsEscapesAndControlsButKeepsPrintableText() {
    assertEquals("", ConsoleUI.sanitize(null));
    assertEquals("", ConsoleUI.sanitize(""));
    assertEquals("杭州 West 湖😀", ConsoleUI.sanitize("杭州 West 湖😀"));
    assertEquals("红正常", ConsoleUI.sanitize("\u001b[31m红\u001b[0m正常"));
    assertEquals("标题文本", ConsoleUI.sanitize("\u001b]0;PWNED\u0007标题文本"));
    assertEquals("清屏", ConsoleUI.sanitize("\u001b[2J清屏\u001b[H"));
    assertEquals("第一行覆盖", ConsoleUI.sanitize("第一行\r覆盖"));
    assertEquals("叮尾", ConsoleUI.sanitize("叮\u0007\u0000尾"));
    assertEquals("a\nb\tc", ConsoleUI.sanitize("a\nb\tc"));
    assertEquals("ab", ConsoleUI.sanitize("a\u007fb"));
    // 8-bit C1 控制字符（含 CSI/OSC 引导符）一律剥离，终端无法再解释成命令。
    String c1 = ConsoleUI.sanitize("\u009b31m\u009dx");
    assertFalse(c1.contains("\u009b"));
    assertFalse(c1.contains("\u009d"));
  }

  @Test
  void renderTableStripsInjectedAnsiFromCells() {
    String table = ConsoleUI.renderTable(
        List.of("名称", "城市"),
        List.of(List.of("\u001b[31m西湖\u001b[0m", "杭州\u001b]0;X\u0007")));
    assertFalse(table.contains("\u001b"));
    assertTrue(table.contains("西湖"));
    assertTrue(table.contains("杭州"));
    // 宽度按剥离后的文本计算：两列各 4 格 + 2 间隔 = 10，不被 ANSI 字节撑大。
    String[] lines = table.split("\n", -1);
    assertEquals(10, ConsoleUI.displayWidth(lines[0]));
    assertEquals(10, ConsoleUI.displayWidth(lines[2]));
  }

  @Test
  void styledMethodsKeepLegitColorButStripInjectedAnsi() throws Exception {
    // 单测无 tty，color 恒为 false；用反射强制开启着色，验证 paint 的合法 ANSI
    // 不会被 sanitize 抹掉，而服务端注入的转义仍被剥离。
    ConsoleUI ui = ConsoleUI.plain();
    Field colorField = ConsoleUI.class.getDeclaredField("color");
    colorField.setAccessible(true);
    colorField.setBoolean(ui, true);
    PrintStream original = System.out;
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    try (PrintStream capture = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
      System.setOut(capture);
      ui.success("\u001b[31m红\u001b[0m\u001b]0;PWNED\u0007正常");
    } finally {
      System.setOut(original);
    }
    String output = buffer.toString(StandardCharsets.UTF_8);
    assertTrue(output.contains("\u001b["), "paint 生成的合法着色必须保留");
    assertFalse(output.contains("\u001b[31m"), "服务端注入的红色必须被剥离");
    assertFalse(output.contains("PWNED"), "服务端注入的 OSC 标题必须被剥离");
    assertTrue(output.contains("正常"));
    assertTrue(output.contains("红"));
    ui.close();
  }
}
