package com.travelassistant.client;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.jline.reader.Candidate;
import org.jline.reader.LineReader;
import org.jline.reader.ParsedLine;
import org.jline.reader.Reference;
import org.jline.reader.UserInterruptException;
import org.jline.reader.impl.DefaultParser;
import org.jline.reader.impl.history.DefaultHistory;
import org.jline.keymap.KeyMap;
import org.jline.terminal.Terminal;
import org.jline.terminal.Attributes;
import org.jline.terminal.TerminalBuilder;
import org.jline.utils.AttributedStringBuilder;
import org.jline.utils.AttributedStyle;

/**
 * 控制台渲染与输入。
 *
 * <p>只负责表现层，不发起任何网络请求。设计上有三条硬约束：
 * <ul>
 *   <li>所有排版按<strong>显示宽度</strong>计算，中文、全角标点与 emoji 占 2 格，
 *       组合字符占 0 格；不能用 {@code String.length()} 或简单的 {@code >127} 判断；</li>
 *   <li>非交互环境（管道、IDE、无 tty、{@code NO_COLOR}）一律输出纯文本，
 *       保证 {@code export} 等命令重定向到文件时不夹带 ANSI 转义序列；</li>
 *   <li>渲染逻辑全部是静态纯函数，可脱离终端做单元测试。</li>
 * </ul>
 */
public final class ConsoleUI implements AutoCloseable {

  /** 单列上限，防止长简介或长地址把表格撑出终端。 */
  private static final int MAX_COLUMN_WIDTH = 36;
  private static final int LABEL_WIDTH = 10;
  private static final String GAP = "  ";

