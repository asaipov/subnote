import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.function.*;

final class Options {
    // UI rollout only. The package manager, models and preferences stay intact.
    static final boolean SHOW_LANGUAGES=false;
    record Values(Captions.Mode mode,Captions.Engine engine,boolean quick,String source,Deck.Target target,String deck,boolean dark,int size,int shade,Nemotron.Config nemo,AudioProfile audio,VideoLanguage video){
        Values(Captions.Mode mode,Captions.Engine engine,boolean quick,String source,Deck.Target target,String deck,boolean dark,int size,int shade,Nemotron.Config nemo){
            this(mode,engine,quick,source,target,deck,dark,size,shade,nemo,AudioProfile.DEFAULT,VideoLanguage.EN);
        }
        Values(Captions.Mode mode,Captions.Engine engine,boolean quick,String source,Deck.Target target,String deck,boolean dark,int size,int shade){
            this(mode,engine,quick,source,target,deck,dark,size,shade,Nemotron.Config.DEFAULT);
        }
    }
    final JPanel root=Surface.card(Surface.paper,22,new BorderLayout()),body=Surface.stack();
    final JTextField name,terms;
    boolean beam,verifyLive,preserve,autoTerms,half;
    final String savedTerms;
    final JButton[] nav=new JButton[SHOW_LANGUAGES?6:5];
    final AudioStats stats;
    boolean vad,level,lowMemory;
    String bundle;
    final ArrayList<Runnable> updates=new ArrayList<>();
    final JLabel note=Surface.label("",13,Surface.muted,false);
    final String[] titles={"Основные","Субтитры","Перевод","Карточки","Звук","Языки"};
    Captions.Mode mode;
    Captions.Engine engine;
    boolean quick,accepted,dark;
    int size,shade;
    final JPanel main=Surface.strip(0,24,0);
    final JLabel title=Surface.label("",24,Surface.ink,true);
    String source;
    Deck.Target target;
    JDialog window;
    int tab;

