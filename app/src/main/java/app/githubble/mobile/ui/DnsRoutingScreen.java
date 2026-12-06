package app.githubble.mobile.ui;

import android.app.Activity;
import android.app.Dialog;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import app.githubble.mobile.network.AiNetwork;
import app.githubble.mobile.network.DnsProbeResult;
import app.githubble.mobile.network.DnsProfile;
import app.githubble.mobile.network.DnsRegistrySnapshot;
import app.githubble.mobile.network.DnsRouteView;
import app.githubble.mobile.network.DnsRoutingSnapshot;
import app.githubble.mobile.network.DnsSettings;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;

/** Full-screen, app-scoped DNS controls. Never displays raw dumps or network identifiers. */
public final class DnsRoutingScreen {
    private static final String[] MODES={"system","smart","doh","dot"};
    private static final String[] MODE_TITLES={"Системный","Умный","DoH","DoT"};
    private static final String[] TABS={"Обзор","Профили","Диагностика"};
    private final Activity activity;
    private final GitAgentUi ui;
    private final Executor executor;
    private Dialog dialog;
    private LinearLayout tabs, page, progressRow;
    private ScrollView scroll;
    private TextView status;
    private int tab, profileLimit=12;
    private boolean busy;
    private String service="", domain="api.github.com", diagnosticNote="";
    private int profileFilter=0;
    private DnsProbeResult probe;

    public DnsRoutingScreen(Activity activity, GitAgentUi ui, Executor executor) {
        this.activity=activity; this.ui=ui; this.executor=executor;
    }
    public Dialog show() {
        dialog=new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(false);
        LinearLayout root=ui.column();
        root.setBackgroundColor(ui.background);
        root.setFitsSystemWindows(true);
        LinearLayout header=ui.row();
        header.setPadding(dp(10),dp(8),dp(16),dp(8));
        root.addView(header,new LinearLayout.LayoutParams(-1,-2));
        TextView back=control("‹",false,dialog::dismiss);
        back.setContentDescription("Назад");
        back.setTextSize(26);
        header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout titleStack=ui.column();
        titleStack.setPadding(dp(10),0,0,0);
        header.addView(titleStack,new LinearLayout.LayoutParams(0,-2,1));
        titleStack.addView(ui.label("DNS и маршруты",22,true));
        titleStack.addView(muted("Настройки соединения GitHubble",12));
        tabs=ui.row();
        tabs.setPadding(dp(12),0,dp(12),dp(5));
        root.addView(tabs,new LinearLayout.LayoutParams(-1,-2));

        progressRow=ui.row();
        progressRow.setPadding(dp(16),dp(6),dp(16),dp(6));
        ProgressBar progress=new ProgressBar(activity,null,android.R.attr.progressBarStyleSmall);
        progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(ui.primary));
        progressRow.addView(progress,new LinearLayout.LayoutParams(dp(18),dp(18)));
        status=muted("",13);
        status.setPadding(dp(10),0,0,0);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        progressRow.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(progressRow,new LinearLayout.LayoutParams(-1,-2));

        scroll=new ScrollView(activity);
        scroll.setFillViewport(true);
        page=ui.column();
        page.setPadding(dp(14),dp(8),dp(14),dp(26));
        scroll.addView(page,new ScrollView.LayoutParams(-1,-2));
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        dialog.setContentView(root);
        dialog.show();
        Window w=dialog.getWindow();
        if(w!=null){
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setStatusBarColor(ui.background);
            w.setNavigationBarColor(ui.background);
            if(!ui.dark)w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        render(true);
        refreshSnapshot();
        return dialog;
    }

    private void refreshSnapshot(){
        try{executor.execute(()->{
            AiNetwork.publishDnsRoutes();
            activity.runOnUiThread(()->{if(showing()&&!busy)render(false);});
        });}catch(RuntimeException ignored){}
    }

