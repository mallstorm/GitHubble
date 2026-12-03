package app.githubble.mobile.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.app.DatePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.widget.FrameLayout;
import android.widget.PopupMenu;
import android.widget.Toast;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;
import app.githubble.mobile.controller.CommitDetailController;
import app.githubble.mobile.R;

/** Native GitHubble activity timeline. All values come from the available GitHub feed. */
public final class ActivityScreen {
    public interface BuildListener { void onBuilds(long[] startedAt,int running); }

    public interface Actions {
        void openEvent(JSONObject event);
        void refresh();
        int accountCount();
        boolean allAccounts();
        void setAllAccounts(boolean on);
        void openGitHubNotifications();
        void openBuilds();
        void openRepository(String repository);
        /** Starts a live counter of builds; called on the UI thread until the screen is left. */
        void watchBuilds(BuildListener listener);
        void loadCommit(String repository,String sha,Consumer<CommitDetailController.Detail> done,Consumer<String> failed);
        /** PR ("PR") or issue ("Issues") details: the API object, plus a "files" array for PRs. */
        void loadDetail(String repository,String category,int number,Consumer<JSONObject> done,Consumer<String> failed);
    }

    private static final int PERIOD_ALL=0,PERIOD_TODAY=1,PERIOD_YESTERDAY=2,PERIOD_WEEK=3,PERIOD_MONTH=4,PERIOD_DAY=5;
    private static final int GREEN_ADD=0xFF2E9E4F,RED_DEL=0xFFD64545,BUILD_TINT=0xFF2A8FBD;

    private final Activity activity;
    private final LinearLayout content;
    private final Actions actions;
    private final int card, textColor, muted, green, border, subtle;
    private final boolean dark;
    private LinearLayout feedHost;
    private LinearLayout statsHost;
        private TextView periodButton;
    private TextView feedTitle;
    private String selected="Все";
    private int period=PERIOD_TODAY;
    private LocalDate pickedDay=LocalDate.now();
    private long[] buildStarts=new long[0];
    private int buildsRunning=0;
    private List<JSONObject> feed = new ArrayList<>();
    private int visibleEvents=40;
    private final Set<String> expanded=new HashSet<>();
    private final Map<String,CommitDetailController.Detail> commitCache=new HashMap<>();
    private final Map<String,JSONObject> detailCache=new HashMap<>();
    private final android.os.Handler ui=new android.os.Handler(android.os.Looper.getMainLooper());

    public ActivityScreen(Activity activity, LinearLayout content, Actions actions,
                          int card,int textColor,int muted,int green,int border,int subtle,boolean dark) {
        this.activity=activity;
        this.content=content;
        this.actions=actions;
        this.card=card;
        this.textColor=textColor;
        this.muted=muted;
        this.green=green;
        this.border=border;
        this.subtle=subtle;
        this.dark=dark;
    }

    public void render(List<JSONObject> initial, String initialStatus) {
        LinearLayout hero=horizontal(Gravity.CENTER_VERTICAL);
        hero.setPadding(dp(11),dp(12),dp(9),dp(12));
        hero.setBackground(round(mix(card,green,dark?.11f:.035f),17,border,1));
        ImageView bell=icon(R.drawable.ic_bell,Color.WHITE);
        bell.setPadding(dp(16),dp(16),dp(16),dp(16));
        bell.setBackground(round(green,14,0,0));
        hero.addView(bell,new LinearLayout.LayoutParams(dp(57),dp(57)));
        LinearLayout titleBlock=vertical();
        titleBlock.setPadding(dp(11),0,0,0);
        TextView title=label("Активность GitHub",19,true,textColor);
        TextView subtitle=label("Уведомления GitHub: упоминания, ревью, сборки",11,false,muted);
        subtitle.setMaxLines(2);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        titleBlock.addView(title);
        titleBlock.addView(subtitle);
        hero.addView(titleBlock,new LinearLayout.LayoutParams(0,-2,1));
        TextView more=label("›",25,false,muted);
        more.setGravity(Gravity.CENTER);
        hero.addView(more,new LinearLayout.LayoutParams(dp(24),dp(48)));
        hero.setContentDescription("Открыть уведомления GitHub");
        hero.setOnClickListener(v->actions.openGitHubNotifications());
        add(hero,0,dp(9));

        statsHost=vertical();
        add(statsHost,0,dp(10));

        LinearLayout header=horizontal(Gravity.CENTER_VERTICAL);
        feedTitle=label("Лента",17,true,textColor);
        header.addView(feedTitle,new LinearLayout.LayoutParams(0,-2,1));
        if(actions.accountCount()>1){
            final boolean all=actions.allAccounts();
            TextView accounts=label(all?"Все акк.":"1 акк.",12,true,all?green:muted);
            accounts.setGravity(Gravity.CENTER);
            accounts.setPadding(dp(10),0,dp(10),0);
            accounts.setBackground(round(all?mix(card,green,dark?.16f:.09f):mix(card,border,.35f),14,0,0));
            accounts.setContentDescription(all?"Показаны все аккаунты":"Показан один аккаунт");
            accounts.setOnClickListener(v->actions.setAllAccounts(!all));
            LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-2,dp(38));
            ap.setMargins(0,0,dp(6),0);
            header.addView(accounts,ap);
        }
        periodButton=label(periodLabel()+"  ▾",13,true,green);
        periodButton.setGravity(Gravity.CENTER);
        periodButton.setPadding(dp(12),0,dp(12),0);
        periodButton.setBackground(round(mix(card,green,dark?.16f:.09f),14,0,0));
        periodButton.setContentDescription("Период ленты");
        periodButton.setOnClickListener(v->showPeriodMenu());
        header.addView(periodButton,new LinearLayout.LayoutParams(-2,dp(38)));
        add(header,0,dp(4));