    private final java.util.EnumMap<VideoLanguage,String> names=new java.util.EnumMap<>(VideoLanguage.class);
    private final java.util.EnumMap<VideoLanguage,String> translators=new java.util.EnumMap<>(VideoLanguage.class);
    private VideoLanguage video,original;
    private static volatile String progress="";
    private static volatile VideoLanguage installed;
    private static final java.util.concurrent.atomic.AtomicBoolean busy=new java.util.concurrent.atomic.AtomicBoolean();
    private final Timer monitor=new Timer(250,e->{
        if(tab==5)note.setText(progress);
        if(!busy.get()){
            ((Timer)e.getSource()).stop();
            if(installed!=null&&LanguagePacks.ready(installed)){
                translators.put(installed,Translations.OPUS);
                if(video==installed)source=Translations.OPUS;
            }
            if(tab==5||tab==2)select(tab);
        }
    });
    private void packageTask(VideoLanguage lang,boolean delete){
        if(!busy.compareAndSet(false,true))return;
        installed=null;progress="Подготовка…";monitor.start();select(5);
        Media.work.execute(()->{
            try{
                if(delete&&lang==null)LanguagePacks.removeSpeech();
                else if(delete)LanguagePacks.remove(lang);
                else if(lang==null)LanguagePacks.installSpeech(s->progress=s);
                else LanguagePacks.install(lang,s->progress=s);
                if(!delete)installed=lang;
                progress=delete?"Пакет удалён":"Готово. Выберите язык видео и сохраните настройки.";
            }catch(Exception e){
                progress=e instanceof java.net.UnknownHostException?"Нет сети. Повторите загрузку при подключении.":
                    (delete?"Не удалось удалить пакет · ":"Не удалось установить пакет · ")+(e.getMessage()==null?"повторите попытку":e.getMessage());
                if(System.getenv("SUBNOTE_DEBUG")!=null)e.printStackTrace();
            }finally{busy.set(false);}
        });
    }
    void switchLanguage(VideoLanguage next){
        if(next==video)return;
        names.put(video,name.getText());translators.put(video,source);
        video=next;
        var prefs=java.util.prefs.Preferences.userNodeForPackage(Subnote.class);
        name.setText(names.getOrDefault(next,prefs.get(next.deckKey(),next.deck)));
        source=translators.getOrDefault(next,Translations.restore(next,prefs.get(
            "translator."+next.code,"")));
        if(next!=VideoLanguage.EN)engine=Captions.Engine.NEMOTRON;
        if(!busy.get())progress="";
        if(source.equals(Translations.OPUS)&&!LanguagePacks.ready(video))source="Словарь";
        select(5);
    }
    private void languages(){
        boolean running=busy.get(),speech=LanguagePacks.speechReady();
        boolean supported=java.nio.file.Files.isExecutable(Speech.find("SubnoteOpus"))&&Nemotron.available();
        heading("Язык видео · перевод на русский");
        for(var lang:VideoLanguage.values()){
            boolean en=lang==VideoLanguage.EN,ready=LanguagePacks.ready(lang);
            var row=Surface.strip(0,0,0);
            var pick=Surface.button((video==lang?"✓  ":"")+lang.label,false,()->{
                if(busy.get())note.setText(progress);
                else if(en||supported&&speech)switchLanguage(lang);
                else note.setText("Сначала установите общую модель речи внизу.");
            });
            pick.setHorizontalAlignment(SwingConstants.LEFT);
            pick.setSelected(video==lang);pick.setBackground(Surface.tile);
            boolean selectable=!running&&(en||supported&&speech);
            pick.setName("language-"+lang.code);pick.setEnabled(!running);
            pick.setForeground(selectable?(video==lang?Surface.accent:Surface.ink):Surface.muted);
            row.add(pick);
            if(!en&&supported){
                var actions=Surface.panel(new FlowLayout(FlowLayout.RIGHT,3,0));
                boolean offline=LanguagePacks.offline(lang);
                var install=Surface.button(ready?"Переустановить":offline?"Установить":"Скачать",false,()->packageTask(lang,false));
                install.setName("install-"+lang.code);install.setEnabled(!running);
                install.setToolTipText(offline?"Установить из папки SubnotePacks рядом с приложением.":"Загрузка модели с Hugging Face. Текст и аудио не отправляются.");
                actions.add(install);
                if(ready&&original!=lang&&video!=lang){
                    var remove=Surface.button("Удалить",false,()->packageTask(lang,true));
                    remove.setName("remove-"+lang.code);remove.setEnabled(!running);
                    remove.setToolTipText("Чтобы удалить пакет, сохраните другой язык видео.");
                    actions.add(remove);
                }
                row.add(actions,BorderLayout.EAST);
            }
            Surface.put(body,row,39,3);
            int size=lang==VideoLanguage.DE?246:84;
            String detail=en?(ready?"Встроены Nemotron EN, словарь и OPUS-MT":"Английские субтитры и словарь"):
                LanguagePacks.damaged.contains(LanguagePacks.translation(lang))?"Повреждён перевод · установите пакет заново":
                LanguagePacks.damaged.contains(LanguagePacks.speech())?"Повреждена модель речи · установите пакет заново":
                !supported?"Нужна сборка с Nemotron и OPUS-MT":
                ready&&speech?"Nemotron 3.5 и OPUS-MT · установлено":
                (speech?"Речь доступна · ":"")+"OPUS-MT "+size+" МБ"+(speech?"":" + общая модель речи");
            Surface.put(body,Surface.label(detail,13,Surface.muted,false),20,13);
        }
        if(supported){
            heading("Общая модель речи для немецкого и корейского");
            if(!speech){
                var setup=Surface.button(LanguagePacks.offlineSpeech()?"Установить Nemotron 3.5 из локального архива":"Скачать Nemotron 3.5 · 475 МБ",false,()->packageTask(null,false));
                setup.setBackground(Surface.tile);setup.setEnabled(!running);
                Surface.put(body,setup,40,5);
            }else{
                Surface.put(body,Surface.label("Nemotron 3.5 · установлено, 682 МБ на диске",13,Surface.muted,false),23,6);
                if(original==VideoLanguage.EN&&video==VideoLanguage.EN&&!LanguagePacks.ready(VideoLanguage.DE)&&!LanguagePacks.ready(VideoLanguage.KO)){
                    var remove=Surface.button("Удалить общую модель",false,()->packageTask(null,true));
                    remove.setEnabled(!running&&original==VideoLanguage.EN&&video==VideoLanguage.EN);
                    Surface.put(body,remove,36,4);
                }
            }
        }
        if(running)monitor.start();
        note.setText(progress.isEmpty()?"Язык можно сменить во время просмотра.":progress);
        note.setToolTipText(progress);
    }