  private final Terminal terminal;
  private final LineReader reader;
  private final java.io.Console nativeConsole;
  private final PrintWriter output;
  private final boolean color;
  private final List<String> suggestions = new ArrayList<>();
  private final List<String> transcript = new ArrayList<>();
  private final StringBuilder partialLine = new StringBuilder();
  private final List<String> pendingImages = new ArrayList<>();
  private boolean fullscreen;
  private boolean expandedInput;
  private int scrollOffset;
  private int scrollLineCount;
  private int frozenEnd = -1;
  private int inputRows = 1;
  private volatile boolean responseInputRunning;
  private Thread responseInputThread;
  private Attributes responseInputAttributes;
  private final StringBuilder queuedInput=new StringBuilder();
  private boolean selecting;
  private int selectionAnchor=-1,selectionEnd=-1;
  private String selectionSnapshot;
  private List<String> visibleText=List.of();
  private List<Integer> visibleOffsets=List.of();
  private volatile boolean modalView;
  private volatile String clipboardNotice="";
  private volatile long clipboardNoticeVersion;
  private String clipboardInput="";
  private final java.util.concurrent.ScheduledExecutorService noticeTimer=java.util.concurrent.Executors.newSingleThreadScheduledExecutor(task -> {Thread thread=new Thread(task,"cli-copy-notice");thread.setDaemon(true);return thread;});
  private java.util.function.Consumer<String> clipboardWriter=value -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(value),null);
  private String inputPrompt = "";
  private List<String> commandMenu = List.of();
  private int commandChoice;
  private String commandPrefix = "";
  private String serviceLabel = "服务连接中";
  private String userLabel = "未登录";
  private long lastRenderNanos;
  private volatile String activityLabel;
  private volatile boolean activityRunning;
  private volatile int activityFrame;
  private Thread activityThread;

  private ConsoleUI(boolean interactive, Collection<String> initialSuggestions) {
    suggestions.addAll(initialSuggestions);
    Terminal builtTerminal = null;
    LineReader builtReader = null;
    if (interactive) {
      try {
        builtTerminal = TerminalBuilder.builder().system(true)
            .encoding(StandardCharsets.UTF_8).build();
        if (!builtTerminal.getType().startsWith("dumb")) {
          var editor = new org.jline.reader.impl.LineReaderImpl(builtTerminal) {
            @Override protected void redisplay(boolean flush) {
              if (!commandMenu.isEmpty() && !getBuffer().toString().equals(commandPrefix)) {
                commandMenu=List.of(); renderScreen(); display.reset();
              }
              if (fullscreen) {
                if(!clipboardNotice.isBlank() && !getBuffer().toString().equals(clipboardInput))clearClipboardNotice();
                if(terminal.getCurrentMouseTracking()!=Terminal.MouseTracking.Button)terminal.trackMouse(Terminal.MouseTracking.Button);
                renderScreen();
              } else super.redisplay(flush);
            }
          };
          editor.setParser(new DefaultParser());
          editor.setCompleter(this::complete);
          editor.setHistory(new DefaultHistory());
          editor.setOpt(LineReader.Option.AUTO_MENU);
          builtReader = editor;
        }
        if (builtReader != null) {
          LineReader configuredReader = builtReader;
          builtReader.getWidgets().put("travel-copy-selection", () -> {copySelection();return true;});
          builtReader.getKeyMaps().get(LineReader.MAIN).bind(new Reference("travel-copy-selection"),KeyMap.alt('c'));

          builtReader.getWidgets().put("travel-newline", () -> { configuredReader.getBuffer().write("\n"); return true; });
          builtReader.getKeyMaps().get(LineReader.MAIN).bind(new Reference("travel-newline"), KeyMap.alt('\r'));
          builtReader.getWidgets().put("travel-expand", () -> { expandedInput=!expandedInput; return true; });
          builtReader.getKeyMaps().get(LineReader.MAIN).bind(new Reference("travel-expand"), KeyMap.alt('e'));
          builtReader.getWidgets().put("travel-latest", () -> { scrollOffset=0; frozenEnd=-1; return true; });
          builtReader.getKeyMaps().get(LineReader.MAIN).bind(new Reference("travel-latest"), KeyMap.alt('l'));
          configureConversationMouse(builtReader,this::scrollConversation,this::selectConversation);
          builtReader.getWidgets().put("travel-command-menu", this::commandMenu);
          builtReader.getKeyMaps().get(LineReader.MAIN).bind(new Reference("travel-command-menu"), "\t");
          builtReader.getWidgets().put("travel-accept", () -> {
            if (!commandMenu.isEmpty()) {
              configuredReader.getBuffer().clear(); configuredReader.getBuffer().write(commandMenu.get(commandChoice));
              commandMenu = List.of(); renderScreen(); configuredReader.callWidget(LineReader.REDRAW_LINE);
              return true;
            }
            expandedInput=false; scrollOffset=0; frozenEnd=-1; configuredReader.callWidget(LineReader.ACCEPT_LINE); return true;
          });
          builtReader.getKeyMaps().get(LineReader.MAIN).bind(new Reference("travel-accept"), "\r", "\n");
          builtReader.getWidgets().put("travel-cancel-menu", () -> {
            commandMenu=List.of();clearClipboardNotice();selecting=false;selectionSnapshot=null;selectionAnchor=selectionEnd=-1; renderScreen(); configuredReader.callWidget(LineReader.REDRAW_LINE); return true;
          });
          builtReader.getKeyMaps().get(LineReader.MAIN).bind(new Reference("travel-cancel-menu"), "\u0007");
          builtReader.getKeyMaps().get(LineReader.MAIN).bind(
              new Reference(LineReader.HISTORY_INCREMENTAL_SEARCH_BACKWARD), "\u0012");
          builtReader.getWidgets().put("travel-paste-image", () -> pasteClipboardImageIntoPrompt());
          builtReader.getKeyMaps().get(LineReader.MAIN).bind(
              new Reference("travel-paste-image"), KeyMap.alt('v'));
        }
      } catch (IOException | RuntimeException e) {
        // 没有真实终端时退回纯文本，不因为终端能力探测失败而让整个客户端不可用。
        builtTerminal = null;
        builtReader = null;
      }
    }
    this.terminal = builtTerminal;
    this.reader = builtReader;
    // A dumb terminal cannot disable OS echo. Use one native console reader for
    // commands AND passwords; mixing it with JLine's input thread loses input.
    this.nativeConsole = interactive && builtReader == null ? System.console() : null;
    this.output = nativeConsole != null ? nativeConsole.writer() : builtTerminal == null
        ? new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true)
        : builtTerminal.writer();
    boolean envDisabled = Boolean.getBoolean("travel.cli.noColor") || "never".equals(System.getProperty("travel.cli.color"))
        || System.getenv("NO_COLOR") != null && !"always".equals(System.getProperty("travel.cli.color"));
    this.color = builtTerminal != null
        && !"dumb".equalsIgnoreCase(builtTerminal.getType())
        && !envDisabled;
  }

  /** 交互式终端：启用颜色、历史与 Tab 补全。 */
  public static ConsoleUI interactive(String... initialSuggestions) {
    return new ConsoleUI(true, List.of(initialSuggestions));
  }

  /** 一次性命令与脚本用法：纯文本输出，绝不写 ANSI。 */
  public static ConsoleUI plain() {
    return new ConsoleUI(false, List.of());
  }

  public boolean isInteractive() {
    return reader != null || nativeConsole != null;
  }

  public boolean isColorEnabled() {
    return color;
  }

  public boolean supportsLineEditing() {
    return reader != null;
  }

  /** 更新 Tab 补全候选（例如查到景点后可把城市名加进来）。 */
  public void setSuggestions(Collection<String> values) {
    suggestions.clear();
    if (values != null) {
      suggestions.addAll(values);
    }
  }

  private void complete(LineReader lineReader, ParsedLine line, List<Candidate> candidates) {
    String word = line.word() == null ? "" : line.word();
    java.util.Set<String> emitted = new java.util.LinkedHashSet<>();
    for (String value : suggestions) {
      String match = word.startsWith("/") ? "/" + value.replaceFirst("^/", "") : value;
      if (!match.isEmpty() && match.startsWith(word) && !match.equals(word) && emitted.add(match)) {
        candidates.add(new Candidate(match, match, null, null, null, null, true));
      }
    }
  }

  /** 读取一行（支持行编辑、上下键历史、Tab 补全）。无终端时返回 null。 */
  public String readLine(String prompt) {
    String safePrompt = sanitize(prompt);
    inputPrompt=safePrompt;
    if (fullscreen) renderScreen();
    if(reader!=null) { synchronized(queuedInput) { if(!queuedInput.isEmpty()) {reader.runMacro(queuedInput.toString());queuedInput.setLength(0);} } }
    return nativeConsole != null ? nativeConsole.readLine("%s", safePrompt)
        : reader == null ? null : reader.readLine(safePrompt);
  }

  /** Enter an alternate-screen transcript for a fixed footer and line-editor prompt. */
  public boolean enterFullscreen() {
    if (terminal == null || reader == null || "dumb".equalsIgnoreCase(terminal.getType())) return false;
    try {
      fullscreen = terminal.puts(org.jline.utils.InfoCmp.Capability.enter_ca_mode);
      if (!fullscreen) return false;
      terminal.trackMouse(Terminal.MouseTracking.Normal);
      terminal.writer().flush();
      renderScreen();
      return true;
    } catch (RuntimeException ignored) {
      fullscreen = false;
      return false;
    }
  }

  public boolean isFullscreen() { return fullscreen; }

  public void setServiceLabel(String value) {
    serviceLabel = sanitize(value);
    if (fullscreen) renderScreen();
  }

  public void setUserLabel(String value) {
    selectionSnapshot=null;selectionAnchor=selectionEnd=-1;selecting=false;
    userLabel = value == null || value.isBlank() ? "未登录" : sanitize(value);
    if (fullscreen) renderScreen();
  }

  /** 将用户刚提交的内容留在对话记录中，避免清屏布局隐藏输入回显。 */
  public void userMessage(String value) {
    append("你 > " + sanitize(value), true);
  }

  /** 在等待远端响应期间显示轻量旋转指示。 */
  public synchronized void startActivity(String label) {
    stopActivity();
    activityLabel = sanitize(label);
    activityRunning = true;
    activityThread = new Thread(() -> {
      while (activityRunning) {
        activityFrame = (activityFrame + 1) % 4;
        renderActivityFooter();
        try {
          Thread.sleep(140);
        } catch (InterruptedException ignored) {
          Thread.currentThread().interrupt();
          break;
        }
      }
    }, "travel-cli-animation");
    activityThread.setDaemon(true);
    activityThread.start();
    renderActivityFooter();
  }

  public synchronized void stopActivity() {
    activityRunning = false;
    activityLabel = null;
    if (activityThread != null) activityThread.interrupt();
    activityThread = null;
    renderActivityFooter();
  }

  private boolean commandMenu() {
    String prefix = reader.getBuffer().toString();
    if (!prefix.startsWith("/") || prefix.contains(" ")) {
      reader.callWidget(LineReader.COMPLETE_WORD); return true;
    }
    if (commandMenu.isEmpty()) {
      commandPrefix = prefix;
      commandMenu = suggestions.stream().map(s -> "/" + s.replaceFirst("^/", ""))
          .distinct().filter(s -> s.startsWith(prefix)).sorted().toList();
      commandChoice = 0;
    } else commandChoice = (commandChoice + 1) % commandMenu.size();
    if (commandMenu.isEmpty()) return true;
    int width = Math.max(20, terminal.getWidth()) - 1;
    int rows = Math.min(6, Math.max(1, terminal.getHeight() - 4));
    int start = Math.max(0, commandChoice - rows + 1);
    var writer = terminal.writer(); writer.print("\u001b7");
    for (int n=0;n<rows;n++) {
      int i=start+n;
      String label=i<commandMenu.size()?(i==commandChoice?" > ":"   ")+commandMenu.get(i):"";
      writer.print("\u001b["+(terminal.getHeight()-rows-2+n)+";1H\u001b[2K"+truncateToWidth(label,width));
    }
    writer.print("\u001b["+(terminal.getHeight()-2)+";1H\u001b[2K"+truncateToWidth("Tab 切换 · Enter 填入命令，再按 Enter 执行",width)+"\u001b8");
    writer.flush(); return true;
  }

  private synchronized void append(String text, boolean newline) {
    String value = sanitize(text);
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      if (ch == '\r') continue;
      if (ch == '\n') {
        transcript.add(partialLine.toString());
        partialLine.setLength(0);
      } else partialLine.append(ch);
    }
    if (newline) {
      transcript.add(partialLine.toString());
      partialLine.setLength(0);
    }
    if (transcript.size() > 10_000) transcript.subList(0, transcript.size() - 10_000).clear();
    if (fullscreen) renderScreenThrottled();
  }

  static void configureConversationMouse(LineReader reader,java.util.function.IntConsumer scroll) { configureConversationMouse(reader,scroll,event -> {}); }
  static void configureConversationMouse(LineReader reader, java.util.function.IntConsumer scroll,java.util.function.Consumer<org.jline.terminal.MouseEvent> select) {
    // JLine disables tracking in readLine cleanup: its MOUSE option re-enables it for every read.
    reader.setOpt(LineReader.Option.MOUSE);
    reader.getWidgets().put(LineReader.MOUSE, () -> {
      var event=reader.readMouseEvent();
      if(event.getButton()==org.jline.terminal.MouseEvent.Button.WheelUp)scroll.accept(3);
      if(event.getButton()==org.jline.terminal.MouseEvent.Button.WheelDown)scroll.accept(-3);
      if(event.getButton()==org.jline.terminal.MouseEvent.Button.Button1)select.accept(event);
      return true;
    });
    reader.getKeyMaps().get(LineReader.MAIN).bind(new Reference(LineReader.MOUSE),"\u001b[M","\u001b[<");
  }

  /** During SSE there is no JLine readLine; keep mouse selection responsive without losing typed keys. */
  public void beginResponseInput() {
    if(!fullscreen || terminal==null || responseInputRunning)return;
    responseInputAttributes=terminal.enterRawMode();terminal.trackMouse(Terminal.MouseTracking.Button);responseInputRunning=true;
    responseInputThread=new Thread(() -> {
      while(responseInputRunning) {
        try {
          String key=readViewerKey(terminal,50);if(key==null)continue;if(key.isEmpty())break;
          var match=java.util.regex.Pattern.compile("\\u001b\\[<(\\d+);(\\d+);(\\d+)([Mm])").matcher(key);
          if(match.matches()) {
            int code=Integer.parseInt(match.group(1)),x=Integer.parseInt(match.group(2))-1,y=Integer.parseInt(match.group(3))-1;
            if((code&64)!=0)scrollConversation((code&1)==0?3:-3);
            else if((code&3)==0)selectConversation(new org.jline.terminal.MouseEvent(
                match.group(4).equals("m")?org.jline.terminal.MouseEvent.Type.Released:(code&32)!=0?org.jline.terminal.MouseEvent.Type.Dragged:org.jline.terminal.MouseEvent.Type.Pressed,
                org.jline.terminal.MouseEvent.Button.Button1,java.util.EnumSet.noneOf(org.jline.terminal.MouseEvent.Modifier.class),x,y));
          } else if(key.equals("\u001b[M")) {
            var event=terminal.readMouseEvent();
            if(event.getButton()==org.jline.terminal.MouseEvent.Button.WheelUp)scrollConversation(3);
            else if(event.getButton()==org.jline.terminal.MouseEvent.Button.WheelDown)scrollConversation(-3);else selectConversation(event);
          } else if(key.equals("\u001bc"))copySelection();
          else if(key.equals("\u001bl")) {scrollOffset=0;frozenEnd=-1;renderScreen();}
          else if(key.equals("\u0007")) {clearClipboardNotice();selecting=false;selectionSnapshot=null;selectionAnchor=selectionEnd=-1;renderScreen();}
          else synchronized(queuedInput) {queuedInput.append(key);}
        }catch(IOException | RuntimeException failure) {break;}
      }
    },"cli-stream-selection");responseInputThread.setDaemon(true);responseInputThread.start();
  }
  public void endResponseInput() {
    responseInputRunning=false;
    if(responseInputThread!=null && responseInputThread!=Thread.currentThread()) {
      try {responseInputThread.join(350);}catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
    responseInputThread=null;
    if(responseInputAttributes!=null) {terminal.setAttributes(responseInputAttributes);responseInputAttributes=null;}
  }

  private synchronized void showClipboardNotice(String message) {
    clipboardNotice=message;clipboardInput=reader==null?"":reader.getBuffer().toString();long version=++clipboardNoticeVersion;
    noticeTimer.schedule(() -> {synchronized(ConsoleUI.this) {if(clipboardNoticeVersion==version) {clearClipboardNotice();if(fullscreen)renderActivityFooter();}}},3,java.util.concurrent.TimeUnit.SECONDS);
  }
  private synchronized void clearClipboardNotice() {clipboardNoticeVersion++;clipboardNotice="";}

  public void copyText(String text) {
    String value=sanitize(text);
    if(value.isBlank()) { showClipboardNotice("没有可复制的内容");return; }
    try {
      clipboardWriter.accept(value);
      showClipboardNotice("已复制 "+value.codePointCount(0,value.length())+" 字符");
    }catch(RuntimeException e) {showClipboardNotice("剪贴板不可用，复制未完成");}
    if(fullscreen)renderScreen();else println(clipboardNotice);
  }
  private void copySelection() {
    if(selectionSnapshot==null || selectionAnchor<0 || selectionEnd<0) {showClipboardNotice("请先拖动选择对话文字");renderScreen();return;}
    copyText(selectionSnapshot.substring(Math.min(selectionAnchor,selectionEnd),Math.max(selectionAnchor,selectionEnd)));
  }
  private synchronized void selectConversation(org.jline.terminal.MouseEvent event) {
    int row=event.getY()-1;
    if(event.getType()==org.jline.terminal.MouseEvent.Type.Pressed) {
      if(row<0 || row>=visibleText.size())return;
      selectionSnapshot=conversationText();selectionAnchor=selectionEnd=positionInLine(row,event.getX());selecting=true;
    } else if(selecting) {
      if(row<0)scrollConversation(2);else if(row>=visibleText.size())scrollConversation(-2);
      row=Math.max(0,Math.min(visibleText.size()-1,row));
      if(row>=0)selectionEnd=positionInLine(row,event.getX());
      if(event.getType()==org.jline.terminal.MouseEvent.Type.Released) { selecting=false;copySelection(); }
    }
    renderScreen();
  }
  private int positionInLine(int row,int column) {
    String line=visibleText.get(row);int i=0,cells=0;
    while(i<line.length()) {int cp=line.codePointAt(i),width=codePointWidth(cp);if(cells+width>column)break;cells+=width;i+=Character.charCount(cp);}
    return Math.min(selectionSnapshot==null?Integer.MAX_VALUE:selectionSnapshot.length(),visibleOffsets.get(row)+i);
  }
  private String conversationText() { return String.join("\n",transcript)+(transcript.isEmpty()?"":"\n")+partialLine; }

  private synchronized void scrollConversation(int amount) {
    if(scrollOffset==0 && amount>0) frozenEnd=scrollLineCount;
    scrollOffset=Math.max(0,Math.min(Math.max(0,frozenEnd-1),scrollOffset+amount));
    if(scrollOffset==0)frozenEnd=-1;
    renderScreen();
  }

  private void renderScreenThrottled() {
    long now = System.nanoTime();
    if (now - lastRenderNanos > 45_000_000L) renderScreen();
  }

  private synchronized void renderScreen() {
    if (!fullscreen) return;
    int width = Math.max(20, terminal.getWidth()) - 1;
    int height = Math.max(8, terminal.getHeight());
    String buffer=reader==null?"":reader.getBuffer().toString();
    List<String> input=new ArrayList<>(wrap(inputPrompt+buffer,width));
    int cursor=reader==null?0:reader.getBuffer().cursor();
    String before=inputPrompt+buffer.substring(0,buffer.offsetByCodePoints(0,Math.min(cursor,buffer.codePointCount(0,buffer.length()))));
    List<String> cursorLines=wrap(before,width);
    int cursorRow=cursorLines.size()-1;
    int cursorCol=displayWidth(cursorLines.get(cursorRow));
    if(cursorCol>=width) { cursorRow++; cursorCol=0; if(input.size()<=cursorRow)input.add(""); }
    inputRows=Math.min(Math.max(1,input.size()), expandedInput?Math.max(1,height-5):Math.min(6,Math.max(1,height-5)));
    int inputStart=Math.max(0,cursorRow-inputRows+1);
    int contentRows = Math.max(1, height - inputRows - 3);
    List<String> lines=new ArrayList<>();List<Integer> offsets=new ArrayList<>();
    String text=selectionSnapshot!=null && selecting?selectionSnapshot:conversationText();
    if(selectionSnapshot!=null && !text.equals(selectionSnapshot)) {selectionSnapshot=null;selectionAnchor=selectionEnd=-1;}
    int absolute=0;
    for(String original:text.split("\\n",-1)) {
      for(String line:wrap(original,width)) {lines.add(line);offsets.add(absolute);absolute+=line.length();}
      absolute++;
    }
    scrollLineCount=lines.size();
    int end=scrollOffset>0?Math.min(lines.size(),Math.max(0,frozenEnd-scrollOffset)):lines.size();
    int start=Math.max(0,end-contentRows);
    visibleText=new ArrayList<>();visibleOffsets=new ArrayList<>();
    PrintWriter writer = terminal.writer();
    writer.print("\u001b[1;1H");
    String header = "旅行助手  ·  " + serviceLabel + "  ·  账号 " + userLabel;
    if(selecting && selectionSnapshot!=null && !selectionSnapshot.equals(conversationText()))header+=" · 有新消息（选区已冻结）";
    if(scrollOffset>0) header+=" · 翻阅历史"+(lines.size()>frozenEnd?" · 有新消息":"")+" · Alt+L 返回最新";
    writer.print(paint(ConsoleUI.truncateToWidth(header, width), AttributedStyle.CYAN, true) + "\u001b[K");
    for (int i = 0; i < contentRows; i++) {
      String line = start+i<end ? lines.get(start+i) : "";
      String painted=styleTranscriptLine(line);
      if(start+i<end) {
        int offset=offsets.get(start+i);visibleText.add(line);visibleOffsets.add(offset);
        if(selectionSnapshot!=null && selectionAnchor!=selectionEnd) {
          int from=Math.max(0,Math.min(selectionAnchor,selectionEnd)-offset),to=Math.min(line.length(),Math.max(selectionAnchor,selectionEnd)-offset);
          if(from<to)painted=line.substring(0,from)+"\u001b[7m"+line.substring(from,to)+"\u001b[0m"+line.substring(to);
        }
      }
      writer.print("\u001b["+(i+2)+";1H"+painted+"\u001b[K");
    }
    int divider=height-inputRows-1;
    writer.print("\u001b["+divider+";1H\u001b[2m"+"─".repeat(width)+"\u001b[0m\u001b[K");
    writer.print("\u001b["+(divider+1)+";1H"+footerText(width)+"\u001b[K");
    for(int i=0;i<inputRows;i++) writer.print("\u001b["+(divider+2+i)+";1H"+(inputStart+i<input.size()?input.get(inputStart+i):"")+"\u001b[K");
    writer.print("\u001b["+(divider+2+cursorRow-inputStart)+";"+(cursorCol+1)+"H");
    writer.flush();
    lastRenderNanos = System.nanoTime();
  }

  private String footerText(int width) {
    String footer = !clipboardNotice.isBlank()?clipboardNotice+" · Alt+C 再复制 · Ctrl+G 取消选区":activityLabel == null
        ? "Enter 发送 · Alt+Enter 换行 · Alt+E 展开 · 滚轮看历史 · Alt+L 最新"
        : new String[] {"◒", "◐", "◓", "◑"}[activityFrame] + "  " + activityLabel + "…";
    return paint(ConsoleUI.truncateToWidth(footer, width - 1),
        activityLabel == null ? AttributedStyle.WHITE : AttributedStyle.YELLOW,
        activityLabel != null);
  }

  private synchronized void renderActivityFooter() {
    if (!fullscreen || modalView) return;
    int width = Math.max(20, terminal.getWidth()) - 1;
    int row = Math.max(8, terminal.getHeight()) - inputRows;
    var writer = terminal.writer();
    writer.print("\u001b7\u001b[" + row + ";1H\u001b[2K" + footerText(width) + "\u001b[K\u001b8");
    writer.flush();
  }

  private String styleTranscriptLine(String line) {
    if (!color || line.isEmpty()) return line;
    if (line.strip().startsWith("▸")) return paint(line, AttributedStyle.YELLOW, true);
    if(line.strip().equals("旅行助手") || line.startsWith("第") || line.startsWith("  第") || line.contains("逐日摘要")) return paint(line,AttributedStyle.CYAN,true);
    if(line.contains("未核验") || line.contains("待确认") || line.contains("未知")) return paint(line,AttributedStyle.YELLOW,false);
    if(line.contains("失败") || line.contains("冲突")) return paint(line,AttributedStyle.RED,true);
    if(line.strip().startsWith("来源") || line.strip().startsWith("信息依据")) return paint(line,8,false);
    if (line.startsWith("  ╭") || line.startsWith("  ╰") || line.startsWith("  │")) {
      if (line.contains("✦")) return paint(line, AttributedStyle.MAGENTA, true);
      if (line.contains("服务：")) return paint(line, AttributedStyle.GREEN, false);
      if (line.contains("地址：")) return paint(line, AttributedStyle.BLUE, false);
      if (line.contains("示例：")) return paint(line, AttributedStyle.YELLOW, true);
      return paint(line, AttributedStyle.CYAN, true);
    }
    if (line.startsWith("你 > ")) {
      return paint(line, AttributedStyle.GREEN, true);
    }
    if (line.startsWith("  [OK]") || line.startsWith("■ ")) {
      return paint(line, AttributedStyle.GREEN, true);
    }
    if (line.startsWith("  [!]") || line.startsWith("  · ") || line.startsWith("· ")) {
      return paint(line, AttributedStyle.YELLOW, false);
    }
    if (line.startsWith("  [x]")) {
      return paint(line, AttributedStyle.RED, true);
    }
    if (line.startsWith("  模型已配置: 否")) {
      return paint(line, AttributedStyle.YELLOW, false);
    }
    if (line.startsWith("==") && line.endsWith("==")) {
      return paint(line, AttributedStyle.CYAN, true);
    }
    if (line.startsWith("  +---") || line.startsWith("  |   Travel Assistant")) {
      return paint(line, AttributedStyle.CYAN, true);
    }
    return line;
  }

  static List<String> wrap(String text, int maxWidth) {
    text = sanitize(text);
    if (text.isEmpty()) return List.of("");
    List<String> lines = new ArrayList<>();
    StringBuilder line = new StringBuilder();
    int used = 0;
    for (int i = 0; i < text.length();) {
      // Keep dates, times and decimal amounts intact when they fit on a fresh line.
      if (Character.isDigit(text.codePointAt(i))) {
        int end=i;
        while(end<text.length() && (Character.isDigit(text.charAt(end)) || "-:./~".indexOf(text.charAt(end))>=0)) end++;
        String token=text.substring(i,end);
        int tokenWidth=displayWidth(token);
        if(tokenWidth<=maxWidth && used>0 && used+tokenWidth>maxWidth) {
          lines.add(line.toString()); line.setLength(0); used=0;
        }
        if(tokenWidth<=maxWidth) { line.append(token); used+=tokenWidth; i=end; continue; }
      }
      int cp = text.codePointAt(i);
      if(cp=='\n') { lines.add(line.toString());line.setLength(0);used=0;i++;continue; }
      int cells = codePointWidth(cp);
      if (used + cells > maxWidth && used > 0) {
        lines.add(line.toString()); line.setLength(0); used = 0;
      }
      line.appendCodePoint(cp); used += cells; i += Character.charCount(cp);
    }
    lines.add(line.toString());
    return lines;
  }

  private boolean pasteClipboardImageIntoPrompt() {
    try {
      var clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
      var contents = clipboard.getContents(null);
      if (contents == null || !contents.isDataFlavorSupported(DataFlavor.imageFlavor)) {
        warn("剪贴板里没有图片。请复制图片后按 Alt+V。Windows Terminal 的 Ctrl+V 仍用于粘贴文字。");
        return true;
      }
      Image image = (Image) contents.getTransferData(DataFlavor.imageFlavor);
      String dataUrl = encodeClipboardImage(image);
      if (dataUrl == null) {
        warn("读取剪贴板图片失败；支持 PNG、JPEG、GIF、WebP 位图剪贴板。");
        return true;
      }
      pendingImages.add(dataUrl);
      reader.getBuffer().write("[图片" + pendingImages.size() + "已附加]");
      return true;
    } catch (Exception e) {
      warn("无法读取图片剪贴板：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
      return true;
    }
  }

  static String encodeClipboardImage(Image image) throws IOException {
    if (image == null) return null;
    int sourceWidth = image.getWidth(null), sourceHeight = image.getHeight(null);
    if (sourceWidth < 1 || sourceHeight < 1) return null;
    double ratio = Math.min(1.0, 2048.0 / Math.max(sourceWidth, sourceHeight));
    int width = Math.max(1, (int) Math.round(sourceWidth * ratio));
    int height = Math.max(1, (int) Math.round(sourceHeight * ratio));
    BufferedImage converted = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D graphics = converted.createGraphics();
    try {
      graphics.setColor(java.awt.Color.WHITE); graphics.fillRect(0, 0, width, height);
      graphics.drawImage(image, 0, 0, width, height, null);
    } finally { graphics.dispose(); }
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    if (!ImageIO.write(converted, "jpg", bytes) || bytes.size() > 2 * 1024 * 1024) return null;
    return "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(bytes.toByteArray());
  }

  public List<String> takePendingImages() {
    List<String> images = List.copyOf(pendingImages);
    pendingImages.clear();
    return images;
  }

  /** Show long output in a scrollable full-screen viewer; q or Esc returns to the prompt. */
  public void viewLongText(String title,String text) {
    if(!fullscreen || terminal==null) return;
    int width=Math.max(19,terminal.getWidth()-1);
    long rows=text.lines().mapToLong(line -> wrap(line,width).size()).sum();
    if(rows>Math.max(1,terminal.getHeight()-4)) viewText(title,text);
  }

  public void viewText(String title, String text) {
    if (!fullscreen || terminal == null || reader == null) {
      println(title);
      println(text);
      return;
    }
    int width = Math.max(19, terminal.getWidth() - 1);
    int height = Math.max(8, terminal.getHeight());
    int pageSize = Math.max(1, height - 3);
    List<String> lines = new ArrayList<>();
    for (String line : (text == null ? "" : text).split("\\R", -1)) lines.addAll(wrap(line, width));
    int top = 0;
    modalView=true;
    Attributes previous = terminal.enterRawMode();
    try {
      terminal.echo(false);
      boolean done = false;
      while (!done) {
        PrintWriter writer = terminal.writer();
        writer.print("\u001b[H\u001b[2J");
        writer.print(paint(ConsoleUI.truncateToWidth(title, width),AttributedStyle.CYAN,true) + "\r\n");
        for (int row = 0; row < pageSize; row++) {
          String line = top + row < lines.size() ? lines.get(top + row) : "";
          writer.print(styleTranscriptLine(line) + "\u001b[K\r\n");
        }
        writer.print("\u001b[2m↑↓/PgUp/PgDn 翻页 · c 复制全文 · q/Esc 返回  ·  "
            + Math.min(lines.size(), top + pageSize) + "/" + lines.size() + "\u001b[0m\u001b[K");
        writer.flush();
        String key = readViewerKey(terminal);
        if (key.isEmpty() || "q".equalsIgnoreCase(key) || "\u001b".equals(key)) {
          done = true;
        } else if ("c".equals(key)) { copyText(text); } else if ("\r".equals(key) || "\n".equals(key) || " ".equals(key) || "\u001b[6~".equals(key)) top = Math.min(Math.max(0, lines.size() - pageSize), top + pageSize);
        else if ("\u0010".equals(key) || "\u001b[A".equals(key)) top = Math.max(0, top - 1);
        else if ("\u000e".equals(key) || "\u001b[B".equals(key)) top = Math.min(Math.max(0, lines.size() - pageSize), top + 1);
        else if ("\u0002".equals(key) || "\u001b[5~".equals(key)) top = Math.max(0, top - pageSize);
        else if ("\u0006".equals(key)) top = Math.min(Math.max(0, lines.size() - pageSize), top + pageSize);
        else if ("\u0001".equals(key) || "\u001b[H".equals(key)) top = 0;
        else if ("\u0005".equals(key) || "\u001b[F".equals(key)) top = Math.max(0, lines.size() - pageSize);
      }
    } catch (IOException e) {
      // Keep the primary CLI session usable even if terminal paging fails.
    } finally {
      terminal.setAttributes(previous);
      modalView=false;
      renderScreen();
    }
  }

  static String readViewerKey(Terminal terminal) throws IOException { return readViewerKey(terminal,0); }
  private static String readViewerKey(Terminal terminal,long timeout) throws IOException {
    int first=timeout>0?terminal.reader().read(timeout):terminal.reader().read();
    if(first==org.jline.utils.NonBlockingReader.READ_EXPIRED)return null;
    if(first<0)return "";
    if(first!=27)return Character.toString((char)first);
    if(terminal.reader().peek(120)<0)return "\u001b";
    StringBuilder sequence=new StringBuilder("\u001b");
    sequence.append((char)terminal.reader().read());
    if(sequence.charAt(1)=='[' || sequence.charAt(1)=='O') {
      while(terminal.reader().peek(120)>=0 && sequence.length()<32) {
        int next=terminal.reader().read();sequence.append((char)next);
        if(next>=0x40 && next<=0x7e)break;
      }
    }
    String key=sequence.toString();
    // Application-cursor mode and modifier-bearing CSI sequences carry the same arrows.
    if(key.matches("\\u001b(?:O|\\[)[0-9;]*[ABCD]"))return "\u001b["+key.charAt(key.length()-1);
    return key;
  }


  private int cellWidth=9, cellHeight=18;
  public int mapPixelWidth() { return Math.min(2048,Math.max(240,(terminal==null?100:terminal.getWidth()-2)*cellWidth)); }
  public int mapPixelHeight() { return Math.min(1536,Math.max(120,(terminal==null?30:terminal.getHeight()-8)*cellHeight)); }
  private void probeCellSize() {
    try {
      terminal.writer().print("\u001b[16t");terminal.writer().flush();
      StringBuilder response=new StringBuilder();long deadline=System.nanoTime()+400_000_000L;
      while(System.nanoTime()<deadline && response.length()<64) {
        int ch=terminal.reader().read(40);if(ch<0)continue;response.append((char)ch);if(ch=='t')break;
      }
      var match=java.util.regex.Pattern.compile("\\[6;(\\d+);(\\d+)t").matcher(response);
      if(match.find()) { int h=Integer.parseInt(match.group(1)),w=Integer.parseInt(match.group(2));if(w>=4 && w<=64 && h>=8 && h<=128) { cellWidth=w;cellHeight=h; } }
    } catch(IOException ignored) { }
  }

  public record MapFrame(BufferedImage image, String title, String legend) {}
  @FunctionalInterface public interface MapSource { MapFrame load(String action) throws Exception; }

  /** Probe the terminal instead of printing image escape sequences into unsupported consoles. */
  public boolean supportsImages() {
    if(!fullscreen || terminal==null) return false;
    Attributes prior=terminal.enterRawMode();
    try {
      terminal.writer().print("\u001b[c");terminal.writer().flush();
      StringBuilder answer=new StringBuilder();
      long deadline=System.nanoTime()+700_000_000L;
      while(System.nanoTime()<deadline && answer.length()<100) {
        int ch=terminal.reader().read(70);
        if(ch>=0) { answer.append((char)ch); if(ch=='c')break; }
      }
      return answer.toString().matches("(?s).*\\?[0-9;]*[;]4(?:;[0-9]+)*c.*");
    } catch(IOException e) { return false; }
    finally { terminal.setAttributes(prior); }
  }

  public void viewMap(MapSource source) throws Exception {
    if(!supportsImages()) { warn("当前终端未报告 Sixel 图像能力，请使用支持图像的 Windows Terminal；未打开浏览器替代。"); return; }
    modalView=true;
    Attributes prior=terminal.enterRawMode();
    terminal.trackMouse(Terminal.MouseTracking.Off);
    var worker=java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
      Thread thread=new Thread(task,"cli-map-loader");thread.setDaemon(true);return thread;
    });
    java.util.concurrent.Future<MapRender> loading=null;
    try {
      probeCellSize();
      String action="initial";
      boolean first=true;
      while(true) {
        String requested=action;
        int width=mapPixelWidth(),height=mapPixelHeight();
        mapStatus("正在加载地图… q / Esc 取消并返回",false);
        loading=worker.submit(() -> {
          MapFrame frame=source.load(requested);
          return new MapRender(frame,SixelImage.encode(frame.image(),width,height));
        });
        while(!loading.isDone()) {
          String key=readViewerKey(terminal,60);
          if(isMapExit(key)) { loading.cancel(true);return; }
        }
        try {
          MapRender render=loading.get();
          var frame=render.frame();var writer=terminal.writer();
          writer.print("\u001b[H\u001b[2J"+paint(sanitize(frame.title()),AttributedStyle.CYAN,true)+"\r\n");
          writer.print(render.image());
          writer.print("\u001b["+Math.max(3,terminal.getHeight()-6)+";1H");
          for(String line:wrap(frame.legend(),Math.max(20,terminal.getWidth()-1)).stream().limit(5).toList())writer.print(sanitize(line)+"\r\n");
          first=false;
          mapStatus("+/- 缩放 · 方向键移动 · n/p 切换天 · r 复位 · q 返回",false);
        } catch(java.util.concurrent.ExecutionException e) {
          mapStatus("地图刷新失败；可按 r 重试、n/p 换天、q 返回"+(first?"":"；保留上次图像"),true);
        }
        // Unknown keys neither reload the map nor consume API quota.
        while(true) {
          String key=readViewerKey(terminal);
          if(isMapExit(key))return;
          if(key.equals("="))key="+";
          if(key.length()==1)key=key.toLowerCase(java.util.Locale.ROOT);
          if(java.util.Set.of("+","-","n","p","r","\u001b[A","\u001b[B","\u001b[C","\u001b[D").contains(key)) { action=key;break; }
        }
      }
    } finally {
      if(loading!=null)loading.cancel(true);
      worker.shutdownNow();
      terminal.setAttributes(prior);terminal.trackMouse(Terminal.MouseTracking.Normal);modalView=false;renderScreen();
    }
  }
  private record MapRender(MapFrame frame,String image) {}
  private static boolean isMapExit(String key) { return key!=null && (key.isEmpty() || key.equalsIgnoreCase("q") || key.equals("\u001b") || key.equals("\u0003")); }
  private void mapStatus(String message,boolean error) {
    terminal.writer().print("\u001b["+(terminal.getHeight()-1)+";1H\u001b[2K"+paint(truncateToWidth(message,Math.max(20,terminal.getWidth()-1)),error?AttributedStyle.RED:AttributedStyle.CYAN,false));
    terminal.writer().flush();
  }

  /** 读取敏感输入，回显掩码。无终端时返回 null。 */
  public String readMasked(String prompt) {
    if (nativeConsole != null) {
      char[] password = nativeConsole.readPassword("%s", sanitize(prompt));
      if (password == null) return null;
      try { return new String(password); }
      finally { java.util.Arrays.fill(password, '\0'); }
    }
    return reader == null ? null : readMasked(terminal, output, sanitize(prompt));
  }

  // Use the same terminal input, without a second line-editor display/history lifecycle.
  // In Windows pseudo terminals a masked JLine read can keep repainting its old prompt
  // after returning, corrupting later prompts and even exposing echoed input.
  static String readMasked(Terminal terminal, PrintWriter output, String prompt) {
    Attributes previous = terminal.enterRawMode();
    StringBuilder value = new StringBuilder();
    try {
      terminal.echo(false);
      output.print(sanitize(prompt));
      output.flush();
      int escape = 0;
      while (true) {
        int ch = terminal.reader().read();
        if (ch < 0 || ch == 4) return null;
        if (ch == 3) throw new UserInterruptException("");
        if (escape != 0) {
          if (escape == 1 && (ch == '[' || ch == 'O')) escape = 2;
          else if (escape == 1 || ch >= 0x40 && ch <= 0x7e) escape = 0;
          continue;
        }
        if (ch == 27) { escape = 1; continue; }
        if (ch == '\r' || ch == '\n') return value.toString();
        if (ch == 8 || ch == 127) {
          if (!value.isEmpty()) {
            value.setLength(value.offsetByCodePoints(value.length(), -1));
            output.print("\b \b");
          }
        } else if (ch >= 32) {
          value.append((char) ch);
          if (!Character.isLowSurrogate((char) ch)) output.print('*');
        }
        output.flush();
      }
    } catch (IOException e) {
      throw new IllegalStateException("密码输入失败，请重新登录", e);
    } finally {
      terminal.setAttributes(previous);
      output.println();
      output.flush();
    }
  }

  // ---- 输出 ----

  public void println() {
    if (fullscreen) { append("", true); return; }
    PrintWriter writer = currentOutput();
    writer.println();
    writer.flush();
  }

  public void println(String text) {
    String safe = sanitize(text);
    if (fullscreen) { append(safe, true); return; }
    PrintWriter writer = currentOutput();
    writer.println(decorate(safe));
    writer.flush();
  }

  public void print(String text) {
    String safe = sanitize(text);
    if (fullscreen) { append(safe, false); return; }
    PrintWriter writer = currentOutput();
    writer.print(safe);
    writer.flush();
  }

  /** Strip terminal control sequences and unsafe controls from display text. */
  public static String sanitize(String text) {
    if (text == null || text.isEmpty()) return "";
    StringBuilder safe = new StringBuilder(text.length());
    for (int i = 0; i < text.length();) {
      char ch = text.charAt(i);
      if (ch == '\u001b') {
        if (i + 1 >= text.length()) { i++; continue; }
        char introducer = text.charAt(i + 1);
        if (introducer == '[') i = skipCsi(text, i + 2);
        else if (introducer == ']' || introducer == 'P' || introducer == '^'
            || introducer == '_' || introducer == 'X') i = skipStringControl(text, i + 2);
        else {
          int end = i + 1;
          while (end < text.length() && text.charAt(end) >= 0x20
              && text.charAt(end) <= 0x2f) end++;
          i = end < text.length() && text.charAt(end) >= 0x30
              && text.charAt(end) <= 0x7e ? end + 1 : end;
        }
        continue;
      }
      if (ch == '\u009b') { i = skipCsi(text, i + 1); continue; }
      if (ch == '\u009d' || ch == '\u0090' || ch == '\u0098'
          || ch == '\u009e' || ch == '\u009f') {
        i = skipStringControl(text, i + 1);
        continue;
      }
      int codePoint = text.codePointAt(i);
      if (codePoint == '\n' || codePoint == '\t') safe.appendCodePoint(codePoint);
      else if (codePoint != '\r' && codePoint >= 0x20 && codePoint != 0x7f
          && !(codePoint >= 0x80 && codePoint <= 0x9f)) safe.appendCodePoint(codePoint);
      i += Character.charCount(codePoint);
    }
    return safe.toString();
  }

  private static int skipCsi(String text, int start) {
    int i = start;
    while (i < text.length()) {
      char ch = text.charAt(i++);
      if (ch >= 0x40 && ch <= 0x7e) break;
    }
    return i;
  }

  private static int skipStringControl(String text, int start) {
    int i = start;
    while (i < text.length()) {
      char ch = text.charAt(i++);
      if (ch == '\u0007' || ch == '\u009c') return i;
      if (ch == '\u001b' && i < text.length() && text.charAt(i) == '\\') return i + 1;
    }
    return i;
  }

  /**
   * 给既有输出做最小装饰：只加 ANSI，不改任何字符。
   * 这样 TravelClient 原有的上百处 println 无需逐行改写即可统一观感，
   * 且纯文本模式下 {@code decorate} 原样返回，脚本输出逐字不变。
   */
  private String decorate(String text) {
    if (!color || fullscreen || text == null || text.isEmpty()) {
      return text == null ? "" : text;
    }
    if (text.startsWith("==") && text.endsWith("==")) {
      return paint(text, AttributedStyle.CYAN, true);
    }
    if (text.startsWith("■ ")) {
      return paint(text, AttributedStyle.GREEN, true);
    }
    if (text.startsWith("  · ") || text.startsWith("· ")) {
      return paint(text, AttributedStyle.YELLOW, false);
    }
    return text;
  }

  /** 一级标题：上留一行空行，标题加青色粗体，下面一条分隔线。 */
  public void title(String text) {
    println();
    String safe = sanitize(text);
    printlnStyled(paint("  " + safe, AttributedStyle.CYAN, true));
    println("  " + "-".repeat(Math.min(64, Math.max(24, displayWidth(safe) + 6))));
  }

  /** 二级小节标题。 */
  public void section(String text) {
    printlnStyled(paint("  " + sanitize(text), AttributedStyle.YELLOW, true));
  }

  public void success(String text) {
    printlnStyled(paint("  [OK] ", AttributedStyle.GREEN, true) + sanitize(text));
  }

  public void warn(String text) {
    printlnStyled(paint("  [!] ", AttributedStyle.YELLOW, true) + sanitize(text));
  }

  public void error(String text) {
    printlnStyled(paint("  [x] ", AttributedStyle.RED, true) + sanitize(text));
  }

  public void note(String text) {
    println("  " + sanitize(text));
  }

  /** 键值行：标签按显示宽度补齐，中文标签也不会错位。 */
  public void kv(String label, String value) {
    printlnStyled("  " + paint(padRight(sanitize(label), LABEL_WIDTH), AttributedStyle.CYAN, false)
        + ": " + sanitize(value));
  }

  /** 打印表格，表头着色，其余行纯文本。 */
  public void table(List<String> headers, List<List<String>> rows) {
    String rendered = renderTable(headers, rows);
    String[] lines = rendered.split("\n", -1);
    for (int i = 0; i < lines.length; i++) {
      if (i == 0) printlnStyled(paint(lines[i], AttributedStyle.CYAN, true));
      else println(lines[i]);
    }
  }

  /** 首页横幅。 */
  public void banner(String serviceName, String baseUrl) {
    setServiceLabel(serviceName + " · 已连接");
    int boxWidth = terminal == null ? 76 : Math.min(96, Math.max(20, terminal.getWidth() - 4));
    int contentWidth = Math.max(12, boxWidth - 6);
    List<String> content = new ArrayList<>();
    content.add("✦ 旅行助手 · 开始规划旅程");
    content.add("● 服务：" + serviceName + " · 已连接");
    content.add("↗ 地址：" + baseUrl);
    content.add("① 输入 help 查看所有操作");
    content.add("② 输入 register 用户名 注册，再输入 login 用户名 登录");
    content.add("✦ 示例：我想去杭州玩两天");
    content.add("登录后直接描述需求；输入 exit 退出");
    content.add("对话记录保存在本机，可用 /history 查看历史");

    String border = "  ╭" + "─".repeat(boxWidth - 4) + "╮";
    printlnStyled(paint(border, AttributedStyle.CYAN, false));
    for (String item : content) {
      for (String line : wrap(item, contentWidth)) {
        printlnStyled(paint("  │ " + padRight(line, contentWidth) + " │", AttributedStyle.CYAN, false));
      }
    }
    printlnStyled(paint("  ╰" + "─".repeat(boxWidth - 4) + "╯", AttributedStyle.CYAN, false));
  }

  private String paint(String text, int foreground, boolean bold) {
    String safe = sanitize(text);
    if (!color || safe.isEmpty()) {
      return safe;
    }
    AttributedStyle style = AttributedStyle.DEFAULT.foreground(foreground);
    if (bold) {
      style = style.bold();
    }
    int ansi = switch (foreground) {
      case AttributedStyle.CYAN -> 96;
      case AttributedStyle.GREEN -> 92;
      case AttributedStyle.YELLOW -> 93;
      case AttributedStyle.RED -> 91;
      case AttributedStyle.MAGENTA -> 95;
      case AttributedStyle.BLUE -> 94;
      case 8 -> 90;
      default -> 97;
    };
    return "\u001b[" + (bold ? "1;" : "") + ansi + "m" + safe + "\u001b[0m";
  }

  private void printlnStyled(String text) {
    if (fullscreen) {
      append(text, true);
      return;
    }
    PrintWriter writer = currentOutput();
    writer.println(text == null ? "" : text);
    writer.flush();
  }

  private PrintWriter currentOutput() {
    if (terminal == null && nativeConsole == null) {
      return new PrintWriter(new OutputStreamWriter(System.out, StandardCharsets.UTF_8), true);
    }
    return output;
  }

  // ---- 纯函数：排版计算，可脱离终端测试 ----

  /**
   * 字符串的终端显示宽度。中文、全角、Hangul、emoji 按 2 格，
   * 组合记号、格式字符与控制字符按 0 格。
   */
  public static int displayWidth(String text) {
    text = sanitize(text);
    if (text.isEmpty()) {
      return 0;
    }
    int width = 0;
    for (int i = 0; i < text.length(); ) {
      int cp = text.codePointAt(i);
      width += codePointWidth(cp);
      i += Character.charCount(cp);
    }
    return width;
  }

  private static int codePointWidth(int cp) {
    if (cp == 0 || cp < 32 || (cp >= 0x7f && cp < 0xa0)) {
      return 0;
    }
    int type = Character.getType(cp);
    if (type == Character.NON_SPACING_MARK
        || type == Character.ENCLOSING_MARK
        || type == Character.FORMAT
        || type == Character.UNASSIGNED) {
      return 0;
    }
    return isWide(cp) ? 2 : 1;
  }

  private static boolean isWide(int cp) {
    return (cp >= 0x1100 && cp <= 0x115f)
        || (cp >= 0x2e80 && cp <= 0xa4cf)
        || (cp >= 0xac00 && cp <= 0xd7a3)
        || (cp >= 0xf900 && cp <= 0xfaff)
        || (cp >= 0xfe10 && cp <= 0xfe19)
        || (cp >= 0xfe30 && cp <= 0xfe6f)
        || (cp >= 0xff00 && cp <= 0xff60)
        || (cp >= 0xffe0 && cp <= 0xffe6)
        || (cp >= 0x1f300 && cp <= 0x1faff)
        || (cp >= 0x20000 && cp <= 0x3fffd);
  }

  /** 按显示宽度右侧补空格。 */
  public static String padRight(String text, int width) {
    String value = sanitize(text);
    int padding = Math.max(0, width - displayWidth(value));
    return value + " ".repeat(padding);
  }

  /** 按显示宽度截断，末尾补一个省略号；返回串宽度不超过 maxWidth。 */
  public static String truncateToWidth(String text, int maxWidth) {
    text = sanitize(text);
    if (text.isEmpty() || maxWidth <= 0) {
      return "";
    }
    if (displayWidth(text) <= maxWidth) {
      return text;
    }
    if (maxWidth == 1) {
      return ".";
    }
    StringBuilder sb = new StringBuilder();
    int width = 0;
    int limit = maxWidth - 1;
    for (int i = 0; i < text.length(); ) {
      int cp = text.codePointAt(i);
      int cpWidth = codePointWidth(cp);
      if (width + cpWidth > limit) {
        break;
      }
      sb.appendCodePoint(cp);
      width += cpWidth;
      i += Character.charCount(cp);
    }
    return sb.append('…').toString();
  }

  /** 生成纯文本表格（不含 ANSI），列宽按显示宽度计算并受 {@link #MAX_COLUMN_WIDTH} 限制。 */
  public static String renderTable(List<String> headers, List<List<String>> rows) {
    headers = headers.stream().map(ConsoleUI::sanitize).toList();
    rows = rows.stream().map(row -> row.stream().map(ConsoleUI::sanitize).toList()).toList();
    int columns = headers.size();
    if (columns == 0) {
      return "";
    }
    int[] widths = new int[columns];
    for (int c = 0; c < columns; c++) {
      widths[c] = Math.min(MAX_COLUMN_WIDTH, displayWidth(headers.get(c)));
    }
    for (List<String> row : rows) {
      for (int c = 0; c < columns; c++) {
        String cell = c < row.size() ? row.get(c) : "";
        widths[c] = Math.min(MAX_COLUMN_WIDTH,
            Math.max(widths[c], displayWidth(cell)));
      }
    }
    StringBuilder sb = new StringBuilder();
    sb.append(renderRow(headers, widths)).append('\n');
    int total = 0;
    for (int width : widths) {
      total += width;
    }
    total += GAP.length() * (columns - 1);
    sb.append("-".repeat(Math.max(1, total))).append('\n');
    for (List<String> row : rows) {
      List<String> cells = new ArrayList<>();
      for (int c = 0; c < columns; c++) {
        cells.add(c < row.size() ? row.get(c) : "");
      }
      sb.append(renderRow(cells, widths)).append('\n');
    }
    // 只去掉最后一个换行；不能用 stripTrailing()，它会把末行的列填充空格一并删掉，
    // 导致最后一行比其他行窄、右侧无法对齐。
    String rendered = sb.toString();
    return rendered.endsWith("\n")
        ? rendered.substring(0, rendered.length() - 1)
        : rendered;
  }

  private static String renderRow(List<String> cells, int[] widths) {
    StringBuilder sb = new StringBuilder();
    for (int c = 0; c < widths.length; c++) {
      if (c > 0) {
        sb.append(GAP);
      }
      String cell = c < cells.size() ? cells.get(c) : "";
      sb.append(padRight(truncateToWidth(cell, widths[c]), widths[c]));
    }
    return sb.toString();
  }

  @Override
  public void close() {
    noticeTimer.shutdownNow();
    endResponseInput();
    if (fullscreen && terminal != null) {
      terminal.trackMouse(Terminal.MouseTracking.Off);
      terminal.puts(org.jline.utils.InfoCmp.Capability.exit_ca_mode);
      terminal.writer().flush();
      fullscreen = false;
    }
    if (terminal != null) {
      try {
        terminal.close();
      } catch (IOException ignored) {
        // 关闭终端失败不影响已经完成的输出。
      }
    }
  }
  public void subheading(String text) {
    println();
    printlnStyled(paint("  ▸ " + sanitize(text), AttributedStyle.YELLOW, true));
  }

  public void paragraph(String text) {
    for (String line : sanitize(text).split("\n", -1)) println(line.isEmpty() ? "" : "  " + line);
  }

  static String styleLine(String plainBody, String sgr, boolean color) {
    if (!color || sgr == null || sgr.isEmpty()) return plainBody;
    return sgr + plainBody + "\u001b[0m";
  }
}