        feedHost=vertical();
        add(feedHost,0,0);
        setFeed(initial);
        actions.watchBuilds((starts,running)->{
            buildStarts=starts==null?new long[0]:starts;
            buildsRunning=running;
            drawStats();
        });
    }

    /** The status line was removed from the screen; kept so callers stay simple. */
    public void setStatus(String value) {}

    public void setFeed(List<JSONObject> fresh){
        this.feed=fresh==null?new ArrayList<>():new ArrayList<>(fresh);
        visibleEvents=40;
        drawStats();
        drawTimeline();
    }

    /** Kept for callers; the ranked list no longer lives on this screen. */
    public void setRankedRepositories(List<JSONObject> ranked){}

    private String periodLabel(){
        switch(period){
            case PERIOD_TODAY: return "Сегодня";
            case PERIOD_YESTERDAY: return "Вчера";
            case PERIOD_WEEK: return "7 дней";
            case PERIOD_MONTH: return "30 дней";
            case PERIOD_DAY: return pickedDay.format(DateTimeFormatter.ofPattern("d MMM yyyy",new Locale("ru")));
            default: return "Весь период";
        }
    }

    private void showPeriodMenu(){
        PopupMenu menu=new PopupMenu(activity,periodButton);
        menu.getMenu().add(0,PERIOD_ALL,0,"Весь период");
        menu.getMenu().add(0,PERIOD_TODAY,1,"Сегодня");
        menu.getMenu().add(0,PERIOD_YESTERDAY,2,"Вчера");
        menu.getMenu().add(0,PERIOD_WEEK,3,"Последние 7 дней");
        menu.getMenu().add(0,PERIOD_MONTH,4,"Последние 30 дней");
        menu.getMenu().add(0,PERIOD_DAY,5,"Выбрать день…");
        menu.setOnMenuItemClickListener(item->{
            int id=item.getItemId();
            if(id==PERIOD_DAY){
                LocalDate base=period==PERIOD_DAY?pickedDay:LocalDate.now();
                DatePickerDialog dialog=new DatePickerDialog(activity,(view,y,m,d)->{
                    pickedDay=LocalDate.of(y,m+1,d);
                    applyPeriod(PERIOD_DAY);
                },base.getYear(),base.getMonthValue()-1,base.getDayOfMonth());
                dialog.getDatePicker().setMaxDate(System.currentTimeMillis());
                dialog.show();
            }else applyPeriod(id);
            return true;
        });
        menu.show();
    }

    private void applyPeriod(int value){
        period=value;
        visibleEvents=40;
        periodButton.setText(periodLabel()+"  ▾");
        drawStats();
        drawTimeline();
    }

    private boolean inPeriod(JSONObject event){
        return inPeriodDay(localDay(event));
    }

    private String periodCaption(){
        switch(period){
            case PERIOD_TODAY: return "событий сегодня";
            case PERIOD_YESTERDAY: return "событий вчера";
            case PERIOD_WEEK: return "событий за 7 дней";
            case PERIOD_MONTH: return "событий за 30 дней";
            case PERIOD_DAY: return "событий за "+pickedDay.format(DateTimeFormatter.ofPattern("d MMM",new Locale("ru")));
            default: return "событий за всё время";
        }
    }

    private boolean singleDayPeriod(){
        return period==PERIOD_TODAY||period==PERIOD_YESTERDAY||period==PERIOD_DAY;
    }

    private boolean inPeriodDay(LocalDate day){
        if(period==PERIOD_ALL)return true;
        LocalDate today=LocalDate.now();
        switch(period){
            case PERIOD_TODAY: return day.equals(today);
            case PERIOD_YESTERDAY: return day.equals(today.minusDays(1));
            case PERIOD_WEEK: return !day.isBefore(today.minusDays(6));
            case PERIOD_MONTH: return !day.isBefore(today.minusDays(29));
            case PERIOD_DAY: return day.equals(pickedDay);
            default: return true;
        }
    }

    private void select(String filter){
        selected=selected.equals(filter)?"Все":filter;
        visibleEvents=40;
        drawStats();
        drawTimeline();
    }

    private void drawStats(){
        if(statsHost==null)return;
        statsHost.removeAllViews();
        int today=0,pr=0,issues=0,discussions=0,releases=0,commits=0;
        for(JSONObject event:feed){
            if(!inPeriod(event))continue;
            today++;
            String kind=category(event);
            if("PR".equals(kind))pr++;
            else if("Issues".equals(kind))issues++;
            else if("Обсуждения".equals(kind))discussions++;
            else if("Релизы".equals(kind))releases++;
            else if("Коммиты".equals(kind))commits++;
        }
        LinearLayout row=horizontal(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(5),dp(6),dp(5),dp(6));
        row.setBackground(round(card,16,border,1));
        LinearLayout total=vertical();
        total.setGravity(Gravity.CENTER);
        total.setPadding(dp(4),dp(4),dp(4),dp(4));
        TextView number=label(Integer.toString(today),24,true,green);
        number.setGravity(Gravity.CENTER);
        total.addView(number);
        TextView caption=label(periodCaption(),9,false,muted);
        caption.setGravity(Gravity.CENTER);
        caption.setMaxLines(2);
        total.addView(caption);
        total.setContentDescription("Все события: "+today+", "+periodCaption());
        total.setOnClickListener(v->{selected="Все";visibleEvents=40;drawStats();drawTimeline();});
        row.addView(total,new LinearLayout.LayoutParams(0,-1,1.25f));
        View divider=new View(activity);
        divider.setBackgroundColor(border);
        LinearLayout.LayoutParams dv=new LinearLayout.LayoutParams(dp(1),dp(43));
        dv.setMargins(dp(2),0,dp(2),0);
        row.addView(divider,dv);
        tile(row,R.drawable.ic_pull_request,pr,"PR","PR",tint("PR"),0);
        tile(row,R.drawable.ic_issue,issues,"Issues","Issues",tint("Issues"),0);
        tile(row,R.drawable.ic_discussion,discussions,"Темы","Обсуждения",tint("Обсуждения"),0);
        tile(row,R.drawable.ic_release,releases,"Релизы","Релизы",tint("Релизы"),0);
        tile(row,R.drawable.ic_repository,commits,"Коммиты","Коммиты",tint("Коммиты"),0);
        tile(row,R.drawable.ic_android,buildsInPeriod(),"Сборки","Сборки",BUILD_TINT,buildsRunning);
        statsHost.addView(row,new LinearLayout.LayoutParams(-1,dp(78)));
    }

    private int buildsInPeriod(){
        int n=0;
        for(long at:buildStarts){
            LocalDate day=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate();
            if(inPeriodDay(day))n++;
        }
        return n;
    }

    private void tile(LinearLayout host,int drawable,int value,String name,String filter,int tint,int badge){
        boolean active=filter.equals(selected);
        LinearLayout cell=vertical();
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(dp(1),dp(4),dp(1),dp(4));
        if(active)cell.setBackground(round(mix(card,tint,dark?.24f:.14f),12,tint,1));
        FrameLayout iconBox=new FrameLayout(activity);
        ImageView image=icon(drawable,tint);
        iconBox.addView(image,new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));
        if(badge>0){
            TextView dot=label(badge>9?"9+":Integer.toString(badge),9,true,Color.WHITE);
            dot.setGravity(Gravity.CENTER);
            dot.setBackground(round(0xFFE5484D,9,0,0));
            FrameLayout.LayoutParams badgeLp=new FrameLayout.LayoutParams(dp(16),dp(16),Gravity.TOP|Gravity.END);
            iconBox.addView(dot,badgeLp);
        }
        cell.addView(iconBox,new LinearLayout.LayoutParams(dp(30),dp(22)));
        TextView count=label(Integer.toString(value),13,true,textColor);
        count.setGravity(Gravity.CENTER);
        cell.addView(count);
        TextView caption2=label("Сборки".equals(name)?"Сборки ↗":name,10,false,muted);
        caption2.setSingleLine(true);
        caption2.setEllipsize(TextUtils.TruncateAt.END);
        caption2.setGravity(Gravity.CENTER);
        cell.addView(caption2);
        cell.setContentDescription(name+", "+periodLabel()+": "+value+("Сборки".equals(name)&&badge>0?", идут сейчас: "+badge:""));
        cell.setOnClickListener(v->{
            if("Сборки".equals(filter)){actions.openBuilds();return;}
            select(filter);
        });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,1);
        lp.setMargins(dp(1),0,dp(1),0);
        host.addView(cell,lp);
    }

    private int tint(String kind){
        return "PR".equals(kind)?0xFF367EE2:"Issues".equals(kind)?0xFFDF455B:
                "Обсуждения".equals(kind)?0xFF8C50D7:"Релизы".equals(kind)?0xFFE98830:green;
    }

    private void drawTimeline(){
        if(feedHost==null)return;
        if(feedTitle!=null)feedTitle.setText("Все".equals(selected)?"Лента":"Лента · "+selected);
        feedHost.removeAllViews();
        List<JSONObject> matching=new ArrayList<>();
        for(JSONObject event:feed)if(matches(event)&&inPeriod(event))matching.add(event);
        if(matching.isEmpty()){
            TextView empty=label(feed.isEmpty()
                    ?"Нет доступных событий. Нажмите на строку статуса, чтобы обновить, или проверьте доступ GitHub."
                    :"За выбранный период и в этой категории событий нет.",13,false,muted);
            empty.setPadding(dp(12),dp(18),dp(12),dp(18));
            empty.setBackground(round(card,14,border,1));
            feedHost.addView(empty);
            return;
        }
        LocalDate today=LocalDate.now(), yesterday=today.minusDays(1);
        Map<String,Integer> counts=new LinkedHashMap<>();
        for(JSONObject event:matching){
            String group=groupName(localDay(event),today,yesterday);
            Integer old=counts.get(group);
            counts.put(group,old==null?1:old+1);
        }
        String previous="";
        int shown=0;
        for(JSONObject event:matching){
            if(shown++>=visibleEvents)break;
            String group=groupName(localDay(event),today,yesterday);
            if(!group.equals(previous)&&singleDayPeriod())previous=group;
            else if(!group.equals(previous)){
                previous=group;
                LinearLayout heading=horizontal(Gravity.CENTER_VERTICAL);
                heading.addView(label(group,15,true,textColor),new LinearLayout.LayoutParams(0,-2,1));
                int n=counts.get(group);
                heading.addView(label(n+" "+plural(n),12,false,muted));
                LinearLayout.LayoutParams headingP=new LinearLayout.LayoutParams(-1,-2);
                headingP.setMargins(dp(2),dp(8),dp(2),dp(7));
                feedHost.addView(heading,headingP);
            }
            addEvent(event);
        }
        if(matching.size()>visibleEvents){
            TextView more=label("Показать ещё "+(matching.size()-visibleEvents)+" событий  ›",13,true,green);
            more.setGravity(Gravity.CENTER);
            more.setBackground(round(card,13,border,1));
            more.setOnClickListener(v->{
                visibleEvents+=40;
                drawTimeline();
            });
            feedHost.addView(more,new LinearLayout.LayoutParams(-1,dp(49)));
        }
    }

    private String groupName(LocalDate date,LocalDate today,LocalDate yesterday){
        return date.equals(LocalDate.MIN)?"Без даты":date.equals(today)?"Сегодня":date.equals(yesterday)?"Вчера":
                date.getYear()==today.getYear()?date.format(DateTimeFormatter.ofPattern("d MMMM",new Locale("ru"))):
                        date.format(DateTimeFormatter.ofPattern("d MMMM yyyy",new Locale("ru")));
    }

    private String plural(int n){
        int m=n%100,d=n%10;
        if(m>=11&&m<=14)return "событий";
        if(d==1)return "событие";
        if(d>=2&&d<=4)return "события";
        return "событий";
    }

    private boolean matches(JSONObject event){
        return "Все".equals(selected)||selected.equals(category(event));
    }

    private String category(JSONObject event){
        String kind=event.optString("kind","Event");
        String type=event.optString("event_type","");
        if("Build".equals(kind)||"WorkflowRunEvent".equals(type))return "Сборки";
        if("PullRequest".equals(kind)||type.contains("PullRequest"))return "PR";
        if("Issue".equals(kind)||"IssuesEvent".equals(type)||"IssueCommentEvent".equals(type))return "Issues";
        if(type.contains("Discussion"))return "Обсуждения";
        if("ReleaseEvent".equals(type))return "Релизы";
        if("Commit".equals(kind)||"CommitEvent".equals(type)||"PushEvent".equals(type))return "Коммиты";
        return "Репозитории";
    }

    private void addEvent(JSONObject event){
        final String repo=event.optString("repo","").isEmpty()?"GitHub":event.optString("repo","");
        final String kind=category(event);
        int tint=tint(kind);
        int res= "PR".equals(kind)?R.drawable.ic_pull_request:
                "Issues".equals(kind)?R.drawable.ic_issue:
                "Обсуждения".equals(kind)?R.drawable.ic_discussion:
                "Релизы".equals(kind)?R.drawable.ic_release:
                "Сборки".equals(kind)?R.drawable.ic_android:
                "Star".equals(event.optString("event_type","").replace("WatchEvent","Star"))?R.drawable.ic_star:R.drawable.ic_repository;
        if("Сборки".equals(kind)){
            String conclusion=event.optString("conclusion","");
            if("completed".equals(event.optString("status","completed")))
                tint="success".equals(conclusion)?GREEN_ADD:"failure".equals(conclusion)?RED_DEL:0xFF7A8794;
        }
        final String key=Integer.toString(event.toString().hashCode());
        boolean open=expanded.contains(key);

        LinearLayout tile=vertical();
        tile.setBackground(round(open?mix(card,tint,dark?.12f:.05f):card,15,open?mix(border,tint,.5f):border,1));
        LinearLayout head=horizontal(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(8),dp(7),dp(4),dp(7));
        ImageView icon=icon(res,Color.WHITE);
        icon.setBackground(round(tint,20,0,0));
        icon.setPadding(dp(8),dp(8),dp(8),dp(8));
        head.addView(icon,new LinearLayout.LayoutParams(dp(34),dp(34)));
        LinearLayout description=vertical();
        description.setPadding(dp(9),0,dp(3),0);
        String owner=event.optString("account","");
        TextView project=label(owner.isEmpty()||!actions.allAccounts()?repo:repo+"  ·  @"+owner,13,true,textColor);
        project.setSingleLine(true);
        project.setEllipsize(TextUtils.TruncateAt.END);
        description.addView(project);
        String text=event.optString("title","Событие GitHub");
        if("Коммиты".equals(kind)){
            String lower=text.toLowerCase(Locale.ROOT);
            if(lower.startsWith("feat(")||lower.startsWith("feat:"))text="Реализовано · "+text;
            else if(lower.startsWith("fix(")||lower.startsWith("fix:"))text="Исправлено · "+text;
        }
        int number=event.optInt("number",0);
        if(number>0&&!text.contains("#"+number))text+="#"+number;
        TextView title=label(text,12,true,textColor);
        title.setMaxLines(open?4:2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        description.addView(title);
        String summaryText=subtitle(event,kind);
        if(!summaryText.isEmpty()&&!(open&&"Коммиты".equals(kind)||open&&"PR".equals(kind)||open&&"Issues".equals(kind))){
            TextView summary=label(summaryText,11,false,muted);
            summary.setMaxLines(1);
            summary.setEllipsize(TextUtils.TruncateAt.END);
            description.addView(summary);
        }
        head.addView(description,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout right=vertical();
        right.setGravity(Gravity.CENTER_HORIZONTAL);
        String when=timeOf(event.optString("updated_at",""));
        TextView age=label(when,11,false,muted);
        age.setGravity(Gravity.END);
        right.addView(age);
        TextView chevron=label("›",22,false,muted);
        chevron.setGravity(Gravity.CENTER);
        chevron.setRotation(open?-90f:90f);
        right.addView(chevron,new LinearLayout.LayoutParams(dp(24),dp(22)));
        head.addView(right,new LinearLayout.LayoutParams(-2,-2));
        head.setContentDescription(repo+": "+text+", "+when+(open?". Свернуть":". Развернуть"));
        tile.addView(head);

        if(open){
            LinearLayout panel=vertical();
            panel.setPadding(dp(10),0,dp(10),dp(4));
            fillDetails(panel,event,kind,repo,tint);
            tile.addView(panel);
        }
        head.setOnClickListener(v->{
            if(!expanded.remove(key))expanded.add(key);
            drawTimeline();
        });
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.setMargins(0,0,0,dp(5));
        feedHost.addView(tile,p);
    }

    private void fillDetails(LinearLayout panel,JSONObject event,String kind,String repo,int tint){
        String sha=event.optString("sha","");
        boolean commit="Коммиты".equals(kind)&&CommitDetailController.validSha(sha);
        String summary=event.optString("summary","");
        if(commit){
            LinearLayout line=horizontal(Gravity.CENTER_VERTICAL);
            line.setPadding(dp(8),dp(6),dp(6),dp(6));
            line.setBackground(round(mix(card,tint,dark?.2f:.1f),11,0,0));
            TextView code=label("</>  "+sha.substring(0,Math.min(7,sha.length())),12,true,tint);
            code.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
            line.addView(code,new LinearLayout.LayoutParams(0,-2,1));
            ImageView copy=icon(R.drawable.ic_msg_copy,muted);
            copy.setPadding(dp(6),dp(6),dp(6),dp(6));
            copy.setContentDescription("Скопировать SHA");
            copy.setOnClickListener(v->{
                ClipboardManager clipboard=(ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);
                if(clipboard!=null)clipboard.setPrimaryClip(ClipData.newPlainText("SHA",sha));
                Toast.makeText(activity,"SHA скопирован",Toast.LENGTH_SHORT).show();
            });
            line.addView(copy,new LinearLayout.LayoutParams(dp(34),dp(34)));
            panel.addView(line,new LinearLayout.LayoutParams(-1,-2));
            String author=event.optString("author","");
            if(!author.isEmpty()){
                TextView by=label("Автор: "+author,12,false,muted);
                by.setPadding(dp(2),dp(6),0,0);
                panel.addView(by);
            }
            final LinearLayout stats=vertical();
            stats.setPadding(0,dp(6),0,0);
            panel.addView(stats);
            String cacheKey=repo+"@"+sha;
            CommitDetailController.Detail cached=commitCache.get(cacheKey);
            if(cached!=null)drawCommitFiles(stats,cached);
            else{
                stats.addView(label("Загружаем изменения…",12,false,muted));
                final boolean[] finished={false};
                actions.loadCommit(repo,sha,detail->{
                    finished[0]=true;
                    commitCache.put(cacheKey,detail);
                    stats.removeAllViews();
                    try{drawCommitFiles(stats,detail);}
                    catch(Exception drawError){showLoadError(stats,String.valueOf(drawError.getMessage()));}
                },error->{
                    finished[0]=true;
                    showLoadError(stats,error);
                });
                ui.postDelayed(()->{if(!finished[0])showLoadError(stats,"нет ответа от GitHub");},40000);
            }
        }else if(("PR".equals(kind)||"Issues".equals(kind))&&event.optInt("number",0)>0){
            drawItemDetails(panel,event,kind,repo,tint);
        }else if(!summary.isEmpty()){
            TextView body=label(summary,12,false,muted);
            body.setPadding(dp(2),0,0,dp(2));
            panel.addView(body);
        }
        TextView open=label(openLabel(kind,commit)+"  ›",13,true,green);
        open.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        open.setMinHeight(dp(32));
        open.setOnClickListener(v->{if("Сборки".equals(kind))actions.openBuilds();else actions.openEvent(event);});
        panel.addView(open,new LinearLayout.LayoutParams(-1,-2));
    }

    private String subtitle(JSONObject event,String kind){
        String summary=event.optString("summary","").trim();
        if("Коммиты".equals(kind)){
            String sha=event.optString("sha","");
            StringBuilder line=new StringBuilder();
            for(String raw:summary.split("\\n")){
                String l=raw.trim();
                if(l.isEmpty()||l.startsWith("Co-Authored-By")||l.startsWith("Claude-Session")||l.startsWith("* ")&&false)continue;
                line.append(l);break;
            }
            if(line.length()==0){
                String who=event.optString("author","");
                if(!sha.isEmpty())line.append(sha.substring(0,Math.min(7,sha.length())));
                if(!who.isEmpty())line.append(line.length()>0?" · ":"").append(who);
            }
            return line.toString();
        }
        if(summary.isEmpty()){
            String who=event.optString("author","");
            return who.isEmpty()?"":who;
        }
        return summary;
    }

    private void showLoadError(LinearLayout host,String error){
        host.removeAllViews();
        host.addView(label("Не удалось загрузить: "+error,12,false,RED_DEL));
        TextView retry=label("Повторить",12,true,green);
        retry.setPadding(0,dp(6),0,dp(6));
        retry.setOnClickListener(v->drawTimeline());
        host.addView(retry);
    }

    private TextView chip(String value,int color){
        TextView c=label(value,11,true,color);
        c.setPadding(dp(8),dp(3),dp(8),dp(3));
        c.setBackground(round(mix(card,color,dark?.25f:.14f),9,0,0));
        return c;
    }

    private void drawItemDetails(LinearLayout panel,JSONObject event,String kind,String repo,int tint){
        final int number=event.optInt("number",0);
        final String summary=event.optString("summary","");
        if(!summary.isEmpty()){
            TextView body=label(summary,12,false,muted);
            body.setPadding(dp(2),0,0,dp(4));
            panel.addView(body);
        }
        final LinearLayout host=vertical();
        panel.addView(host);
        final String cacheKey=kind+"|"+repo+"#"+number;
        JSONObject cached=detailCache.get(cacheKey);
        if(cached!=null){drawItem(host,cached,kind,tint);return;}
        host.addView(label("Загружаем данные…",12,false,muted));
        final boolean[] finished={false};
        actions.loadDetail(repo,kind,number,data->{
            finished[0]=true;
            detailCache.put(cacheKey,data);
            host.removeAllViews();
            try{drawItem(host,data,kind,tint);}
            catch(Exception drawError){showLoadError(host,String.valueOf(drawError.getMessage()));}
        },error->{finished[0]=true;showLoadError(host,error);});
        ui.postDelayed(()->{if(!finished[0])showLoadError(host,"нет ответа от GitHub");},40000);
    }

    private void drawItem(LinearLayout host,JSONObject data,String kind,int tint){
        String state=data.optString("state","");
        boolean merged=data.optBoolean("merged",false)||!data.isNull("merged_at")&&!data.optString("merged_at","").isEmpty();
        boolean draft=data.optBoolean("draft",false);
        String stateText=merged?"Слит":draft?"Черновик":"open".equals(state)?"Открыт":"Закрыт";
        int stateColor=merged?0xFF8250DF:draft?0xFF7A8794:"open".equals(state)?GREEN_ADD:RED_DEL;
        LinearLayout chips=horizontal(Gravity.CENTER_VERTICAL);
        chips.addView(chip(stateText,stateColor));
        JSONObject head=data.optJSONObject("head"),base=data.optJSONObject("base");
        if(head!=null&&base!=null){
            TextView branch=chip(head.optString("ref","?")+"  →  "+base.optString("ref","?"),tint);
            branch.setSingleLine(true);
            branch.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,-2,1);
            bp.setMargins(dp(8),0,0,0);
            chips.addView(branch,bp);
        }
        host.addView(chips,new LinearLayout.LayoutParams(-1,-2));
        String title=data.optString("title","");
        if(!title.isEmpty()){
            TextView t=label(title,13,true,textColor);
            t.setPadding(dp(2),dp(6),0,0);
            host.addView(t);
        }
        JSONObject user=data.optJSONObject("user");
        String who=user==null?"":user.optString("login","");
        int comments=data.optInt("comments",0)+data.optInt("review_comments",0);
        StringBuilder meta=new StringBuilder();
        if(!who.isEmpty())meta.append("Автор: ").append(who);
        if(comments>0)meta.append(meta.length()>0?" · ":"").append(comments).append(" комм.");
        JSONArray labels=data.optJSONArray("labels");
        if(labels!=null&&labels.length()>0){
            StringBuilder names=new StringBuilder();
            for(int i=0;i<labels.length()&&i<4;i++){
                JSONObject l=labels.optJSONObject(i);
                if(l!=null)names.append(names.length()>0?", ":"").append(l.optString("name",""));
            }
            if(names.length()>0)meta.append(meta.length()>0?" · ":"").append(names);
        }
        if(meta.length()>0){
            TextView m=label(meta.toString(),12,false,muted);
            m.setPadding(dp(2),dp(4),0,0);
            host.addView(m);
        }
        String body=data.optString("body","").trim();
        int cut=body.indexOf("\n---");
        if(cut>=0)body=body.substring(0,cut).trim();
        if(body.isEmpty()||"null".equals(body)){}
        else{
            if(body.length()>160)body=body.substring(0,160)+"…";
            TextView b=label(body,12,false,muted);
            b.setMaxLines(2);
            b.setEllipsize(TextUtils.TruncateAt.END);
            b.setPadding(dp(2),dp(6),0,0);
            host.addView(b);
        }
        if(data.has("changed_files")||data.has("additions")){
            LinearLayout sum=horizontal(Gravity.CENTER_VERTICAL);
            sum.setPadding(0,dp(6),0,dp(1));
            sum.addView(label("+"+data.optInt("additions",0)+" добавлено",12,true,GREEN_ADD),new LinearLayout.LayoutParams(0,-2,1));
            sum.addView(label("−"+data.optInt("deletions",0)+" удалено",12,true,RED_DEL),new LinearLayout.LayoutParams(0,-2,1));
            int n=data.optInt("changed_files",0);
            sum.addView(label(n+" "+filesWord(n),12,true,textColor));
            host.addView(sum,new LinearLayout.LayoutParams(-1,-2));
        }
        JSONArray files=data.optJSONArray("files");
        if(files!=null){
            int max=Math.min(8,files.length());
            for(int i=0;i<max;i++){
                JSONObject f=files.optJSONObject(i);
                if(f!=null)fileRow(host,f);
            }
            int total=data.optInt("changed_files",files.length());
            if(total>max)host.addView(label("и ещё "+(total-max)+" "+filesWord(total-max),11,false,muted));
        }
    }

    private void fileRow(LinearLayout host,JSONObject f){
        String status=f.optString("status","modified");
        String glyph="added".equals(status)?"+":"removed".equals(status)?"−":"renamed".equals(status)?"→":"~";
        int gc="added".equals(status)?GREEN_ADD:"removed".equals(status)?RED_DEL:"renamed".equals(status)?0xFF367EE2:0xFFE98830;
        LinearLayout row=horizontal(Gravity.CENTER_VERTICAL);
        row.setPadding(0,dp(3),0,dp(3));
        TextView g=label(glyph,12,true,gc);
        g.setGravity(Gravity.CENTER);
        g.setBackground(round(mix(card,gc,.18f),9,0,0));
        row.addView(g,new LinearLayout.LayoutParams(dp(18),dp(18)));
        TextView name=label(f.optString("filename","файл"),12,false,textColor);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        name.setPadding(dp(8),0,dp(6),0);
        row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        int a=f.optInt("additions",0),d=f.optInt("deletions",0);
        row.addView(label(a==0&&d==0?status:("+"+a+" −"+d),11,true,a==0&&d==0?muted:(a>=d?GREEN_ADD:RED_DEL)));
        View line=new View(activity);
        line.setBackgroundColor(mix(card,border,.7f));
        host.addView(row,new LinearLayout.LayoutParams(-1,-2));
        host.addView(line,new LinearLayout.LayoutParams(-1,1));
    }

    private String openLabel(String kind,boolean commit){
        if(commit)return "Открыть коммит";
        if("PR".equals(kind))return "Открыть Pull Request";
        if("Issues".equals(kind))return "Открыть Issue";
        if("Обсуждения".equals(kind))return "Открыть обсуждение";
        if("Релизы".equals(kind))return "Открыть репозиторий";
        if("Сборки".equals(kind))return "Центр сборок";
        return "Открыть";
    }

    private void drawCommitFiles(LinearLayout host,CommitDetailController.Detail detail){
        JSONArray files=detail.files==null?new JSONArray():detail.files;
        int added=0,removed=0;
        JSONObject stats=detail.commit==null?null:detail.commit.optJSONObject("stats");
        if(stats!=null){added=stats.optInt("additions",0);removed=stats.optInt("deletions",0);}
        else for(int i=0;i<files.length();i++){
            JSONObject f=files.optJSONObject(i);
            if(f!=null){added+=f.optInt("additions",0);removed+=f.optInt("deletions",0);}
        }
        LinearLayout summary=horizontal(Gravity.CENTER_VERTICAL);
        TextView plus=label("+"+added+" добавлено",12,true,GREEN_ADD);
        TextView minus=label("−"+removed+" удалено",12,true,RED_DEL);
        TextView count=label(files.length()+" "+filesWord(files.length()),12,true,textColor);
        summary.addView(plus,new LinearLayout.LayoutParams(0,-2,1));
        summary.addView(minus,new LinearLayout.LayoutParams(0,-2,1));
        summary.addView(count);
        host.addView(summary,new LinearLayout.LayoutParams(-1,-2));
        int max=Math.min(10,files.length());
        for(int i=0;i<max;i++){
            JSONObject f=files.optJSONObject(i);
            if(f==null)continue;
            fileRow(host,f);
        }
        if(files.length()>max)host.addView(label("и ещё "+(files.length()-max)+" "+filesWord(files.length()-max),11,false,muted));
        if(detail.partial&&!detail.warning.isEmpty())host.addView(label(detail.warning,11,false,muted));
    }

    private String filesWord(int n){
        int m=n%100,d=n%10;
        if(m>=11&&m<=14)return "файлов";
        if(d==1)return "файл";
        if(d>=2&&d<=4)return "файла";
        return "файлов";
    }

    private String timeOf(String iso){
        try{
            java.time.ZonedDateTime time=Instant.parse(iso).atZone(ZoneId.systemDefault());
            return time.format(DateTimeFormatter.ofPattern("HH:mm"));
        }catch(Exception ignored){return "";}
    }

    private LocalDate localDay(JSONObject event){
        try{return Instant.parse(event.optString("updated_at",""))
                .atZone(ZoneId.systemDefault()).toLocalDate();}
        catch(Exception ignored){return LocalDate.MIN;}
    }

    private String relativeTime(String iso){
        try{
            long diff=System.currentTimeMillis()-Instant.parse(iso).toEpochMilli();
            if(diff<0)return "недавно";
            long minutes=diff/60000;
            if(minutes<1)return "только что";
            if(minutes<60)return minutes+" мин назад";
            if(minutes<1440)return (minutes/60)+" ч назад";
            if(minutes<2880)return "вчера, "+Instant.parse(iso)
                    .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"));
            return Instant.parse(iso).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));
        }catch(Exception ignored){return "дата неизвестна";}
    }

    private ImageView icon(int drawable,int tint){
        ImageView icon=new ImageView(activity);
        icon.setImageResource(drawable);
        icon.setColorFilter(tint);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        return icon;
    }
    private TextView label(String value,int size,boolean bold,int color){
        TextView t=new TextView(activity);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if(bold)t.setTypeface(null,Typeface.BOLD);
        return t;
    }
    private LinearLayout horizontal(int gravity){
        LinearLayout row=new LinearLayout(activity);
        row.setGravity(gravity);
        return row;
    }
    private LinearLayout vertical(){
        LinearLayout col=new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        return col;
    }
    private GradientDrawable round(int fill,int radius,int stroke,int width){
        GradientDrawable d=new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(DesignSystem.radius(radius)));
        if(width>0)d.setStroke(dp(width),stroke);
        return d;
    }
    private int mix(int base,int accent,float w){return app.githubble.mobile.util.Colors.mix(base,accent,w);}
    private void add(View view,int height,int bottomMargin) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,height==0?-2:height);
        p.setMargins(0,0,0,bottomMargin);
        content.addView(view,p);
    }
    private int dp(int value){
        return (int)(value*activity.getResources().getDisplayMetrics().density+.5f);
    }
}
