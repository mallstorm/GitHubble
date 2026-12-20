package app.githubble.mobile.ui;

import android.app.Activity;
import android.app.Dialog;
import android.text.InputType;
import android.text.TextUtils;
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
    private final Activity activity;
    private final GitAgentUi ui;
    private final Executor executor;
    private Dialog dialog;
    private LinearLayout page, progressRow;
    private ScrollView scroll;
    private TextView status;
    private int profileLimit=12;
    private boolean mineOpen=true, catalogOpen=false, diagnosticsOpen=false;
    private String expandedProfile="";
    private boolean busy;
    private String service="", domain="api.github.com", diagnosticNote="";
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
        header.setPadding(dp(6),0,dp(10),0);
        root.addView(header,new LinearLayout.LayoutParams(-1,-2));
        TextView back=control("‹",false,dialog::dismiss);
        back.setBackgroundResource(android.R.color.transparent);
        back.setContentDescription("Назад");
        back.setTextSize(26);
        header.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout titleStack=ui.column();
        titleStack.setPadding(dp(10),0,0,0);
        header.addView(titleStack,new LinearLayout.LayoutParams(0,-2,1));
        titleStack.addView(ui.label("DNS и маршруты",18,true));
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
        page.setPadding(dp(8),dp(3),dp(8),dp(8));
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
            p.setMarginStart(dp(2));p.setMarginEnd(dp(2));row.addView(b,p);
        }
        parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    private LinearLayout group(LinearLayout parent,String title){
        LinearLayout block=ui.column();
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.bottomMargin=dp(5);parent.addView(block,p);
        if(!title.isEmpty()){
            TextView t=muted(title,12);
            t.setTypeface(null,android.graphics.Typeface.BOLD);
            t.setPadding(dp(8),dp(6),dp(8),dp(2));
            t.setAccessibilityHeading(true);block.addView(t);
        }
        return block;
    }
    private void line(LinearLayout parent,String value){
        if(value.isEmpty())return;
        TextView t=muted(value,12);t.setPadding(dp(8),dp(2),dp(8),dp(2));parent.addView(t);
    }
    /** Tight visuals, without reducing usable touch height below 48 dp. */
    private void row(LinearLayout parent,String title,String detail,Runnable click){
        row(parent,title,detail,click,"›");
    }
    private void row(LinearLayout parent,String title,String detail,Runnable click,String indicator){
        LinearLayout touch=ui.row();
        touch.setPadding(dp(8),dp(3),dp(8),dp(3));
        touch.setMinimumHeight(dp(48));
        LinearLayout words=ui.column();
        TextView label=ui.label(title,14,true);
        label.setMaxLines(2);label.setEllipsize(TextUtils.TruncateAt.END);words.addView(label);
        if(!detail.isEmpty()){
            TextView sub=muted(detail,12);
            sub.setMaxLines(1);sub.setEllipsize(TextUtils.TruncateAt.END);words.addView(sub);
        }
        touch.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        if(click!=null){
            touch.addView(muted(indicator,18));
            touch.setContentDescription(title+(detail.isEmpty()?"":". "+detail));
            touch.setEnabled(!busy);touch.setFocusable(true);
            touch.setOnClickListener(v->{if(!busy)click.run();});
            android.util.TypedValue ripple=new android.util.TypedValue();
            if(activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackground,ripple,true)
                    &&ripple.resourceId!=0)touch.setBackgroundResource(ripple.resourceId);
        }
        parent.addView(touch,new LinearLayout.LayoutParams(-1,-2));
        View separator=new View(activity);separator.setBackgroundColor(ui.line);
        LinearLayout.LayoutParams rule=new LinearLayout.LayoutParams(-1,dp(1));rule.setMarginStart(dp(8));
        parent.addView(separator,rule);
    }
    private void action(LinearLayout parent,String title,Runnable click){row(parent,title,"",click);}
    private void render(boolean top){
        if(!showing())return;
        int y=top?0:scroll.getScrollY();
        progressRow.setVisibility(busy?View.VISIBLE:View.GONE);
        page.removeAllViews();
        DnsSettings cfg=AiNetwork.dnsSettings();
        DnsRegistrySnapshot registry=AiNetwork.dnsProfiles();
        overview(cfg);
        LinearLayout mine=section("Мои DNS",registry.getLocalProfiles().size()+" · Свои профили",mineOpen,
                ()->{mineOpen=!mineOpen;render(false);});
        if(mineOpen) profiles(mine,registry,cfg,false);
        LinearLayout catalog=section("Каталог",registry.getRemoteProfiles().size()+" · Готовые профили",catalogOpen,
                ()->{catalogOpen=!catalogOpen;render(false);});
        if(catalogOpen) profiles(catalog,registry,cfg,true);
        DnsRoutingSnapshot snapshot=AiNetwork.dnsRoutes();
        LinearLayout diagnostic=section("Диагностика",networkName(snapshot.getNetworkKey())+" · По сервисам и доменам",diagnosticsOpen,
                ()->{diagnosticsOpen=!diagnosticsOpen;render(false);});
        if(diagnosticsOpen) diagnostics(diagnostic);
        scroll.post(()->scroll.scrollTo(0,y));
    }
    private LinearLayout section(String title,String hint,boolean open,Runnable toggle){
        LinearLayout box=ui.column();
        box.setPadding(dp(4),0,dp(4),open?dp(4):0);
        box.setBackground(ui.shape(mix(ui.background,ui.primary,.04f),12,ui.line));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.bottomMargin=dp(6);page.addView(box,p);
        if(toggle!=null)row(box,title,hint,toggle,open?"⌄":"›");
        else{
            TextView label=ui.label(title,15,true);
            label.setPadding(dp(8),dp(8),dp(8),dp(2));label.setAccessibilityHeading(true);
            box.addView(label);
        }
        return box;
    }
    private void overview(DnsSettings cfg){
        LinearLayout modeGroup=section("Текущий DNS","",true,null);
        int mode=0;for(int i=0;i<MODES.length;i++)if(MODES[i].equals(cfg.getMode()))mode=i;
        line(modeGroup,"Режим DNS");
        buttons(modeGroup,MODE_TITLES,mode,i->chooseMode(cfg,i));
        if(mode==0)line(modeGroup,"Активен системный DNS · только в GitHubble");
        if(mode==1)line(modeGroup,"Smart выбирает DNS автоматически. Резерв — системный DNS.");
        if(mode>=2)row(modeGroup,"Активный адрес",cfg.getEndpoint(),()->chooseMode(cfg,"dot".equals(cfg.getMode())?3:2));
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

    private void profiles(LinearLayout list,DnsRegistrySnapshot registry,DnsSettings settings,boolean remote){
        if(!remote)row(list,"Добавить свой профиль","DoH или DoT",()->profileForm(null));
        else{
            String state=registry.getRemoteUrl().isBlank()?"Отключён":
                    registry.getLastError()!=null&&!registry.getLastError().isBlank()?"Не обновился":
                    registry.getLastUpdatedAt()>0?"Обновлён "+formatTime(registry.getLastUpdatedAt()):"Не загружен";
            row(list,"Источник каталога",state,()->catalogueDetails(registry));
        }
        List<DnsProfile> items=remote?registry.getRemoteProfiles():registry.getLocalProfiles();
        if(items.isEmpty())line(list,"Нет профилей");
        int shown=remote?Math.min(profileLimit,items.size()):items.size();
        for(int i=0;i<shown;i++){
            DnsProfile p=items.get(i);
            boolean active=p.getMode().equals(settings.getMode())&&p.getEndpoint().equals(settings.getEndpoint());
            boolean expanded=p.getId().equals(expandedProfile);
            String subtitle=p.getMode().toUpperCase(Locale.ROOT)+(active?" · Применён":"")+(p.getEnabled()?"":" · Выключен в Smart");
            row(list,p.getName(),subtitle,()->{expandedProfile=expanded?"":p.getId();render(false);},expanded?"⌄":"›");
            if(expanded){
                line(list,p.getEndpoint());
                buttons(list,new String[]{"Проверить этот DNS","Применить"},-1,which->{
                    if(busy)return;
                    if(which==0) checkProfile(p);else applyProfile(p);
                });
                row(list,"Параметры профиля","Домены и сервисы в Smart",()->profileDetails(p));
            }
        }
        if(shown<items.size())action(list,"Показать ещё ("+(items.size()-shown)+")",()->{profileLimit+=12;render(false);});
    }
    private void applyProfile(DnsProfile p){
        try{
            // Pin mode and address only. Catalogue domain rules apply in Smart mode.
            saveMode(p.getMode(),p.getEndpoint());
            render(true);
            android.widget.Toast.makeText(activity,"DNS применён: "+p.getName(),android.widget.Toast.LENGTH_SHORT).show();
        }catch(IllegalArgumentException ex){problem("Не удалось применить адрес DNS");}
    }
    private void checkProfile(DnsProfile p){
        async("Проверка "+p.getName()+"…",()->AiNetwork.dnsProbeResolver(p.getMode(),p.getEndpoint(),"api.github.com"),r->{
            String result=(r.getOk()?"DNS ответил":"DNS не прошёл проверку")+" · "+r.getLatencyMs()+" мс"
                    +"\nКонтрольный домен: "+r.getHostname();
            if(r.getOk()){
                List<String> values=r.getAddresses();
                result+="\n"+String.join(" · ",values.subList(0,Math.min(6,values.size())));
            }else if(r.getError()!=null)result+="\n"+safeReason(r.getError());
            SheetDialog.Builder details=new SheetDialog.Builder(activity).setTitle(p.getName())
                    .setMessage(result+"\nТекущий DNS не изменён.").setNegativeButton("Закрыть",null);
            if(r.getOk())details.setPositiveButton("Применить",(d,w)->applyProfile(p));
            details.show();
        });
    }
    private void catalogueDetails(DnsRegistrySnapshot registry){
        String safe=registry.getRemoteUrl().split("[?#]",2)[0];
        SheetDialog.Builder sheet=new SheetDialog.Builder(activity).setTitle("Источник каталога")
                .setMessage(safe.isBlank()?"Каталог отключён":safe).setNegativeButton("Закрыть",null)
                .setPositiveButton("Изменить",(d,w)->fields("Источник каталога DNS",
                    new String[]{"HTTPS URL. Пустое поле отключит каталог."},new String[]{registry.getRemoteUrl()},v->refreshRegistry(v[0])));
        if(!safe.isBlank())sheet.setNeutralButton("Обновить",(d,w)->refreshRegistry(registry.getRemoteUrl()));
        sheet.show();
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

    private void diagnostics(LinearLayout parent){
        DnsRoutingSnapshot snapshot=AiNetwork.dnsRoutes();
        Map<String,List<DnsRouteView>> routes=routesByService(snapshot);
        LinearLayout checks=group(parent,"DNS · TLS · HTTPS");
        if(!diagnosticNote.isEmpty())line(checks,diagnosticNote);
        row(checks,service.isEmpty()?"Все сервисы":serviceName(service),"Сервис для проверки",()->servicePicker(routes));
        action(checks,service.isEmpty()?"Проверить маршруты":"Проверить этот сервис",()->
            async("Проверка маршрутов…",()->AiNetwork.sweepDns(service),
                complete->diagnosticNote=complete?"Проверено "+formatTime(System.currentTimeMillis()):"Лимит времени · результаты неполные"));
        row(checks,"Проверить домен",probe==null?"Только DNS":probe.getHostname()+" · "+(probe.getOk()?"OK":"Ошибка")+" · "+probe.getLatencyMs()+" мс",
                ()->{if(probe==null)domainForm();else showProbe();});
        if("offline".equals(snapshot.getNetworkKey()))line(checks,"Нет подключения к сети");
        if(routes.isEmpty())line(checks,"Нет профилей для проверки");
        if(!service.isEmpty()&&routes.containsKey(service))routeRows(parent,routes.get(service));
        else if(service.isEmpty()&&!routes.isEmpty()){
            LinearLayout list=group(parent,"Результаты по сервисам");
            for(Map.Entry<String,List<DnsRouteView>> e:routes.entrySet()){
                DnsRouteView r=preferred(e.getValue());
                row(list,serviceName(e.getKey()),r==null?"Нет данных":routeLabel(r),()->{service=e.getKey();render(false);});
            }
        }
        line(parent,"Проверка сети, не подписки или доступа к модели.");
    }
    private void domainForm(){
        fields("Домен для DNS-проверки",new String[]{"Имя без https:// и пути"},new String[]{domain},v->{
            domain=v[0].trim();if(domain.isBlank())throw new IllegalArgumentException("Введите домен");
            async("Проверка DNS…",()->AiNetwork.dnsProbe(domain),r->{probe=r;showProbe();});
        });
    }
    private void showProbe(){
        if(probe==null){domainForm();return;}
        String result=probe.getHostname()+" · "+(probe.getOk()?"Разрешён":"Не разрешён")+" · "+probe.getLatencyMs()+" мс";
        if(!probe.getEndpoint().isBlank())result+="\nDNS: "+probe.getEndpoint();
        if(probe.getOk()){
            List<String> values=probe.getAddresses();result+="\n"+String.join("  ·  ",values.subList(0,Math.min(6,values.size())));
        }else result+="\nНет подходящего публичного адреса. Проверьте домен и настройки DNS.";
        new SheetDialog.Builder(activity).setTitle("DNS-проверка домена").setMessage(result)
                .setPositiveButton("Закрыть",null).setNeutralButton("Новый домен",(d,w)->domainForm()).show();
    }
    private void routeRows(LinearLayout parent,List<DnsRouteView> rows){
        LinearLayout list=group(parent,"Кандидаты DNS");
        int count=Math.min(8,rows.size());
        for(int i=0;i<count;i++){
            DnsRouteView r=rows.get(i);
            row(list,r.getProfileName(),routeState(r)+" · DNS "+ms(r.getDnsMs()),()->routeDetails(r));
        }
        if(rows.size()>count)line(list,"Показано "+count+" из "+rows.size()+" кандидатов");
    }
    private void routeDetails(DnsRouteView r){
        String details=routeState(r)+"\nСреднее: DNS "+ms(r.getDnsMs())+" · TLS "+ms(r.getTlsMs())+" · HTTPS "+ms(r.getHttpMs());
        if(r.getSuccessRate()!=null)details+="\nУспешных наблюдений: "+Math.round(r.getSuccessRate()*100)+"%";
        if(r.getLastError()!=null)details+="\n"+safeReason(r.getLastError());
        new SheetDialog.Builder(activity).setTitle(r.getProfileName()).setMessage(details)
                .setPositiveButton("Закрыть",null).show();
    }
    private void servicePicker(Map<String,List<DnsRouteView>> routes){
        List<String> ids=new ArrayList<>();ids.add("");ids.addAll(routes.keySet());
        String[] labels=ids.stream().map(id->id.isEmpty()?"Все сервисы":serviceName(id)).toArray(String[]::new);
        new SheetDialog.Builder(activity).setTitle("Сервис для диагностики").setItems(labels,(d,i)->{service=ids.get(i);render(false);})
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