    private int dp(float value){return ui.dp(value);}
    private boolean showing(){return dialog!=null&&dialog.isShowing()&&!activity.isFinishing()&&!activity.isDestroyed();}
    private TextView muted(String message,int size){TextView t=ui.label(message,size,false);t.setTextColor(ui.muted);return t;}
    private TextView control(String title,boolean selected,Runnable click){
        TextView view=ui.label(title,13,true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(6),dp(4),dp(6),dp(4));
        view.setMinHeight(dp(48));
        view.setBackground(ui.shape(selected?mix(ui.background,ui.primary,.15f):ui.background,12,selected?ui.primary:ui.line));
        view.setSelected(selected);
        view.setFocusable(true);
        view.setOnClickListener(v->click.run());
        return view;
    }
    private int mix(int a,int b,float f){return app.githubble.mobile.util.Colors.blend(a,b,f);}
    private void buttons(LinearLayout parent,String[] labels,int chosen,java.util.function.IntConsumer onClick){
        LinearLayout row=ui.row();
        for(int i=0;i<labels.length;i++){
            final int index=i;
            TextView b=control(labels[i],i==chosen,()->onClick.accept(index));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,1);
            p.setMarginStart(dp(3));p.setMarginEnd(dp(3));row.addView(b,p);
        }
        parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    private LinearLayout card(LinearLayout parent,String title){
        LinearLayout v=ui.column();v.setPadding(dp(14),dp(12),dp(14),dp(12));
        v.setBackground(ui.shape(mix(ui.background,ui.primary,.045f),18,ui.line));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(10);
        parent.addView(v,p);
        TextView heading=ui.label(title,16,true);heading.setPadding(0,0,0,dp(5));
        heading.setAccessibilityHeading(true);v.addView(heading);
        return v;
    }
    private void line(LinearLayout parent,String value){
        if(value.isEmpty())return;TextView t=muted(value,13);t.setPadding(0,dp(3),0,dp(4));parent.addView(t);
    }
    private void action(LinearLayout parent,String title,Runnable click){
        TextView b=control(title,false,()->{if(!busy)click.run();});
        b.setEnabled(!busy);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(7);
        parent.addView(b,p);
    }
    private void render(boolean top){
        if(!showing())return;
        int y=top?0:scroll.getScrollY();
        tabs.removeAllViews();
        for(int i=0;i<TABS.length;i++){
            final int index=i;
            TextView b=control(TABS[i],i==tab,()->{tab=index;render(true);});
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,1);
            p.setMarginStart(dp(3));p.setMarginEnd(dp(3));tabs.addView(b,p);
        }
        progressRow.setVisibility(busy?View.VISIBLE:View.GONE);
        page.removeAllViews();
        DnsSettings cfg=AiNetwork.dnsSettings();
        DnsRegistrySnapshot registry=AiNetwork.dnsProfiles();
        if(tab==0) overview(cfg,registry);
        else if(tab==1) profiles(registry);
        else diagnostics();
        scroll.post(()->scroll.scrollTo(0,y));
    }
    private void overview(DnsSettings cfg,DnsRegistrySnapshot registry){
        LinearLayout hero=card(page,"Режим DNS");
        line(hero,"Действует для API и подписок GitHubble. Не меняет DNS Android, IP-адрес или VPN.");
        int mode=0;
        for(int i=0;i<MODES.length;i++)if(MODES[i].equals(cfg.getMode()))mode=i;
        buttons(hero,MODE_TITLES,mode,i->chooseMode(cfg,i));
        if(mode==0)line(hero,"Используется системный резолвер, включая «Частный DNS» Android, если он настроен.");
        if(mode==1)line(hero,"Smart подбирает DNS для домена. Если профиль не сработал, возможен явный возврат к системному DNS.");
        if(mode>=2){line(hero,cfg.getEndpoint());action(hero,"Изменить адрес",()->chooseMode(cfg,"dot".equals(cfg.getMode())?3:2));}
        LinearLayout services=card(page,"Маршруты по сервисам");
        DnsRoutingSnapshot snapshot=AiNetwork.dnsRoutes();
        Map<String,List<DnsRouteView>> byService=routesByService(snapshot);
        line(services,"Сеть: "+networkName(snapshot.getNetworkKey()));
        int checked=0;
        for(List<DnsRouteView> rows:byService.values())
            if(rows.stream().anyMatch(r->r.getSuccessRate()!=null))checked++;
        line(services,(byService.isEmpty()?"Измерений пока нет":"С измерениями: "+checked+" из "+byService.size())
                +". Результаты относятся к текущему типу сети и не проверяют авторизацию.");
        if(!"smart".equals(cfg.getMode()))line(services,"Кандидаты ниже справочные: сейчас выбран другой режим DNS.");
        int shown=0;
        for(Map.Entry<String,List<DnsRouteView>> e:byService.entrySet()){
            if(shown++>=6)break;
            DnsRouteView r=preferred(e.getValue());
            line(services,serviceName(e.getKey())+" · "+(r==null?"Нет данных":routeState(r)));
        }
        action(services,"Открыть диагностику",()->{tab=2;render(true);});
        LinearLayout profiles=card(page,"Профили DNS");
        line(profiles,"Свои: "+registry.getLocalProfiles().size()+" · Из каталога: "+registry.getRemoteProfiles().size());
        action(profiles,"Управлять профилями",()->{tab=1;render(true);});
    }
    private void chooseMode(DnsSettings current,int index){
        if(busy)return;
        if(index<2){saveMode(MODES[index],"");return;}
        String initial=MODES[index].equals(current.getMode())?current.getEndpoint():"";
        fields(index==2?"Адрес DoH":"Адрес DoT",
                new String[]{index==2?"https://dns.example.com/dns-query":"dns.example.com:853"},new String[]{initial},
                values->saveMode(MODES[index],values[0]));
    }
    private void saveMode(String mode,String endpoint){
        AiNetwork.save(mode,endpoint);
        diagnosticNote="";probe=null;render(false);
    }

    private void profiles(DnsRegistrySnapshot registry){
        LinearLayout controls=card(page,"DNS-профили");
        line(controls,"Свои профили можно изменять. Каталог — только для чтения.");
        buttons(controls,new String[]{"Все","Свои","Каталог"},profileFilter,i->{profileFilter=i;profileLimit=12;render(true);});
        action(controls,"Добавить свой профиль",()->profileForm(null));
        List<DnsProfile> profiles=new ArrayList<>();
        if(profileFilter!=2)profiles.addAll(registry.getLocalProfiles());
        if(profileFilter!=1)profiles.addAll(registry.getRemoteProfiles());
        if(profiles.isEmpty())line(controls,"В этом разделе пока нет профилей.");
        for(int i=0;i<Math.min(profileLimit,profiles.size());i++){
            DnsProfile p=profiles.get(i);LinearLayout row=card(page,p.getName());
            line(row,p.getMode().toUpperCase(Locale.ROOT)+" · "+("local".equals(p.getSource())?"Свой":"Каталог")
                    +(p.getEnabled()?"":" · Выключен"));
            line(row,p.getEndpoint());
            action(row,"Подробнее",()->profileDetails(p));
        }
        if(profileLimit<profiles.size())action(page,"Показать ещё ("+(profiles.size()-profileLimit)+")",()->{profileLimit+=12;render(false);});

        LinearLayout source=card(page,"Источник каталога");
        line(source,registry.getRemoteUrl().isBlank()?"Каталог отключён":registry.getRemoteUrl().split("[?#]",2)[0]);
        if(registry.getLastUpdatedAt()>0)line(source,"Последняя загрузка: "+formatTime(registry.getLastUpdatedAt()));
        if(registry.getLastError()!=null&&!registry.getLastError().isBlank())
            line(source,"Последнее обновление не удалось. Данные отмечены как ранее загруженные.");
        if(!registry.getRemoteUrl().isBlank())action(source,"Обновить каталог",
                ()->refreshRegistry(registry.getRemoteUrl()));
        action(source,"Изменить источник",()->fields("Источник каталога DNS",
                new String[]{"HTTPS URL. Пустое поле отключит каталог."},
                new String[]{registry.getRemoteUrl()},v->refreshRegistry(v[0])));
    }
    private void refreshRegistry(String value){
        async("Обновление каталога…",()->AiNetwork.updateDnsCatalog(value),r->{
            if(r.getLastError()!=null&&!r.getLastError().isBlank())problem("Каталог не обновился. Проверьте адрес и соединение.");
        });
    }
    private void profileDetails(DnsProfile p){
        boolean local="local".equals(p.getSource());
        String str=p.getMode().toUpperCase(Locale.ROOT)+" · "+p.getEndpoint()+"\n"
                +"Домены: "+(p.getDomains().isEmpty()?"любые":String.join(", ",p.getDomains()))+"\n"
                +"Сервисы: "+(p.getCapabilities().isEmpty()?"все":String.join(", ",p.getCapabilities()));
        SheetDialog.Builder form=new SheetDialog.Builder(activity).setTitle(p.getName()).setMessage(str)
                .setPositiveButton("Закрыть",null);
        if(local){
            form.setNeutralButton("Изменить",(x,n)->profileForm(p));
            form.setNegativeButton("Удалить",(x,n)->new SheetDialog.Builder(activity)
                    .setTitle("Удалить этот DNS-профиль?").setMessage(p.getName())
                    .setPositiveButton("Удалить",(d,w)->{AiNetwork.removeDns(p.getId());render(false);refreshSnapshot();})
                    .setNegativeButton("Отмена",null).show());
        }
        form.show();
    }
    private void profileForm(DnsProfile profile){
        new SheetDialog.Builder(activity).setTitle("Протокол профиля")
                .setItems(new String[]{"DoH · через HTTPS","DoT · через TLS"},(dialog,which)->{
                    final String mode=which==0?"doh":"dot";
                    fields(profile==null?"Новый DNS-профиль":"Изменить DNS-профиль",
                            new String[]{"Название","Адрес DNS","Домены через запятую (необязательно)","ID сервисов через запятую (необязательно)"},
                            new String[]{profile==null?"":profile.getName(),
                                    profile==null||!mode.equals(profile.getMode())?"":profile.getEndpoint(),
                                    profile==null?"":String.join(", ",profile.getDomains()),
                                    profile==null?"":String.join(", ",profile.getCapabilities())},v->{
                                AiNetwork.upsertDns(profile==null?"":profile.getId(),v[0],mode,v[1],v[2],v[3]);
                                render(false);refreshSnapshot();
                            });
                }).setNegativeButton("Отмена",null).show();
    }

    private void diagnostics(){
        DnsRoutingSnapshot snapshot=AiNetwork.dnsRoutes();
        Map<String,List<DnsRouteView>> routes=routesByService(snapshot);
        LinearLayout checks=card(page,"Проверка доступности");
        line(checks,"DNS → TLS → HTTPS. Без токенов и сообщений. Ответ HTTP не гарантирует, что подписка или модель доступны.");
        if(!diagnosticNote.isEmpty())line(checks,diagnosticNote);
        action(checks,service.isEmpty()?"Сервис: все":"Сервис: "+serviceName(service),()->servicePicker(routes));
        action(checks,service.isEmpty()?"Проверить маршруты":"Проверить этот сервис",()->
            async("Проверка маршрутов…",()->AiNetwork.sweepDns(service),
                complete->diagnosticNote=complete?"Проверка завершена: "+formatTime(System.currentTimeMillis())
                    :"Достигнут лимит времени. Показаны полученные результаты; можно повторить для одного сервиса."));
        if(routes.isEmpty())line(checks,"Нет профилей для проверки. Добавьте свой профиль или обновите каталог.");
        if("offline".equals(snapshot.getNetworkKey()))line(checks,"Подключение к сети отсутствует.");
        if(!service.isEmpty()&&routes.containsKey(service))routeRows(routes.get(service));
        else if(service.isEmpty()){
            for(Map.Entry<String,List<DnsRouteView>> e:routes.entrySet()){
                DnsRouteView r=preferred(e.getValue());LinearLayout c=card(page,serviceName(e.getKey()));
                if(r!=null)line(c,routeLabel(r));
                action(c,"Сравнить DNS-профили",()->{service=e.getKey();render(true);});
            }
        }
        LinearLayout domainCard=card(page,"DNS-проверка домена");
        line(domainCard,"Показывает адреса и время разрешения. TLS и HTTPS здесь не проверяются.");
        action(domainCard,"Проверить домен",()->fields("Домен для DNS-проверки",
                new String[]{"Имя без https:// и пути"},new String[]{domain},v->{
                    domain=v[0].trim();
                    if(domain.isBlank())throw new IllegalArgumentException("Введите домен");
                    async("Проверка DNS…",()->AiNetwork.dnsProbe(domain),r->{probe=r;});
                }));
        if(probe!=null){
            line(domainCard,probe.getHostname()+" · "+(probe.getOk()?"Разрешён":"Не разрешён")+" · "+probe.getLatencyMs()+" мс");
            if(!probe.getEndpoint().isBlank())line(domainCard,"DNS: "+probe.getEndpoint());
            if(probe.getOk()){
                List<String> values=probe.getAddresses();line(domainCard,String.join("  ·  ",values.subList(0,Math.min(6,values.size()))));
            }else line(domainCard,"Нет подходящего публичного адреса. Проверьте домен и настройки DNS.");
        }
    }
    private void routeRows(List<DnsRouteView> rows){
        int count=Math.min(8,rows.size());
        for(int i=0;i<count;i++){
            DnsRouteView r=rows.get(i);LinearLayout c=card(page,r.getProfileName());
            line(c,routeState(r));
            line(c,"Среднее: DNS "+ms(r.getDnsMs())+"   ·   TLS "+ms(r.getTlsMs())+"   ·   HTTPS "+ms(r.getHttpMs()));
            if(r.getSuccessRate()!=null)line(c,"Успешных наблюдений: "+Math.round(r.getSuccessRate()*100)+"%");
            if(r.getLastError()!=null)line(c,safeReason(r.getLastError()));
        }
        if(rows.size()>count)line(page,"Показано "+count+" из "+rows.size()+" кандидатов. Не все профили проверяются за один проход.");
    }
    private void servicePicker(Map<String,List<DnsRouteView>> routes){
        List<String> ids=new ArrayList<>();ids.add("");ids.addAll(routes.keySet());
        String[] labels=ids.stream().map(id->id.isEmpty()?"Все сервисы":serviceName(id)).toArray(String[]::new);
        new SheetDialog.Builder(activity).setTitle("Сервис для диагностики").setItems(labels,(d,i)->{service=ids.get(i);render(true);})
                .setNegativeButton("Закрыть",null).show();
    }
    private static Map<String,List<DnsRouteView>> routesByService(DnsRoutingSnapshot snapshot){
        Map<String,List<DnsRouteView>> m=new LinkedHashMap<>();
        for(DnsRouteView r:snapshot.getRoutes())m.computeIfAbsent(r.getService(),id->new ArrayList<>()).add(r);
        return m;
    }
    private static DnsRouteView preferred(List<DnsRouteView> rows){
        for(DnsRouteView r:rows)if(r.getSelected())return r;
        return rows.isEmpty()?null:rows.get(0);
    }
    static String routeState(DnsRouteView r){
        String result;
        if(r.getCooldownUntil()>System.currentTimeMillis())result="Временно исключён";
        else if(r.getSuccessRate()==null)result="Не проверен";
        else if(r.getLastError()!=null)result="Последняя проверка не прошла";
        else if(r.getHttpMs()!=null)result="HTTPS доступен";
        else if(r.getTlsMs()!=null)result="TLS подтверждён";
        else result="Есть измерения DNS";
        return result+(r.getSelected()?" · Кандидат Smart":"");
    }
    private static String routeLabel(DnsRouteView r){return r.getProfileName()+" · "+routeState(r);}
    private static String ms(Double x){return x==null?"—":Math.round(x)+" мс";}
    private static String formatTime(long timestamp){return DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(timestamp));}
    private static String networkName(String internalKey) {
        String type=internalKey.split(":",2)[0];
        switch(type){
            case "wifi": return "Wi-Fi";
            case "cellular": return "Мобильная";
            case "ethernet": return "Ethernet";
            case "vpn": return "VPN Android";
            case "offline": return "Офлайн";
            default: return "Не определена";
        }
    }
    private static String serviceName(String id){
        switch(id){
            case "openai":return "OpenAI";case "gemini":return "Gemini";case "claude":return "Claude";
            case "grok":return "Grok";case "groq":return "Groq";case "cline":return "Cline";
            case "openrouter":return "OpenRouter";case "google_auth":return "Вход Google";
            case "google_ai_studio":return "Google AI Studio";case "kilo":return "Kilo Code";
            case "github_copilot":return "GitHub Copilot";case "nvidia":return "NVIDIA NIM";
            default:return id.replace('_',' ');
        }
    }
    private static String safeReason(String raw){
        String s=raw.toLowerCase(Locale.ROOT);
        if(s.contains("публичн")||s.contains("127.0.0.1")||s.contains("localhost"))return "DNS вернул локальный адрес — не используется для проверки.";
        if(s.contains("timeout")||s.contains("timed out")||s.contains("время ожидания"))return "Истекло время ожидания ответа.";
        if(s.contains("ssl")||s.contains("certificate")||s.contains("handshake"))return "Не удалось подтвердить TLS.";
        if(s.contains("unknownhost")||s.contains("dns"))return "Не удалось получить адрес по DNS.";
        return "Соединение не установлено.";
    }
    private interface Job<T>{T run()throws Exception;}
    private <T> void async(String title,Job<T> job,java.util.function.Consumer<T> result){
        if(busy||!showing())return;
        busy=true;status.setText(title);render(false);
        try{
            executor.execute(()->{
                T value=null;boolean ok=false;
                try{value=job.run();ok=true;}catch(Exception ignored){}
                final T data=value;final boolean success=ok;
                activity.runOnUiThread(()->{
                    if(!showing())return;
                    busy=false;
                    if(success)result.accept(data);else problem("Операция не выполнена. Проверьте настройки и подключение.");
                    render(false);
                });
            });
        }catch(RuntimeException ex){busy=false;render(false);problem("Проверка сейчас недоступна.");}
    }
    private void problem(String message){
        if(showing())new SheetDialog.Builder(activity).setTitle("DNS и маршруты")
                .setMessage(message).setPositiveButton("Понятно",null).show();
    }
    private void fields(String title,String[] hints,String[] defaults,java.util.function.Consumer<String[]> handler){
        LinearLayout layout=ui.column();layout.setPadding(dp(12),0,dp(12),dp(4));
        List<EditText> inputs=new ArrayList<>();
        for(int i=0;i<hints.length;i++){
            layout.addView(muted(hints[i],12));
            EditText e=new EditText(activity);e.setSingleLine(true);e.setTextColor(ui.text);
            e.setInputType(InputType.TYPE_CLASS_TEXT|(i==0&&hints.length==1?InputType.TYPE_TEXT_VARIATION_URI:InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
            e.setContentDescription(hints[i]);e.setText(defaults[i]);layout.addView(e);inputs.add(e);
        }
        TextView error=muted("",13);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        layout.addView(error);
        SheetDialog editing=new SheetDialog.Builder(activity).setTitle(title).setView(layout)
                .setPositiveButton(title.startsWith("Домен")?"Проверить":"Сохранить",null)
                .setNegativeButton("Отмена",null).create();
        editing.setOnShowListener(d->editing.getButton(-1).setOnClickListener(v->{
            try{
                handler.accept(inputs.stream().map(e->e.getText().toString()).toArray(String[]::new));
                editing.dismiss();
            }catch(IllegalArgumentException state){
                error.setText("Проверьте введённые данные и формат адреса.");
            }catch(RuntimeException state){
                error.setText("Не удалось сохранить настройку.");
            }
        }));
        editing.show();
    }
}