    Options(Values v,int first,boolean listen){this(v,first,listen,new AudioStats());}
    Options(Values v,int first,boolean listen,AudioStats counters){
        video=original=v.video();stats=counters;bundle=v.audio().bundle();vad=v.audio().vad();
        lowMemory=v.audio().lowMemory();level=v.audio().level();
        dark=v.dark();size=v.size();shade=v.shade();
        mode=v.mode();engine=v.engine();quick=v.quick();source=v.source();target=v.target();
        half=v.nemo().fp16()&&Nemotron.halfAvailable();
        preserve=v.nemo().context();autoTerms=v.nemo().topics();
        verifyLive=v.nemo().verify()&&Nemotron.nbestAvailable();beam=v.nemo().beam();savedTerms=v.nemo().terms();terms=Surface.field(savedTerms);
        terms.getAccessibleContext().setAccessibleName("Термины занятия через запятую");
        terms.setToolTipText("До 40 английских слов или фраз через запятую");
        terms.addActionListener(e->accept());
        terms.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            public void changedUpdate(javax.swing.event.DocumentEvent e){if(tab==1)updates.forEach(Runnable::run);}
            public void insertUpdate(javax.swing.event.DocumentEvent e){changedUpdate(e);}
            public void removeUpdate(javax.swing.event.DocumentEvent e){changedUpdate(e);}
        });
        name=Surface.field(v.deck());name.getAccessibleContext().setAccessibleName("Название колоды");
        var top=Surface.strip(15,22,12);Surface.drag(top);
        top.add(Surface.label("Настройки",21,Surface.ink,true));
        top.add(Surface.close(this::close),BorderLayout.EAST);root.add(top,BorderLayout.NORTH);
        var center=Surface.panel(new BorderLayout());
        var tabs=Surface.card(Surface.rail,16,new BorderLayout());
        tabs.setPreferredSize(new Dimension(185,100));tabs.setBorder(new EmptyBorder(15,9,15,9));
        var items=Surface.stack();tabs.add(items);
        String[] glyphs={"settings","subs","translate","cards","sound","languages"};
        for(int i=0;i<nav.length;i++){
            int index=i;
            var b=Surface.button(titles[i],false,()->select(index));nav[i]=b;
            b.setIcon(new Glass.Glyph(glyphs[i],20));b.setIconTextGap(10);
            b.setHorizontalAlignment(SwingConstants.LEFT);Surface.put(items,b,43,5);
        }
        center.add(tabs,BorderLayout.WEST);center.add(main);
        center.setBorder(new EmptyBorder(0,12,0,0));root.add(center);
        title.setBorder(new EmptyBorder(9,0,0,0));main.add(title,BorderLayout.NORTH);
        body.setBorder(new EmptyBorder(18,0,0,0));main.add(body);
        var bottom=Surface.strip(10,22,19);
        var save=Surface.button(listen?"Сохранить и слушать":"Сохранить",true,this::accept);
        bottom.add(note);bottom.add(save,BorderLayout.EAST);root.add(bottom,BorderLayout.SOUTH);
        Surface.key(root,"ESCAPE",this::close);name.addActionListener(e->accept());select(first);
    }
    void close(){monitor.stop();if(window!=null)window.dispose();}
    void accept(){
        if(busy.get()){if(SHOW_LANGUAGES)select(5);return;}
        if(source.equals(Translations.OPUS)&&!LanguagePacks.ready(video)){
            select(2);note.setText("Выберите установленный переводчик.");return;
        }
        if(video!=VideoLanguage.EN&&!LanguagePacks.speechReady()){
            select(SHOW_LANGUAGES?5:1);note.setText("Сначала установите общую модель речи.");return;
        }
        if(name.getText().isBlank()||name.getText().strip().length()>java.util.prefs.Preferences.MAX_VALUE_LENGTH){
            select(3);note.setForeground(new Color(173,57,51));note.setText("Проверьте название колоды");name.requestFocusInWindow();return;
        }
        try{new Nemotron.Config(beam,terms.getText(),verifyLive,preserve,autoTerms,half);}
        catch(IllegalArgumentException e){
            if(engine!=Captions.Engine.NEMOTRON){terms.setText(savedTerms);accepted=true;close();return;}
            select(1);note.setForeground(new Color(173,57,51));note.setText(e.getMessage());
            terms.requestFocusInWindow();return;
        }
        accepted=true;close();
    }
    Values show(JFrame frame){
        window=Surface.dialog(frame,"Настройки Subnote",root,752,608);
        window.setVisible(true);monitor.stop();
        return accepted?new Values(mode,engine,quick,source,target,name.getText().strip(),dark,size,shade,new Nemotron.Config(beam,terms.getText(),verifyLive,preserve,autoTerms,half),new AudioProfile(bundle,vad,level,lowMemory),video):null;
    }
    void heading(String text){Surface.put(body,Surface.label(text,14,Surface.ink,true),19,7);}
    void choice(String title,String hint,BooleanSupplier active,Runnable click){
        var b=Surface.button("",false,()->{click.run();updates.forEach(Runnable::run);});
        b.getAccessibleContext().setAccessibleName(title);b.setLayout(new BorderLayout());
        b.setBorder(new EmptyBorder(4,14,4,16));b.setBackground(Surface.tile);
        var labels=Surface.panel(new GridLayout(hint.isEmpty()?1:2,1));
        var titleLabel=Surface.label(title,14,Surface.ink,true);labels.add(titleLabel);
        if(!hint.isEmpty())labels.add(Surface.label(hint,13,Surface.muted,false));
        var check=Surface.label("",16,Surface.accent,true);b.add(labels);b.add(check,BorderLayout.EAST);
        updates.add(()->{
            boolean selected=active.getAsBoolean();b.setSelected(selected);check.setText(selected?"✓":"");
            titleLabel.setForeground(selected?Surface.accent:Surface.ink);
        });
        Surface.put(body,b,hint.isEmpty()?(tab==1?33:37):56,5);
    }
    void slider(String label,int min,int max,int value,IntConsumer change){
        var line=Surface.strip(0,0,0);
        var l=Surface.label(label,14,Surface.ink,false);l.setPreferredSize(new Dimension(168,25));
        var n=Surface.center(Integer.toString(value),14,Surface.ink,true);n.setPreferredSize(new Dimension(42,25));
        var slider=Surface.slider(min,max,value);slider.getAccessibleContext().setAccessibleName(label);
        slider.addChangeListener(e->{change.accept(slider.getValue());n.setText(Integer.toString(slider.getValue()));});
        line.add(l,BorderLayout.WEST);line.add(slider);line.add(n,BorderLayout.EAST);Surface.put(body,line,51,2);
    }
    void select(int page){
        tab=page;note.setToolTipText(null);updates.clear();body.removeAll();note.setForeground(Surface.muted);
        for(int i=0;i<nav.length;i++){
            nav[i].setSelected(i==page);
            nav[i].setForeground(i==page?Surface.accent:Surface.muted);
        }
        title.setText(titles[page]);
        if(page==5){languages();}else if(page==0){
            heading("Оформление");
            choice("Тёмное","Графитовые окна и лавандовые акценты",()->dark,()->dark=true);
            choice("Светлое","Светлые окна и синие акценты",()->!dark,()->dark=false);
            body.add(Box.createVerticalStrut(16));
            slider("Размер субтитров",18,38,size,value->size=value);
            slider("Тень текста",0,100,shade,value->shade=value);
            note.setText("Субтитры и управление остаются поверх видео без фона.");
        }else if(page==1){
            heading("Показ слов");
            var modes=Surface.panel(new GridLayout(1,3,6,0));
            String[] labels={"Сразу","Стабильно","Фразами"};
            for(var m:Captions.Mode.values()){
                var b=Surface.button(labels[m.ordinal()],false,()->{mode=m;updates.forEach(Runnable::run);});
                b.setBackground(Surface.tile);modes.add(b);
                updates.add(()->{b.setSelected(mode==m);b.setForeground(mode==m?Surface.accent:Surface.ink);});
            }
            Surface.put(body,modes,38,5);
            var hint=Surface.label("",13,Surface.muted,false);
            updates.add(()->hint.setText(switch(mode){
                case INSTANT -> "Слова появляются раньше и могут меняться.";
                case BALANCED -> "Сомнительные слова проверяются перед показом.";
                case CINEMA -> "Целая реплика после паузы. Точнее, но задержка до нескольких секунд.";
            }));
            Surface.put(body,hint,20,16);if(video!=VideoLanguage.EN){
                heading("Nemotron 3.5 · "+video.label);
                choice("INT8 · 160 мс","Общая модель для немецкого и корейского",()->true,()->{});
                choice("Расширенный поиск","Сравнивать несколько вариантов распознавания",()->beam,()->beam=!beam);
                choice("Аудиоконтекст","Сохранять звук на стыках длинных фрагментов",()->preserve,()->preserve=!preserve);
                note.setText("Английские подсказки и автословарь отключены.");
            }else{
            heading(Nemotron.available()?"Распознавание английской речи · Nemotron":"Распознавание английской речи");
            if(Nemotron.available()){
                var models=Surface.panel(new GridLayout(1,0,6,0));
                for(int profile=0;profile<2;profile++){
                    boolean fp=profile>0;
                    if(fp&&!Nemotron.halfAvailable())continue;
                    String label=fp?"FP16 · 160 мс":"INT8 · 160 мс";
                    var button=Surface.button(label,false,()->{
                        half=fp;
                        if(engine!=Captions.Engine.NEMOTRON){engine=Captions.Engine.NEMOTRON;select(1);}
                        else updates.forEach(Runnable::run);
                    });
                    button.setBackground(Surface.tile);
                    button.setToolTipText(fp?"Исходная громкость. Требуется больше памяти.":"Экономный режим с усилением тихой речи.");
                    updates.add(()->{
                        boolean active=engine==Captions.Engine.NEMOTRON&&half==fp;
                        button.setSelected(active);button.setForeground(active?Surface.accent:Surface.ink);
                    });
                    models.add(button);
                }
                Surface.put(body,models,33,5);
            }
            if(!Nemotron.available()||Model.SMALL.available()){
                var e=Captions.Engine.SMALL;
                choice(e.toString(),"",()->engine==e,()->{if(engine!=e){engine=e;select(1);}});
            }
            if(engine==Captions.Engine.NEMOTRON){
                var search=Surface.button("",false,()->{beam=!beam;updates.forEach(Runnable::run);});
                var verify=Surface.button("",false,()->{verifyLive=!verifyLive;updates.forEach(Runnable::run);});
                var keep=Surface.button("",false,()->{preserve=!preserve;updates.forEach(Runnable::run);});
                var topic=Surface.button("",false,()->{autoTerms=!autoTerms;updates.forEach(Runnable::run);});
                keep.setBackground(Surface.tile);topic.setBackground(Surface.tile);
                keep.setToolTipText("До пяти минут с любым режимом словаря. На стыке сохраняются две секунды звука.");
                topic.setToolTipText("Повторяющиеся слова подсказывают тему следующего фрагмента. Словарь очищается после остановки.");
                verify.setToolTipText("В режиме «Стабильно» языковая модель выбирает из путей одного декодера.");
                verify.setBackground(Surface.tile);
                search.setHorizontalAlignment(SwingConstants.LEFT);search.setBackground(Surface.tile);
                updates.add(()->{
                    boolean hints=autoTerms||!terms.getText().isBlank();
                    keep.setSelected(preserve);keep.setText("Аудиоконтекст"+(preserve?"  ✓":""));
                    keep.setForeground(preserve?Surface.accent:Surface.muted);
                    topic.setSelected(autoTerms);topic.setText("Автословарь"+(autoTerms?"  ✓":""));
                    topic.setForeground(autoTerms?Surface.accent:Surface.muted);
                    boolean dual=verifyLive&&mode==Captions.Mode.BALANCED&&Nemotron.nbestAvailable();
                    verify.setEnabled(mode==Captions.Mode.BALANCED&&Nemotron.nbestAvailable());
                    verify.setSelected(dual);verify.setText("N-best"+(dual?"  ✓":""));
                    verify.setForeground(dual?Surface.accent:Surface.muted);
                    search.setEnabled(!hints&&!dual);search.setSelected(beam||hints||dual);
                    search.setText("Расширенный поиск"+(beam||hints||dual?"  ✓":""));
                    search.setForeground(beam||hints||dual?Surface.accent:Surface.muted);
                    note.setText(half?"FP16 · исходный звук. Термины через запятую.":"INT8 · усиление тихой речи. Термины через запятую.");
                });
                var row=Surface.panel(new GridLayout(2,2,6,4));
                row.add(search);row.add(verify);row.add(keep);row.add(topic);Surface.put(body,row,72,5);Surface.put(body,terms,34,0);
            }else{
                var toggle=Surface.button("",false,()->{quick=!quick;updates.forEach(Runnable::run);});
                toggle.setHorizontalAlignment(SwingConstants.LEFT);toggle.setBackground(Surface.tile);

                updates.add(()->{
                    boolean enabled=engine!=Captions.Engine.NEMOTRON&&mode==Captions.Mode.BALANCED;
                    toggle.setEnabled(enabled);toggle.setSelected(enabled&&quick);
                    toggle.setText(enabled?"Частая проверка слов     "+(quick?"Вкл.  ✓":"Выкл."):"Частая проверка доступна в режиме «Стабильно»");
                    toggle.setForeground(enabled&&quick?Surface.accent:Surface.muted);
                });
                Surface.put(body,toggle,35,4);
                note.setText("Распознавание выполняется на устройстве.");
            }
            }
        }else if(page==2){
            heading(video.label+" → Русский");
            if(LanguagePacks.ready(video))
                choice("Словарь + OPUS-MT","Значение слова и перевод всей реплики на устройстве",()->source.equals(Translations.OPUS),()->source=Translations.OPUS);
            choice("Словарь","Только локальные переводы и ручной ввод",()->source.equals("Словарь"),()->source="Словарь");
            if(video==VideoLanguage.EN){
                if(Media.MAC)choice("Apple","Языковая пара в настройках macOS",()->source.equals("Apple"),()->source="Apple");
                choice("MyMemory","Отправляет выделенный текст через интернет",()->source.equals("MyMemory"),()->source="MyMemory");
                note.setText("MyMemory включается только до выхода из Subnote.");
            }else if(SHOW_LANGUAGES){
                if(!LanguagePacks.ready(video)){
                    var manage=Surface.button("Установить переводчик в разделе «Языки»",false,()->select(5));
                    Surface.put(body,manage,42,4);
                }
                note.setText("Для немецкого и корейского доступен базовый словарь.");
            }
        }else if(page==4){
            {
                heading("Источник системного звука");
                var inputs=new JComboBox<AudioProfile.Source>();
                inputs.setMaximumRowCount(10);
                inputs.getAccessibleContext().setAccessibleName("Приложение для захвата звука");
                inputs.addItem(new AudioProfile.Source("","Весь системный звук"));
                if(!bundle.isEmpty()){
                    inputs.addItem(new AudioProfile.Source(bundle,bundle));inputs.setSelectedIndex(1);
                }
                inputs.addActionListener(e->{
                    if(inputs.getSelectedItem() instanceof AudioProfile.Source chosen)bundle=chosen.id();
                });
                Surface.put(body,inputs,34,8);
                if(!GraphicsEnvironment.isHeadless())Media.work.execute(()->{
                    var sources=new ArrayList<>(AudioProfile.sources());
                    SwingUtilities.invokeLater(()->{
                        if(tab!=4||inputs.getParent()!=body)return;
                        String original=bundle;
                        var model=new DefaultComboBoxModel<AudioProfile.Source>();
                        model.addElement(new AudioProfile.Source("","Весь системный звук"));
                        var found=sources.stream().filter(x->x.id().equals(original)).findFirst();
                        for(var item:sources)model.addElement(item);
                        if(!original.isEmpty()){
                            var selected=found.orElse(new AudioProfile.Source(original,"Источник недоступен · выберите снова"));
                            if(found.isEmpty())model.addElement(selected);
                            model.setSelectedItem(selected);
                        }
                        inputs.setModel(model);
                    });
                });
            }
            heading("Обработка звука · Nemotron");
            choice("Silero VAD","Искать границы фраз по паузам, сохраняя звук.",()->vad,()->vad=!vad);
            choice("Адаптивная громкость","Плавно усиливать тихую речь без изменения громкости ОС.",()->level,()->level=!level);
            choice("Экономия памяти","Уменьшает расход памяти. Может увеличить нагрузку на CPU.",()->lowMemory,()->lowMemory=!lowMemory);
            heading("Последний сеанс · на момент открытия");
            Surface.put(body,Surface.label(stats.audio(),12,Surface.muted,false),20,2);
            Surface.put(body,Surface.label(stats.display(),12,Surface.muted,false),20,2);
            Surface.put(body,Surface.label(stats.timing(),12,Surface.muted,false),20,0);
            note.setText("N-best · применено / сравнено / получено. Паузы исключены.");

        }else{
            heading("Куда сохранять слова");
            for(var t:Deck.Target.values())choice(t.label,switch(t){
                case LOCAL -> "Встроенные колоды и повторения на этом устройстве";
                case ANKI -> "В открытое приложение Anki через AnkiConnect";
                case BOTH -> "Две отдельные копии со своим расписанием";
            },()->target==t,()->target=t);
            body.add(Box.createVerticalStrut(16));heading("Название колоды");
            Surface.put(body,name,41,6);
            note.setText("Карточка создаётся по нажатию кнопки в переводе.");
        }
        updates.forEach(Runnable::run);root.revalidate();root.repaint();
    }
}
