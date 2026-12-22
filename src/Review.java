import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.*;
import java.awt.*;
import java.util.List;
import java.time.*;
import java.nio.file.*;

final class Review {
    final Deck db;
    private static final java.util.concurrent.ExecutorService storage=
        java.util.concurrent.Executors.newSingleThreadExecutor(job->{
            var worker=new Thread(job,"Subnote review storage");worker.setDaemon(true);return worker;
        });
    private int revision;
    private <T> void query(java.util.concurrent.Callable<T> work,java.util.function.Consumer<T> show){
        int request=++revision;
        storage.execute(()->{
            try{
                T result=work.call();
                SwingUtilities.invokeLater(()->{
                    if(revision!=request)return;
                    show.accept(result);body.revalidate();body.repaint();
                });
            }catch(Exception e){
                SwingUtilities.invokeLater(()->{if(revision==request){if("saving".equals(screen))overview();fail(e);}});
            }
        });
    }
    private record Summary(java.util.Map<String,int[]> counts,int pending,int unfinished){}
    private record Session(List<Deck.Entry> data,int[] counts,long now){}
    private Session session(String deck)throws Exception{
        var data=db.first(deck);long now=System.currentTimeMillis();
        return new Session(data,db.counts(deck,now),now);
    }
    String name;
    JDialog window;
    final JPanel root=Surface.card(Surface.paper,20,new BorderLayout());
    final JPanel body=Surface.strip(0,27,19);
    final String[] ratings={"Снова","Трудно","Хорошо","Легко"};
    final String[] groups={"Новые","В изучении","Повторение"};
    final Color[] colors=Surface.dark?new Color[]{new Color(0xE97786),new Color(0xF5AE5B),new Color(0x78A6FF),new Color(0xAE8BF5)}:
        new Color[]{new Color(0xFFDEDF),new Color(0xFFE9C9),new Color(0xD6E6FF),new Color(0xE9DEFF)};
    final Color[] inks=Surface.dark?new Color[]{Surface.paper,Surface.paper,Surface.paper,Surface.paper}:
        new Color[]{new Color(0xAC2D33),new Color(0x99520A),new Color(0x204CB2),new Color(0x6234A9)};
    final Timer wake=new Timer(1000,e->overview());
    Deck.Entry current;
    Deck.Plan[] plans;
    int[] counts;
    String screen;
    final JButton[] nav=new JButton[4];
    Review(JFrame parent,Deck db,String name){this(parent,db,name,false);}
    Review(JFrame parent,Deck db,String name,boolean study){
        this(db,name);window=Surface.dialog(parent,"Карточки Subnote",root,764,508);
        if(study)study();
        try{window.setVisible(true);}finally{revision++;wake.stop();}
    }
    Review(Deck db,String name){
        this.db=db;this.name=name;wake.setRepeats(false);
        var top=Surface.strip(10,16,10);Surface.drag(top);
        var titles=Surface.row(6);Surface.drag(titles);
        String[] labels={"Колоды","Добавить","Обзор","Статистика"};
        Runnable[] actions={this::decks,()->editor(null),this::browse,this::stats};
        for(int i=0;i<4;i++){nav[i]=Surface.button(labels[i],false,actions[i]);titles.add(nav[i]);}
        top.add(titles);top.add(Surface.close(this::close),BorderLayout.EAST);top.add(Box.createHorizontalStrut(36),BorderLayout.WEST);
        var head=Surface.panel(new BorderLayout());head.add(top);head.add(Surface.rule(),BorderLayout.SOUTH);
        root.add(head,BorderLayout.NORTH);root.add(body);
        Surface.key(root,"ESCAPE",()->{switch(screen){
            case "answer","question" -> overview();
            case "decks" -> close();
            default -> decks();
        }});
        for(String key:List.of("SPACE","ENTER"))Surface.key(root,key,this::advance);
        for(int i=0;i<4;i++){int score=i;Surface.key(root,String.valueOf(i+1),()->grade(score));}
        Surface.key(root,"S",()->{if("decks".equals(screen)||"question".equals(screen)||"answer".equals(screen))overview();});
        Surface.key(root,"E",()->{if(current!=null)editor(current);});
        decks();
    }
    void close(){revision++;wake.stop();if(window!=null)window.dispose();}
    void page(String id,int active){
        revision++;screen=id;wake.stop();current=null;plans=null;body.removeAll();
        for(int i=0;i<nav.length;i++)nav[i].setSelected(i==active);
        body.revalidate();body.repaint();
    }
    void advance(){
        switch(screen){
            case "overview" -> study();
            case "question" -> answer();
            case "answer" -> grade(2);
        }
    }
    void fail(Exception ex){
        JOptionPane.showMessageDialog(root,ex instanceof FileAlreadyExistsException?"Выберите новое имя файла":
            ex.getMessage()!=null&&ex.getMessage().contains("UNIQUE")?"Такая карточка уже есть в колоде":ex.getMessage());
    }
    static JScrollPane scroll(JComponent c){
        var s=new JScrollPane(c);s.setOpaque(false);s.getViewport().setOpaque(false);s.setBorder(null);
        s.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        s.getVerticalScrollBar().setUnitIncrement(20);return s;
    }
    static int[] counts(List<Deck.Entry> data,long now){
        int[] result={0,0,0};
        for(var e:data)if(e.due()<=now){
            var obj=Json.object(e.state());
            result[obj.get("lastReview")==null?0:"REVIEW".equals(obj.get("state"))?2:1]++;
        }
        return result;
    }
    Color group(int i){
        return (Surface.dark?colors:inks)[new int[]{2,0,3}[i]];
    }
    JPanel numbers(int[] counts){
        var p=Surface.panel(new GridLayout(1,3));
        p.setPreferredSize(new Dimension(315,32));
        for(int i=0;i<3;i++)p.add(Surface.center(counts==null?groups[i]:String.valueOf(counts[i]),
            counts==null?13:16,counts==null?Surface.muted:group(i),counts!=null));
        return p;
    }
    JLabel heading(String title){
        var l=Surface.label(title,21,Surface.ink,true);l.setBorder(new EmptyBorder(15,0,15,0));return l;
    }
    void decks(){
        page("decks",0);root.setFocusable(true);root.requestFocusInWindow();
        query(()->new Summary(db.counts(System.currentTimeMillis()),db.pending(),db.unfinished()),summary->{
            var sums=summary.counts();var names=new java.util.ArrayList<>(sums.keySet());if(!names.contains(name))names.add(0,name);
            var head=Surface.strip(10,14,2);head.add(heading("Колода"));head.add(numbers(null),BorderLayout.EAST);body.add(head,BorderLayout.NORTH);
            var list=Surface.stack();
            for(String deck:names){
                var b=Surface.button("",false,()->{name=deck;overview();});b.setLayout(new BorderLayout());
                b.setBackground(Surface.tile);b.setSelected(deck.equals(name));b.setToolTipText(deck);
                b.getAccessibleContext().setAccessibleName(deck);b.add(Surface.label(deck,16,Surface.ink,true));
                b.add(numbers(sums.getOrDefault(deck,new int[3])),BorderLayout.EAST);Surface.put(list,b,56,6);
            }
            body.add(scroll(list));
            var bottom=Surface.strip(12,0,0);
            int pending=summary.pending();
            if(pending==0&&summary.unfinished()==0)bottom.add(Surface.label("На этом устройстве",13,Surface.muted,false));
            else{
                String label=summary.unfinished()>0?"Уточнить перевод · "+summary.unfinished():"Повторить отправку в Anki · "+pending;
                var retry=Surface.button(label,false,()->{});
                retry.addActionListener(event->{
                    retry.setEnabled(false);
                    Media.work.execute(()->{
                        try{
                            if(summary.unfinished()>0){
                                try(var tx=new Translations()){db.retryContexts(tx);}
                            }else db.retry(Study::anki);
                        }
                        catch(Exception ex){SwingUtilities.invokeLater(()->fail(ex));}
                        finally{SwingUtilities.invokeLater(()->{if("decks".equals(screen))decks();});}
                    });
                });
                bottom.add(retry);
            }
            bottom.add(Surface.button("Экспорт TSV",false,this::export),BorderLayout.EAST);body.add(bottom,BorderLayout.SOUTH);
        });
    }
    void overview(){
        page("overview",0);root.setFocusable(true);root.requestFocusInWindow();
        counts=null;
        String deck=name;
        query(()->session(deck),result->{
            var data=result.data();long now=result.now();counts=result.counts();
            var list=Surface.stack();list.add(Box.createVerticalStrut(54));
            Surface.put(list,Surface.center(name,26,Surface.ink,true),45,17);
            for(int i=0;i<3;i++){
                var row=Surface.row(8);var l=Surface.label(groups[i],16,Surface.muted,false);
                l.setPreferredSize(new Dimension(150,25));row.add(l);row.add(Surface.center(""+counts[i],18,group(i),true));
                Surface.put(list,row,31,2);
            }
            list.add(Box.createVerticalStrut(19));
            if(!data.isEmpty()&&data.get(0).due()<=now){
                var row=Surface.row(0);row.add(Surface.button("Учить сейчас",true,this::study));Surface.put(list,row,44,0);
            }else{
                screen="done";
                Surface.put(list,Surface.center(data.isEmpty()?"Сохраните первое слово из субтитров":"На сейчас всё!",18,Surface.ink,true),34,7);
                if(!data.isEmpty()){
                    long wait=data.get(0).due()-now;
                    Surface.put(list,Surface.center("Следующая карточка через "+interval(Duration.ofMillis(wait)),15,Surface.muted,false),24,0);
                    if(window!=null){wake.setInitialDelay((int)Math.min(60000,Math.max(100,wait)));wake.start();}
                }
            }
            body.add(list);
        });
    }
    void study(){
        page("loading",-1);
        String deck=name;
        query(()->session(deck),result->{
            var data=result.data();
            if(data.isEmpty()||data.get(0).due()>result.now()){overview();return;}
            page("question",-1);counts=result.counts();current=data.get(0);card();
        });
    }
    void answer(){
        if(!"question".equals(screen))return;
        Instant now=Instant.now();plans=new Deck.Plan[4];
        for(int i=0;i<4;i++)plans[i]=Deck.plan(current,i,now);
        screen="answer";card();
    }
    void grade(int rating){
        if(!"answer".equals(screen))return;
        var plan=plans[rating];var clicked=Instant.now();
        page("saving",-1);
        query(()->{db.commit(plan,clicked);return true;},ok->study());
    }
    static String interval(Duration time){
        long minutes=Math.max(1,Math.round(time.toMillis()/60000.));
        if(minutes<60)return minutes+" мин";
        if(minutes<1440)return minutes/60+" ч";
        return minutes/1440+" дн";
    }
    static void line(JTextPane t,String text,int size,boolean bold,boolean italic,Color color){
        if(text.isBlank())return;
        var a=new SimpleAttributeSet();StyleConstants.setAlignment(a,StyleConstants.ALIGN_CENTER);
        StyleConstants.setSpaceBelow(a,12);StyleConstants.setBold(a,bold);StyleConstants.setItalic(a,italic);
        StyleConstants.setFontFamily(a,Subnote.font(size,bold).getFamily());StyleConstants.setFontSize(a,size);
        StyleConstants.setForeground(a,color);
        var doc=t.getStyledDocument();
        try{
            int from=doc.getLength();doc.insertString(from,text+"\n",a);doc.setParagraphAttributes(from,text.length(),a,true);
        }catch(BadLocationException ex){throw new IllegalStateException(ex);}
    }
    void card(){
        body.removeAll();
        var c=current.card();
        var text=new JTextPane();text.setOpaque(false);text.setEditable(false);text.setBorder(new EmptyBorder(26,12,0,12));
        line(text,c.word(),c.word().length()<22?41:28,true,false,Surface.ink);
        line(text,c.sentence(),21,false,true,Surface.ink);
        if(plans!=null){
            try{
                var a=new SimpleAttributeSet();
                var divider=Surface.rule();
                divider.setPreferredSize(new Dimension(Math.max(320,root.getWidth()-115),1));StyleConstants.setComponent(a,divider);text.getDocument().insertString(text.getDocument().getLength()," ",a);
                text.getDocument().insertString(text.getDocument().getLength(),"\n",null);
            }catch(BadLocationException ex){throw new IllegalStateException(ex);}
            line(text,c.meaning(),29,true,false,Surface.ink);
            line(text,c.translated(),19,false,false,Surface.ink);
        }
        text.setCaretPosition(0);text.setFocusable(false);body.add(scroll(text));
        var foot=Surface.strip(0,0,0);foot.add(Surface.rule(),BorderLayout.NORTH);
        if(plans==null){
            var panel=Surface.strip(12,0,0);var bar=Surface.row(12);
            for(int i=0;i<3;i++)bar.add(Surface.center(""+counts[i],14,group(i),true));
            panel.add(bar,BorderLayout.NORTH);
            var actions=Surface.row(0);var flip=Surface.button("Показать ответ",true,this::answer);
            flip.setToolTipText("Пробел");actions.add(flip);panel.add(actions);foot.add(panel);
        }else{
            var grades=Surface.panel(new GridLayout(1,4,12,0));grades.setBorder(new EmptyBorder(14,0,0,0));
            for(int i=0;i<4;i++){
                int score=i;var box=Surface.panel(new BorderLayout(0,9));
                box.add(Surface.center(interval(plans[i].interval()),15,Surface.muted,false),BorderLayout.NORTH);
                var b=Surface.button(ratings[i],false,()->grade(score));
                b.putClientProperty("grade",score);b.setFont(Subnote.font(17,true));b.setForeground(inks[i]);b.setBackground(colors[i]);b.setPreferredSize(new Dimension(110,46));
                b.setToolTipText(String.valueOf(i+1));box.add(b);grades.add(box);
            }
            foot.add(grades);
        }
        body.add(foot,BorderLayout.SOUTH);body.revalidate();body.repaint();
        root.setFocusable(true);root.requestFocusInWindow();
    }
    void editor(Deck.Entry entry){
        page("editor",1);
        var c=entry==null?new Study.Card("","","","",name):entry.card();
        var form=Surface.stack();Surface.put(form,heading("Встроенная колода   ·   "+name),56,4);
        String[] labels={"Слово или фраза","Перевод","Пример","Перевод примера"};
        String[] data={c.word(),c.meaning(),c.sentence(),c.translated()};
        var fields=new JTextField[4];
        for(int i=0;i<4;i++){
            Surface.put(form,Surface.label(labels[i],13,Surface.muted,true),20,4);
            fields[i]=Surface.field(data[i]);Surface.put(form,fields[i],39,10);
        }
        var save=Surface.button(entry==null?"Добавить":"Сохранить",true,()->{
            var card=new Study.Card(fields[0].getText().strip(),fields[1].getText().strip(),fields[2].getText().strip(),fields[3].getText().strip(),name);
            String deck=card.deck();
            query(()->{
                if(entry==null){
                    var language=java.util.Arrays.stream(VideoLanguage.values()).filter(l->l.deck.equals(deck)).findFirst().orElse(VideoLanguage.EN);
                    db.save(card,Deck.Target.LOCAL,Study::anki,language,true);
                }else db.edit(entry,card);
                return true;
            },ok->browse());
        });
        var row=Surface.row(20);row.add(Surface.button("Отмена",false,this::decks));row.add(save);
        body.add(form);body.add(row,BorderLayout.SOUTH);fields[0].requestFocusInWindow();
    }
    void browse(){
        page("browse",2);
        try{
            var header=Surface.strip(12,0,12);
            var search=Surface.field("");search.setColumns(15);search.setToolTipText("Поиск по слову, переводу и примеру");
            var title=Surface.label(name,16,Surface.ink,true);
            header.add(title);header.add(search,BorderLayout.EAST);
            var list=new JList<Deck.Entry>();list.setFixedCellHeight(47);list.setFixedCellWidth(560);
            list.setBackground(Surface.paper);list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            var cell=Surface.panel(new GridLayout(1,2,10,0));
            var word=Surface.label("",15,Surface.ink,true);var gloss=Surface.label("",15,Surface.muted,false);
            cell.add(word);cell.add(gloss);cell.setOpaque(true);cell.setBorder(new EmptyBorder(0,12,0,12));
            list.setCellRenderer((view,entry,i,selected,focus)->{
                word.setText(entry.card().word());gloss.setText(entry.card().meaning());
                cell.setBackground(selected?Surface.wash:Surface.tile);return cell;
            });
            list.addMouseListener(new java.awt.event.MouseAdapter(){
                public void mouseClicked(java.awt.event.MouseEvent e){
                    int i=list.locationToIndex(e.getPoint());
                    if(i>=0&&list.getCellBounds(i,i).contains(e.getPoint()))editor(list.getModel().getElementAt(i));
                }
            });
            Surface.key(list,"ENTER",()->{if(list.getSelectedValue()!=null)editor(list.getSelectedValue());});
            var pane=scroll(list);body.add(header,BorderLayout.NORTH);body.add(pane);
            class Results {
                List<Deck.Entry> data=List.of();
                int generation;
                void filter(){
                    String q=Study.clean(search.getText()).toLowerCase(java.util.Locale.ROOT);
                    var rows=data;int id=++generation;
                    Media.work.execute(()->{
                        var filtered=rows.stream().filter(entry->{
                            var c=entry.card();
                            return q.isEmpty()||(c.word()+" "+c.meaning()+" "+c.sentence()).toLowerCase(java.util.Locale.ROOT).contains(q);
                        }).toArray(Deck.Entry[]::new);
                        SwingUtilities.invokeLater(()->{
                            if(id!=generation||pane.getParent()!=body)return;
                            title.setText(name+"   ·   "+filtered.length);
                            list.setListData(filtered);pane.getVerticalScrollBar().setValue(0);
                        });
                    });
                }
            }
            var results=new Results();String deck=name;
            Media.work.execute(()->{
                try{
                    var data=db.list(deck);
                    SwingUtilities.invokeLater(()->{if(pane.getParent()==body){results.data=data;results.filter();}});
                }catch(Exception e){SwingUtilities.invokeLater(()->{if(pane.getParent()==body)fail(e);});}
            });
            var debounce=new Timer(110,e->results.filter());debounce.setRepeats(false);
            Runnable filter=debounce::restart;
            search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
                public void changedUpdate(javax.swing.event.DocumentEvent e){filter.run();}
                public void insertUpdate(javax.swing.event.DocumentEvent e){filter.run();}
                public void removeUpdate(javax.swing.event.DocumentEvent e){filter.run();}
            });
            var row=Surface.row(16);row.add(Surface.label("Нажмите на слово для правки",13,Surface.muted,false));
            row.add(Surface.button("Экспорт TSV",false,this::export));body.add(row,BorderLayout.SOUTH);search.requestFocusInWindow();
        }catch(Exception e){fail(e);}
    }
    void stats(){
        page("stats",3);
        String deck=name;
        query(()->db.grades(deck,LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()),grades->{
            var list=Surface.stack();Surface.put(list,heading(name),58,10);
            int sum=java.util.Arrays.stream(grades).sum();
            Surface.put(list,Surface.label("Ответов сегодня   ·   "+sum,18,Surface.muted,true),38,14);
            for(int i=0;i<4;i++){
                var r=Surface.strip(0,14,0);r.setOpaque(true);r.setBackground(Surface.tile);
                r.add(Surface.label(ratings[i],16,Surface.ink,true));r.add(Surface.label(""+grades[i],17,Surface.accent,true),BorderLayout.EAST);
                Surface.put(list,r,49,6);
            }
            body.add(list);
        });
    }
    void export(){
        var dialog=new JFileChooser();dialog.setSelectedFile(new java.io.File("Subnote.tsv"));
        if(dialog.showSaveDialog(window)==JFileChooser.APPROVE_OPTION){
            var path=dialog.getSelectedFile().toPath();var deck=name;
            storage.execute(()->{
                try{db.export(deck,path);}
                catch(Exception e){SwingUtilities.invokeLater(()->fail(e));}
            });
        }
    }
}
