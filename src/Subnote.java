import javax.swing.*;
import javax.swing.border.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.regex.*;
import java.util.prefs.Preferences;

public final class Subnote {
    static final Color BG=Glass.INK,ACCENT=Glass.TINT,FG=Glass.WHITE,DIM=Glass.MUTED,WARN=new Color(255,195,166);
    private JFrame frame;
    final JPanel root=new JPanel(new BorderLayout(0,4)){
        // On transparent windows the OS can pass a zero-alpha background through to the video.
        protected void paintComponent(Graphics g){
            g.setColor(new Color(0,0,0,3));g.fillRect(0,0,getWidth(),getHeight());
        }
    },stage=panel(new BorderLayout()),header=panel(new BorderLayout());
    final Cinema.Sheet dock=new Cinema.Sheet(false,new FlowLayout(FlowLayout.CENTER,6,4)),
        detail=new Cinema.Sheet(true,new BorderLayout(6,5));
    final JPanel drawer=new JPanel(new BorderLayout(0,12)){
        @Override protected void paintComponent(Graphics raw){
            var g=Glass.smooth(raw);
            g.setColor(getBackground());g.fillRoundRect(0,0,getWidth(),getHeight(),36,36);g.dispose();
        }
    };
    private TranslationPopup popup;
    private TranslationPopup.Anchor anchor;
    private boolean fromHistory;
    final JLabel notice=Cinema.statusLabel();
    final JTextArea term=new OverlayDrag.Area();
    final JTextArea info=new OverlayDrag.Area(){
        public void setText(String s){super.setText(s);setCaretPosition(0);}
    };
    final Cinema.Subtitle text=new Cinema.Subtitle();
    final JTextArea archive=new JTextArea(),meaning=new OverlayDrag.Area();
    final ReadingPane reading=new ReadingPane(term,meaning,info);
    final JScrollPane readingScroll=Glass.scroll(reading);
    final LiveArchive log;
    final Cinema.Timeline stamps=new Cinema.Timeline(archive);
    final JLabel archiveTitle=label("История",19,Cinema.INK);
    final JButton context=Surface.button("Уточнить",false,()->{
            if(this.selection!=null&&!this.saving&&!this.installing)translate(this.selection,++this.lookup);
        }),
        closeHistory=Cinema.action("close","Скрыть историю",this::hideHistory),
        sound=Cinema.action("sound","Произнести",this::pronounce),
        history=Cinema.action("history","История",this::history),add=Cinema.action("add","Сохранить",this::save),
        listen=Cinema.listeningButton(this::listen),more=Cinema.action("more","Меню",this::menu),
        language=Cinema.action("source","Выбрать переводчик",this::language);
    private final JScrollPane scroll=Glass.scroll(text);
    private final Deck db=new Deck();
    private Deck.Target target=Deck.Target.LOCAL;
    private String source=Media.MAC?"Apple":"Словарь";
    private final Preferences prefs=Preferences.userNodeForPackage(Subnote.class);
    private final Map<Long,String> times=new LinkedHashMap<>();
    private long listeningAt,shownAt;
    private String brief="";
    int size=27;
    private int detailHeight=205;
    private boolean layoutPending;
    private final JPanel words=panel(new BorderLayout());
    private void pronounce(){
        if(selection==null)return;
        String word=selection.word();
        sound.setEnabled(false);
        Media.work.execute(()->{
            try{
                var cmd=Media.MAC?new ProcessBuilder("/usr/bin/say","-v","Samantha"):
                    Media.WINDOWS?new ProcessBuilder("powershell.exe","-NoProfile","-NonInteractive","-Command",
                    "Add-Type -AssemblyName System.Speech; $s=New-Object System.Speech.Synthesis.SpeechSynthesizer; $s.Speak([Console]::In.ReadToEnd())"):
                    new ProcessBuilder("espeak","-v","en","--stdin");
                var process=cmd.redirectError(ProcessBuilder.Redirect.DISCARD).start();
                try(var input=process.getOutputStream()){input.write(word.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
                if(!process.waitFor(30,java.util.concurrent.TimeUnit.SECONDS))process.destroyForcibly();
                if(process.exitValue()!=0)throw new java.io.IOException();
            }catch(Exception e){SwingUtilities.invokeLater(()->status("Английский голос недоступен на устройстве",true));}
            finally{SwingUtilities.invokeLater(()->sound.setEnabled(true));}
        });
    }
    private boolean installing;
    final Cinema.ResizeGrip corner=new Cinema.ResizeGrip();
    private String current="",translation="",deck="English::Subnote";
    private Study.Selection selection;
    private volatile int lookup;
    private int edits;
    private int generation,baseHeight=168,compactWidth;
    private boolean review,dragging,saving,selectingHistory;
    private Captions.Mode mode=Captions.Mode.BALANCED;
    private AudioProfile audio=AudioProfile.DEFAULT;
    private AudioStats stats=new AudioStats();
    private Nemotron.Config nemoConfig=Nemotron.Config.DEFAULT;
    private Captions.Engine engine=Captions.Engine.restore("NEMOTRON");
    private Captions captions;
    private final javax.swing.Timer captionClock=new javax.swing.Timer(30,e->{
        if(captions!=null)captions.tick(millis());
    });
    private static long millis(){return System.nanoTime()/1_000_000;}
    private String draft="";
    private Object previewMark;
    private final Highlighter.HighlightPainter pendingColor=new Words.Highlight(new Color(169,182,255,42));
    private final Translations translations=new Translations();
    private volatile Speech speech;
    private final List<String> savedLines=new ArrayList<>(),savedTimes=new ArrayList<>();
    private boolean draining;
    private long clockBase;
    private void saveHistory(){
        if(captions==null)return;
        var ids=captions.ids();
        if(ids.isEmpty())return;
        savedLines.addAll(Arrays.asList(captions.transcript().split("\n")));
        for(long id:ids)savedTimes.add(times.getOrDefault(id,""));
    }
    static JPanel panel(LayoutManager layout){var p=new JPanel(layout);p.setOpaque(false);return p;}
    static JPanel row(){return panel(new FlowLayout(FlowLayout.LEFT,7,0));}
    static Font font(int size,boolean bold){
        Font base=Media.MAC?new Font("Helvetica Neue",Font.PLAIN,size):UIManager.getFont("Label.font");
        return base.deriveFont(bold?Font.BOLD:Font.PLAIN,(float)size);
    }
    static JLabel label(String s,int size,Color color){
        var l=new JLabel(s);l.putClientProperty("html.disable",true);l.setForeground(color);l.setFont(font(size,true));return l;
    }
    static void area(JTextArea a){
        a.setWrapStyleWord(true);a.setLineWrap(true);a.setForeground(FG);a.setOpaque(false);a.setBorder(null);
        a.setCaretColor(ACCENT);a.setSelectionColor(ACCENT);a.setSelectedTextColor(BG);
    }
    Subnote(){
        root.setOpaque(false);
        text.afterPaint=clip->{
            if(captions!=null&&speech!=null)captions.painted(text.getText(),millis(),(a,b)->text.visibleWord(clip,a,b));
        };
        root.add(stage);root.add(drawer,BorderLayout.EAST);drawer.setVisible(false);
        header.setPreferredSize(new Dimension(100,20));
        dock.clear=true;
        notice.setPreferredSize(new Dimension(96,34));
        notice.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
        var pill=Surface.card(Glass.white(125),4,new BorderLayout());
        pill.setPreferredSize(new Dimension(56,7));header.setLayout(new FlowLayout(FlowLayout.CENTER,0,5));
        header.add(pill);pill.setVisible(false);
        header.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));stage.add(header,BorderLayout.NORTH);
        area(text);Cinema.selectStyle(text,true);text.setFont(font(27,true));text.setBorder(new EmptyBorder(2,12,2,12));words.add(scroll);stage.add(words);
        text.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            public void changedUpdate(javax.swing.event.DocumentEvent e){align();}
            public void insertUpdate(javax.swing.event.DocumentEvent e){align();}
            public void removeUpdate(javax.swing.event.DocumentEvent e){align();}
        });
        words.addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){align();}});
        dock.setBorder(new EmptyBorder(1,4,1,4));
        dock.add(listen);dock.add(notice);var separator=new JPanel();separator.setBackground(Glass.white(65));separator.setPreferredSize(new Dimension(1,18));dock.add(separator);
        dock.add(history);dock.add(more);
        var bottom=panel(new BorderLayout());var centered=panel(new FlowLayout(FlowLayout.CENTER,0,0));centered.add(dock);centered.setPreferredSize(new Dimension(220,56));
        bottom.add(centered);stage.add(bottom,BorderLayout.SOUTH);
        var grip=corner;grip.setToolTipText("Изменить размер");
        grip.setCursor(Cursor.getPredefinedCursor(Cursor.SE_RESIZE_CURSOR));bottom.add(grip,BorderLayout.EAST);
        bottom.add(Box.createHorizontalStrut(grip.getPreferredSize().width),BorderLayout.WEST);
        var sizing=new MouseAdapter(){
            Point origin;int width,height;
            public void mousePressed(MouseEvent e){if(frame==null)return;origin=e.getLocationOnScreen();width=frame.getWidth();height=baseHeight;}
            public void mouseDragged(MouseEvent e){
                if(origin==null)return;
                baseHeight=Math.max(minHeight(),height+e.getYOnScreen()-origin.y);
                int next=Math.max(review?820:470,width+e.getXOnScreen()-origin.x);
                if(review)compactWidth=Math.max(470,next-drawer.getPreferredSize().width);
                frame.setSize(next,heightNeeded());if(selection!=null)scheduleLayout();
            }
        };
        grip.addMouseListener(sizing);grip.addMouseMotionListener(sizing);
        area(archive);Cinema.selectStyle(archive,false);archive.setForeground(Cinema.INK);archive.setFont(font(17,false));
        drawer.setBorder(new EmptyBorder(16,18,16,16));drawer.setPreferredSize(new Dimension(356,300));
        var bar=panel(new BorderLayout());bar.add(archiveTitle);
        bar.add(closeHistory,BorderLayout.EAST);
        log=new LiveArchive(archive,stamps);
        log.scroll.getViewport().addChangeListener(e->{if(fromHistory)scheduleLayout();});
        drawer.add(bar,BorderLayout.NORTH);drawer.add(log.scroll);
        var cancel=Cinema.action("close","Закрыть перевод",this::dismiss);cancel.setForeground(Glass.MUTED);
        area(term);term.setEditable(false);term.setFont(font(19,true));
        area(meaning);meaning.setFont(font(21,true));meaning.setForeground(FG);meaning.setCaretColor(FG);
        area(info);info.setEditable(false);info.setFont(font(15,false));
        meaning.getAccessibleContext().setAccessibleName("Перевод");
        var reflow=new javax.swing.event.DocumentListener(){
            public void changedUpdate(javax.swing.event.DocumentEvent e){
                if(e.getDocument()==meaning.getDocument())edits++;
                scheduleLayout();
            }
            public void insertUpdate(javax.swing.event.DocumentEvent e){changedUpdate(e);}
            public void removeUpdate(javax.swing.event.DocumentEvent e){changedUpdate(e);}
        };
        for(var field:List.of(term,meaning,info))field.getDocument().addDocumentListener(reflow);
        detail.add(readingScroll);
        var last=panel(new BorderLayout(4,0));
        var actions=panel(new FlowLayout(FlowLayout.RIGHT,2,0));actions.add(language);actions.add(sound);actions.add(cancel);
        add.setPreferredSize(new Dimension(129,34));language.setPreferredSize(new Dimension(111,34));
        context.setForeground(Glass.WHITE);context.setBorder(new EmptyBorder(4,3,4,3));
        context.setVisible(false);context.setToolTipText("Запросить ещё один вариант у выбранного переводчика");
        last.add(add,BorderLayout.WEST);last.add(actions,BorderLayout.EAST);last.add(context);
        detail.add(last,BorderLayout.SOUTH);detail.pointTo(240,false);
        detail.setPreferredSize(new Dimension(472,detailHeight));
        new OverlayDrag().install(root,grip);
        new OverlayDrag().install(detail,grip);
        applyTheme(true);Media.work.execute(Lexicon::size);
        selectable(text);selectable(archive);
        refresh();
    }
    void restoreAppearance(Preferences config){
        size=Math.min(38,Math.max(18,config.getInt("subtitleSize",27)));
        text.shade=Math.min(100,Math.max(0,config.getInt("textShade",70)));
        applyTheme(config.getBoolean("night",true));
    }
    void applyTheme(boolean dark){
        Surface.theme(dark);detail.light=false;detail.warm=!dark;
        drawer.setBackground(Surface.paper);archive.setBackground(Surface.paper);archive.setOpaque(true);
        log.scroll.getViewport().setBackground(Surface.paper);log.scroll.getViewport().setOpaque(true);
        drawer.repaint();
        term.setForeground(FG);info.setForeground(Glass.MUTED);language.setForeground(dark?Cinema.ICE:FG);
        sound.setForeground(dark?Cinema.ICE:FG);archive.setForeground(Surface.ink);archiveTitle.setForeground(Surface.ink);closeHistory.setForeground(Surface.muted);
        archive.setSelectedTextColor(Cinema.INK);
        listen.repaint();
        text.setFont(font(size,true));align();root.repaint();
    }
    int minHeight(){return 84+2*text.getFontMetrics(text.getFont()).getHeight();}
    void align(){
        // Do not move a live line sideways as each confirmed word arrives.
        int width=words.getWidth(),height=words.getHeight();if(width<=0||height<=0)return;
        var fm=text.getFontMetrics(text.getFont());
        int w=fm.stringWidth(text.getText())+38;
        boolean complete=speech==null||mode==Captions.Mode.CINEMA;
        int pad=complete?Math.max(0,(width-w)/2):0;
        int top=Math.max(0,(height-4-fm.getHeight()*(complete&&w<=width?1:2))/2);
        if(w>width&&speech==null)top=0;
        var old=words.getInsets();
        if(old.left!=pad||old.top!=top){words.setBorder(new EmptyBorder(top,pad,0,pad));words.revalidate();}
    }
    private void selectable(JTextArea text){
        text.addMouseListener(new MouseAdapter(){
            public void mousePressed(MouseEvent e){if(!saving&&SwingUtilities.isLeftMouseButton(e)){
                dragging=text==Subnote.this.text;selectingHistory=text==archive;
            }}
            public void mouseReleased(MouseEvent e){
                if(saving||!SwingUtilities.isLeftMouseButton(e))return;
                dragging=false;selectingHistory=false;
                SwingUtilities.invokeLater(()->{if(review)log.release();});
                int a=text.getSelectionStart(),b=text.getSelectionEnd();
                if(a==b){
                    int i=Words.hit(text,e.getPoint());
                    if(i>=text.getText().length()||i<0)return;
                    var expression=Expressions.at(text.getText(),i);
                    if(expression!=null){a=expression.start();b=expression.end();}
                    else a=b=i;
                }
                var choice=Study.select(text.getText(),a,b);
                if(choice!=null){
                    String body=text.getText();
                    while(a<b&&Character.isWhitespace(body.charAt(a)))a++;
                    while(b>a&&Character.isWhitespace(body.charAt(b-1)))b--;
                    while(a>0 && !Character.isWhitespace(body.charAt(a-1)))a--;
                    while(b<body.length() && !Character.isWhitespace(body.charAt(b)))b++;
                    var other=text==archive?Subnote.this.text:archive;
                    other.select(other.getCaretPosition(),other.getCaretPosition());
                    text.select(a,b);
                    fromHistory=text==archive;
                    anchor=TranslationPopup.selection(text,root);
                    choose(choice);
                }
            }
        });

    }
    private void refresh(){
        history.setSelected(review);drawer.setVisible(review);
        add.setText(target.action);language.setText(source+" ▾");
        updateListeningButton();
        if(selection==null&&popup!=null)popup.setVisible(false);
        updateDock(millis());root.revalidate();root.repaint();
    }
    private void updateListeningButton(){
        Cinema.listeningState(listen,speech!=null,draining,installing,saving);
    }
    void hoverControls(boolean inside){
        corner.reveal(inside);
        header.getComponent(0).setVisible(inside&&text.getDocument().getLength()>0);
    }
    void updateDock(long now){
        String label=installing?(brief.contains("%")?brief.substring(brief.lastIndexOf("·")+1).strip():"Загрузка…"):!brief.isEmpty()&&now-shownAt<2300?brief:
            review?"История":selection!=null?"Перевод":
            speech!=null?(speech.preparing()?"Загрузка…":speech.signal.label(now,listeningAt)):
            "Subnote";
        if(!label.equals(notice.getText())){
            notice.setText(label);
            if(!label.equals("Ошибка"))notice.setToolTipText(switch(label){
                case "Нет потока" -> "Нет аудиокадров. Проверьте устройство вывода и доступ Subnote к системному звуку.";
                case "Нет звука" -> "Приходит тишина. Если видео играет, проверьте громкость и доступ Subnote к системному звуку.";
                case "Нет речи" -> "Звук поступает, пока не удалось распознать английскую речь.";
                default -> speech==null?"Subnote":engine.toString();
            });
        }
        notice.setForeground(FG);
        // Keep a visible, draggable target even with no word on screen.
        dock.setVisible(true);
    }
    void status(String s,boolean error){
        brief=installing?s:error?"Ошибка":s.startsWith("Сохранено")?"Сохранено":"";
        notice.setToolTipText(s);shownAt=millis();updateDock(shownAt);
    }
    private void item(JPopupMenu list,String name,Runnable fn){
        var it=list.add(name);it.addActionListener(e->fn.run());
        it.setUI(new javax.swing.plaf.basic.BasicMenuItemUI(){
            protected void installDefaults(){
                super.installDefaults();selectionBackground=Surface.wash;selectionForeground=Surface.accent;
            }
        });
        it.setOpaque(true);it.setFont(font(14,false));it.setForeground(Surface.ink);it.setBackground(Surface.paper);
        it.setBorder(new EmptyBorder(8,10,8,12));
    }
    JPopupMenu actions(){
        var m=new JPopupMenu();m.setLightWeightPopupEnabled(false);m.setOpaque(true);m.setBackground(Surface.paper);m.setBorder(new EmptyBorder(6,5,6,5));
        item(m,"Мои карточки",()->new Review(frame,db,deck));
        item(m,"Настройки…",()->options(0,false));
        item(m,Surface.dark?"Светлая тема":"Тёмная тема",()->{applyTheme(!Surface.dark);prefs.putBoolean("night",Surface.dark);});
        m.addSeparator();item(m,"Завершить Subnote",this::exit);
        return m;
    }
    private void menu(){
        var m=actions();
        m.show(more,0,-m.getPreferredSize().height);
    }
    private void renderSpeech(String tail){
        draft=mode==Captions.Mode.INSTANT ? tail : "";
        if(dragging)return;
        String suffix=draft.isEmpty()?"":current.isEmpty()?draft:" "+draft;
        String visible=current+suffix;
        if(visible.equals(text.getText()) && previewMark==null && draft.isEmpty()){text.repaint();return;}
        String old=text.getText();
        if(!old.equals(visible)){
            if(!old.isEmpty() && visible.startsWith(old))text.append(visible.substring(old.length()));
            else text.setText(visible);
            text.setCaretPosition(0);
        }
        var painter=text.getHighlighter();
        if(previewMark!=null){painter.removeHighlight(previewMark);previewMark=null;}
        if(!draft.isBlank()){
            try{previewMark=painter.addHighlight(visible.length()-draft.length(),visible.length(),pendingColor);}
            catch(BadLocationException ignored){}
        }
    }
    private final java.util.concurrent.atomic.AtomicReference<String> upcoming=new java.util.concurrent.atomic.AtomicReference<>();
    private final java.util.concurrent.atomic.AtomicBoolean preparing=new java.util.concurrent.atomic.AtomicBoolean();
    private void prefetch(String line){
        if(line.isBlank()||line.length()>600)return;
        upcoming.set(line);
        drainPrefetch();
    }
    private void drainPrefetch(){
        if(!preparing.compareAndSet(false,true))return;
        Media.work.execute(()->{
            try{
                String next;
                while((next=upcoming.getAndSet(null))!=null)Lexicon.prepare(next);
            }finally{
                preparing.set(false);
                if(upcoming.get()!=null)drainPrefetch();
            }
        });
    }
    private void hideHistory(){if(review)history();}
    private void history(){
        if(saving)return;
        if(!review&&frame!=null)compactWidth=frame.getWidth();
        review=!review;selectingHistory=false;
        dismiss();
        if(review)log.open(savedLines,savedTimes,captions,times);
    }
    void publish(Captions display,Captions.Event event,long sent){
        display.accept(event,millis(),sent);
        if(review&&!event.words().isEmpty())
            log.change(event.segment(),display.line(event.segment()),times.getOrDefault(event.segment(),""),selectingHistory);
    }
    private void dismiss(){
        if(saving)return;
        lookup++;selection=null;translation="";anchor=null;fromHistory=false;
        text.select(0,0);archive.select(archive.getCaretPosition(),archive.getCaretPosition());
        if(review)log.release();
        if(captions!=null)renderSpeech(draft);else text.setText(current);
        refresh();resize();
    }
    void choose(Study.Selection value){
        if(saving)return;
        readingScroll.getViewport().setViewPosition(new Point());
        context.setVisible(false);selection=value;term.setText(value.word());term.setCaretPosition(0);
        translation="";meaning.setText("");info.setToolTipText(null);info.setText("Перевожу локально…");
        refresh();positionTranslation();int id=++lookup,initialEdits=edits;
        Media.work.execute(()->{
            if(lookup!=id)return;
            var answer=Lexicon.answer(value);
            String found=answer.text();
            SwingUtilities.invokeLater(()->{
                if(lookup!=id||saving||edits!=initialEdits||!meaning.getText().isBlank())return;
                if(!found.isEmpty()){
                    meaning.setText(found);meaning.setCaretPosition(0);
                    String base=Expressions.lemma(java.util.List.of(value.word().split(" ")));
                    info.setText(base!=null&&!base.equals(value.word())?"Словарь · "+base:"Словарь · EN → RU");
                    context.setVisible(source.equals("Apple"));
                    return;
                }
                translate(value,id);
            });
        });
    }
    private void translate(Study.Selection value,int id){
        final String initial=meaning.getText();
        int original=edits;
        context.setVisible(false);
        if(source.equals("Словарь")){
            info.setText("В словаре нет этой фразы. Впишите перевод или выберите переводчик.");return;
        }
        boolean network=source.equals("MyMemory");
        info.setText(network?"Перевожу через MyMemory…":"Перевожу на Mac…");
        Media.work.execute(()->{
            try{
                if(lookup!=id)return;
                String word=translations.get(value.word(),network);
                SwingUtilities.invokeLater(()->{if(id==lookup && !saving && edits==original && meaning.getText().equals(initial)){meaning.setText(word);meaning.setCaretPosition(0);info.setText(network?"MyMemory · перевод можно исправить":"Перевод можно исправить");}});
                if(id!=lookup || network||Study.key(value.word()).equals(Study.key(value.sentence())))return;
                String sentence=translations.get(value.sentence(),false);
                SwingUtilities.invokeLater(()->{if(id==lookup && !saving){translation=sentence;info.setText(sentence);info.setToolTipText(sentence);}});
            }catch(Exception e){SwingUtilities.invokeLater(()->{if(id==lookup && !saving){
                    if(!meaning.getText().isBlank()){info.setText("Нет другого варианта перевода");return;}

                    info.setText(network?("Противоречивые варианты".equals(e.getMessage())?"MyMemory дал разные варианты. Выберите другой переводчик.":"Нет ответа MyMemory. Повторите или впишите перевод."):"Проверьте языки EN и RU в macOS или выберите другой переводчик.");
                }});}
        });
    }
    private void language(){options(2,false);}
    private void save(){
        if(saving||selection==null)return;
        if(meaning.getText().isBlank()){info.setText("Сначала впишите перевод");meaning.requestFocusInWindow();return;}
        var card=new Study.Card(selection.word(),meaning.getText().strip(),selection.sentence(),translation,deck);
        int id=lookup;saving=true;add.setEnabled(false);var destination=target;info.setText("Сохраняю…");more.setEnabled(false);updateListeningButton();meaning.setEditable(false);
        Media.work.execute(()->{
            String reason=null;
            try{db.save(card,destination,Study::anki);}catch(Exception e){reason=e instanceof java.net.ConnectException?"Откройте Anki с AnkiConnect":String.valueOf(e.getMessage());}
            String problem=reason;
            SwingUtilities.invokeLater(()->{
                saving=false;meaning.setEditable(true);more.setEnabled(true);updateListeningButton();add.setEnabled(true);
                if(lookup!=id)return;
                if(problem!=null){info.setText(problem);info.setToolTipText(problem);return;}
                dismiss();status("Сохранено · "+destination,false);
            });
        });
    }
    private void endCaptions(){
        draining=false;
        if(captions!=null)captions.end();
        captionClock.stop();captions=null;draft="";
        if(previewMark!=null){text.getHighlighter().removeHighlight(previewMark);previewMark=null;}
        if(speech!=null){speech.close();speech=null;}
    }
    private void stop(){
        generation++;endCaptions();
        savedTimes.clear();savedLines.clear();current="";review=dragging=selectingHistory=false;dismiss();
    }
    private void later(int token,Runnable task){SwingUtilities.invokeLater(()->{if(token==generation)task.run();});}
    private void prepare(List<Model.Asset> requested,Runnable done){
        if(installing)return;
        var missing=requested.stream().filter(a->!a.available()).toList();
        if(missing.isEmpty()){done.run();return;}
        String names=String.join("\n",missing.stream().map(Model.Asset::label).toList());
        if(JOptionPane.showConfirmDialog(frame,names+"\nЗагрузить с Hugging Face и проверить?","Модели",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        installing=true;updateListeningButton();status("Подготовка загрузки…",false);
        Media.work.execute(()->{
            String reason=null;
            try{
                for(var asset:missing)asset.download(n->SwingUtilities.invokeLater(()->status(asset.label()+" · "+n+" %",false)));
            }catch(Exception e){reason=e.getMessage()==null?"Нет соединения":e.getMessage();}
            String error=reason;
            SwingUtilities.invokeLater(()->{
                installing=false;updateListeningButton();
                if(error!=null){status("Не удалось установить · "+error,true);return;}
                status("Установлено",false);done.run();
            });
        });
    }
    private void drainThen(Runnable done){
        if(draining)return;
        Speech original=speech;
        draining=true;updateListeningButton();
        Runnable finish=()->{
            if(speech!=original||!draining)return;
            draining=false;saveHistory();endCaptions();done.run();
        };
        var timeout=new javax.swing.Timer(original.finishTimeoutMillis(),e->{
            if(speech!=original)return;
            finish.run();status("Истекло время ожидания последней фразы",true);
        });
        timeout.setRepeats(false);
        if(original.finish(()->SwingUtilities.invokeLater(()->{timeout.stop();finish.run();}))){
            timeout.start();status("Завершаю последнюю фразу…",false);
        }else finish.run();
    }
    private void listen(){
        if(saving||installing||draining)return;
        if(speech!=null){
            drainThen(()->{
                current="";dismiss();
                status("Распознавание остановлено",false);
            });
            return;
        }
        apply(values(),true);
    }
    private Options.Values values(){
        return new Options.Values(mode,engine,prefs.getBoolean("quickBalanced",true),source,target,deck,Surface.dark,size,text.shade,nemoConfig,audio);
    }
    private void options(int tab,boolean start){
        if(installing||saving)return;
        var chosen=new Options(values(),tab,start,stats).show(frame);
        if(chosen!=null)apply(chosen,start);
    }
    private void apply(Options.Values v,boolean start){
        if(draining)return;
        var old=values();
        boolean restart=!v.audio().equals(audio)||(v.engine()==Captions.Engine.NEMOTRON&&!nemoConfig.equals(v.nemo()))||
            old.mode()!=v.mode()||old.engine()!=v.engine()||
            (v.mode()==Captions.Mode.BALANCED&&old.quick()!=v.quick());
        boolean changeLanguage=!v.source().equals(source);
        var assets=new ArrayList<Model.Asset>();
        if((start||restart)&&v.engine()!=Captions.Engine.NEMOTRON)assets.add(v.engine().asset);
        prepare(assets,()->{
            size=v.size();text.shade=v.shade();applyTheme(v.dark());
            prefs.putInt("subtitleSize",size);prefs.putInt("textShade",text.shade);prefs.putBoolean("night",v.dark());
            resize();
            deck=v.deck();target=v.target();source=v.source();
            prefs.put("subnoteDeck",deck);prefs.put("saveTo",target.name());
            if(!source.equals("MyMemory"))prefs.put("translator",source);
            audio=v.audio();audio.save(prefs);
            nemoConfig=v.nemo();
            prefs.putBoolean("nemoHalf",nemoConfig.fp16());prefs.putBoolean("nemoContext",nemoConfig.context());prefs.putBoolean("nemoTopics",nemoConfig.topics());
            prefs.putBoolean("nemoVerify",nemoConfig.verify());prefs.putBoolean("nemoBeam",nemoConfig.beam());prefs.put("nemoTerms",nemoConfig.terms());
            prefs.putBoolean("quickBalanced",v.quick());remember(v.engine(),v.mode());
            if(start)prefs.putBoolean("configured12",true);
            if(start){
                startListening(false);
            }else if(restart&&speech!=null){
                if(old.engine()==Captions.Engine.NEMOTRON&&engine==old.engine()
                        &&old.audio().bundle().equals(audio.bundle())
                        &&speech.change(new Speech.Settings(liveConfig(),audio,mode))){
                    captions.mode(mode,millis());refresh();
                }else drainThen(()->startListening(true));
            }else{
                refresh();
                if(changeLanguage&&selection!=null)choose(selection);
            }
        });
    }
    private void remember(Captions.Engine e,Captions.Mode m){
        engine=e;mode=m;
        var prefs=Preferences.userNodeForPackage(Subnote.class);
        prefs.put("subnoteMode",mode.name());prefs.put("subnoteEngine",engine.name());
    }
    private Nemotron.Config liveConfig(){
        return mode==Captions.Mode.BALANCED?nemoConfig:new Nemotron.Config(nemoConfig.beam(),nemoConfig.terms(),
            false,nemoConfig.context(),nemoConfig.topics(),nemoConfig.fp16());
    }
    Captions newDisplay(){
        var display=new Captions(mode,s->{
            int available=words.getWidth()-38;
            var metrics=text.getFontMetrics(text.getFont());
            return Captions.fitsTwoLines(s,Math.max(300,available),metrics::stringWidth);
        },page->{if(!current.equals(page.body()))prefetch(page.body());current=page.body();renderSpeech(page.tail());});
        display.stats=stats;
        display.trackPaint(()->dragging||frame!=null&&(!text.isShowing()
            ||(frame.getExtendedState()&Frame.ICONIFIED)!=0));
        captions=display;
        return display;
    }
    private void startListening(boolean continuation){
        if(!continuation){
            stop();
            stats=new AudioStats();clockBase=millis();
        }
        int token=generation;times.clear();listeningAt=millis();
        long offset=listeningAt-clockBase;
        draft="";
        var display=newDisplay();
        boolean accelerated=mode==Captions.Mode.BALANCED && prefs.getBoolean("quickBalanced",true);
        speech=new Speech(engine,mode==Captions.Mode.INSTANT,accelerated,mode==Captions.Mode.CINEMA,
            event->{
                long sent=millis();
                Speech owner=speech;
                if(owner==null)return;
                long epoch=owner.emittingEpoch;
                later(token,()->{
                    if(captions!=display||owner!=speech||epoch!=owner.currentEpoch())return;
                    if(!event.revision()&&!event.words().isEmpty())
                        times.putIfAbsent(event.segment(),Cinema.stamp(event.sample()>=0?offset/1000.+event.sample()/16000.:(millis()-clockBase)/1000.));
                    publish(display,event,sent);
                });
            },
            msg->later(token,()->{
                if(captions!=display)return;
                saveHistory();
                endCaptions();current="";dismiss();
                status(msg==null?"Не удалось запустить субтитры":msg,true);
            }));
        speech.audio(audio,stats);
        speech.configure(liveConfig());
        speech.notice(msg->later(token,()->{if(captions==display)status(msg,true);}));
        current="";dismiss();if(review)log.open(savedLines,savedTimes,display,times);status(engine.toString(),false);
        refresh();captionClock.start();speech.start();
    }
    private int heightNeeded(){return Math.max(minHeight(),review?Math.max(baseHeight,338):baseHeight);}
    private void scheduleLayout(){
        if(layoutPending||selection==null)return;
        layoutPending=true;
        SwingUtilities.invokeLater(()->{layoutPending=false;positionTranslation();});
    }
    void fitReading(int width,int room){
        boolean longForm=term.getDocument().getLength()>36||meaning.getDocument().getLength()>38||info.getDocument().getLength()>65;
        int w=Math.min(longForm?690:490,width-8);
        int desired=reading.heightFor(w-46)+84;
        detailHeight=Math.min(Math.max(174,desired),Math.max(145,room));
        detail.setPreferredSize(new Dimension(w,detailHeight));
        reading.revalidate();readingScroll.revalidate();
    }
    private void resize(){
        if(frame==null)return;
        var r=frame.getGraphicsConfiguration().getBounds();
        var insets=Toolkit.getDefaultToolkit().getScreenInsets(frame.getGraphicsConfiguration());
        r.x+=insets.left;r.y+=insets.top;r.width-=insets.left+insets.right;r.height-=insets.top+insets.bottom;
        int targetWidth=frame.getWidth();
        if(compactWidth>0){
            if(review)targetWidth=Math.max(targetWidth,compactWidth+drawer.getPreferredSize().width);
            else{targetWidth=compactWidth;compactWidth=0;}
        }
        int width=Math.min(r.width,Math.max(targetWidth,review?820:470));
        int height=Math.min(heightNeeded(),r.height);
        int y=Math.max(r.y,Math.min(r.y+r.height-height,frame.getY()+frame.getHeight()-height));
        frame.setBounds(Math.max(r.x,Math.min(frame.getX(),r.x+r.width-width)),y,width,height);
        frame.validate();positionTranslation();
    }
    private void positionTranslation(){
        if(popup==null||selection==null||!root.isShowing())return;
        if(fromHistory){
            var visible=TranslationPopup.selection(archive,root);
            if(visible!=null)anchor=visible;
        }
        // Capture the live selection once. New captions must not move an open card.
        if(anchor==null){
            var line=SwingUtilities.convertRectangle(text,text.getVisibleRect(),root);
            anchor=new TranslationPopup.Anchor(line,line);
        }
        var config=frame.getGraphicsConfiguration();
        var screen=config.getBounds();var in=Toolkit.getDefaultToolkit().getScreenInsets(config);
        screen.x+=in.left+6;screen.y+=in.top+6;
        screen.width-=in.left+in.right+12;screen.height-=in.top+in.bottom+12;
        var origin=root.getLocationOnScreen();
        var target=anchor.offset(origin.x,origin.y);
        int room=Math.max(target.first().y-screen.y,screen.y+screen.height-target.last().y-target.last().height);
        fitReading(Math.min(screen.width,Math.max(500,root.getWidth())),Math.min(screen.height*3/5,room-6));
        var controls=new ArrayList<Rectangle>();
        for(var button:List.of(closeHistory,dock)){
            if(button.isShowing())controls.add(new Rectangle(button.getLocationOnScreen(),button.getSize()));
        }
        popup.showAt(TranslationPopup.place(screen,target,detail.getPreferredSize(),controls.toArray(Rectangle[]::new)));
    }
    private void escape(){if(selection!=null)dismiss();else if(review)history();}
    private void exit(){stop();frame.dispose();System.exit(0);}
    private void window(){
        deck=Preferences.userNodeForPackage(Subnote.class).get("subnoteDeck",deck);
        var prefs=Preferences.userNodeForPackage(Subnote.class);
        try{
            mode=Captions.Mode.valueOf(prefs.get("subnoteMode","BALANCED"));
            engine=Captions.Engine.restore(prefs.get("subnoteEngine","NEMOTRON"));
        }catch(IllegalArgumentException ignored){}
        audio=AudioProfile.restore(prefs);
        try{nemoConfig=Nemotron.Config.restore(prefs);}
        catch(IllegalArgumentException ignored){}
        try{target=Deck.Target.valueOf(prefs.get("saveTo","LOCAL"));}catch(Exception ignored){}
        if(prefs.get("translator","").equals("Словарь"))source="Словарь";
        refresh();
        restoreAppearance(prefs);
        frame=new JFrame("Subnote 1.0");
        frame.setUndecorated(true);frame.setAlwaysOnTop(true);frame.setContentPane(root);
        frame.getRootPane().putClientProperty("apple.awt.draggableWindowBackground",Boolean.FALSE);
        var device=frame.getGraphicsConfiguration().getDevice();
        boolean clear=device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT);
        if(clear){
            frame.setBackground(new Color(0,0,0,0));
            frame.getRootPane().setOpaque(false);frame.getLayeredPane().setOpaque(false);
        }else{
            frame.setBackground(new Color(25,24,39));
            if(device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT)){
                frame.addComponentListener(new ComponentAdapter(){
                    public void componentResized(ComponentEvent e){
                        frame.setShape(new java.awt.geom.RoundRectangle2D.Double(0,0,frame.getWidth(),frame.getHeight(),64,64));
                    }
                });
            }
        }
        frame.addComponentListener(new ComponentAdapter(){
            public void componentResized(ComponentEvent e){scheduleLayout();}
            public void componentMoved(ComponentEvent e){scheduleLayout();}
        });
        popup=new TranslationPopup(frame,detail,this::dismiss);
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter(){public void windowClosing(WindowEvent e){exit();}});
        Rectangle area=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int width=Math.min(820,area.width);
        frame.setBounds(area.x+(area.width-width)/2,area.y+area.height-heightNeeded()-76,width,heightNeeded());
        frame.setVisible(true);
        frame.getRootPane().registerKeyboardAction(e->escape(),
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        new javax.swing.Timer(160,e->{
            var pointer=MouseInfo.getPointerInfo();
            boolean hot=pointer!=null && frame.getBounds().contains(pointer.getLocation());
            updateDock(millis());hoverControls(hot);
        }).start();
    }
    public static void main(String[] args)throws Exception{
        if(args.length==1 && args[0].equals("--check")){Model.check();return;}
        SwingUtilities.invokeLater(()->new Subnote().window());
    }
}
