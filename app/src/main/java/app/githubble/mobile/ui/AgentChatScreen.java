package app.githubble.mobile.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import app.githubble.mobile.R;
import app.githubble.mobile.agent.AgentProjectStore;

/**
 * Native Android Views adaptation of OmniChatRoot conversation UI.
 * The GitHub engineering actions remain available under the + and overflow sheets,
 * but the main view is a conversation, never a settings dashboard.
 */
public final class AgentChatScreen {
  /** Permission level and budget left, shown in the header; set by the host activity. */
  public static volatile java.util.function.Supplier<String> headerNote;

    public interface Actions {
        /** Restart the task of the given run with its recorded context (not a loop continuation). */
        default void resumeTask(String runId){}
        void newProject();
        void createRepository();
        void attachRepository();
        void openRepository();
        void showProviderCatalog();
        void configureProvider();
        void selectProvider();
        void disconnectProvider();
        void discoverModels();
        void clearConversation();
        void startWorkflow();
        void showBuildArtifacts();
        void diagnoseBuild();
        void generateProjectCode();
        void send(String prompt, boolean agentMode);
        void showConversations();
        void openTools();
        void openAttachments();
        void openAgentSettings();
        void voiceInput(EditText input, ImageView microphone);
        void voiceSettings();
        void cancelRequest();
        void draftChanged(String draft);
        default void exportMedia(String path,String mime){}
        default void exportMarkdown(String source){}
        default void openDiff(String id){}
        default void openCode(){}
        /** -1 while the agent is idle, otherwise the number of steps of the live run (drives the badge on the code button). */
        default int codeActivity(){return -1;}
        default JSONObject activeRun(){return null;}
        /** Sends the last user message again. */
        default void retryLast(){}
        /** Replaces the user message at {@code index} with {@code text}: everything after it is dropped and the run restarts from there. */
        default void editResend(int index,long at,String text,boolean rollbackFiles){}
        /** Returns to just before the user message at {@code index}: the chat is cut there and its text goes back to the input. */
        default void rewind(int index,long at,String text,boolean rollbackFiles){}
        /** Change sets of this task: {at, applied, files, state, published}. */
        default JSONArray changeSets(){return new JSONArray();}
    }

    private final Activity activity;
    private final LinearLayout root;
    private final int background, surface, subtle, text, muted, accent, border;
    private final Actions actions;
    private final boolean dark;
    private boolean requestBusy;
    private TextView sendControl;
    private EditText inputField;
    private JSONArray lastMessages=new JSONArray();
    private boolean forceBottom;
    private final java.util.Map<String,View> retryIcons=new java.util.HashMap<>();
    private String building="";
    private String lastAgentKeyNow="";
    private ScrollView transcriptScroll;
    private LinearLayout transcript,streamed;
    private TextView newActions;
    private final java.util.Map<String,View> rendered=new java.util.LinkedHashMap<>();
    private String renderedModel="",lastPreview="";

    public AgentChatScreen(Activity activity, LinearLayout root, int background, int surface,
                           int subtle, int text, int muted, int accent, int border, Actions actions) {
        this.activity = activity;
        this.root = root;
        this.background=background;this.surface=surface;this.subtle=subtle;
        this.text=text;this.muted=muted;this.accent=accent;this.border=border;
        this.actions = actions;
        this.dark = Color.luminance(background) < .4f;
    }

    public void render(String accountLabel, AgentProjectStore.Project project, JSONArray messages,
                       int providerCount, boolean agentMode,
                       String providerLabel, String modelLabel, boolean connected,
                       String conversationTitle, boolean busy, String draft) {
        requestBusy=busy;
        root.removeAllViews();
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0,0,0,0);
        root.setBackgroundColor(this.background);

        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.HORIZONTAL);top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(4),0,dp(4),0);
        View menu=new View(activity){
            final android.graphics.Paint paint=new android.graphics.Paint(3);
            @Override protected void onDraw(android.graphics.Canvas c){
                paint.setColor(AgentChatScreen.this.text);paint.setStrokeWidth(dp(2));
                paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                float x=getWidth()/2f,y=getHeight()/2f;
                c.drawLine(x-dp(10),y-dp(6),x+dp(10),y-dp(6),paint);
                c.drawLine(x-dp(10),y,x+dp(10),y,paint);
                c.drawLine(x-dp(10),y+dp(6),x+dp(10),y+dp(6),paint);
            }
        };
        menu.setContentDescription("Список диалогов");ripple(menu);
        menu.setOnClickListener(v->actions.showConversations());
        top.addView(menu,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout.LayoutParams logoLp=new LinearLayout.LayoutParams(dp(30),dp(30));logoLp.leftMargin=dp(2);
        top.addView(new WelcomeBrainView(activity).mini(),logoLp);
        LinearLayout titleBox=new LinearLayout(activity);titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView brand=label(conversationTitle.isEmpty()?"Новый диалог":conversationTitle,16,true,this.text);
        brand.setSingleLine();brand.setEllipsize(TextUtils.TruncateAt.END);
        titleBox.addView(brand);
        String scope=project.repository.isEmpty()?(project.name.isEmpty()?"Репозиторий не выбран":project.name)
                :project.repository+" · "+project.branch;
        if(project.workspaceId!=null&&!project.workspaceId.isEmpty())scope+=" · Workspace";
        TextView sub=label(scope,12,false,muted);sub.setSingleLine();sub.setEllipsize(TextUtils.TruncateAt.END);
        titleBox.addView(sub);
        if(connected&&(!project.repository.isEmpty()||(project.workspaceId!=null&&!project.workspaceId.isEmpty()))){
            TextView disclosure=label("Данные задачи → выбранный ИИ",10,false,muted);
            disclosure.setSingleLine();disclosure.setEllipsize(TextUtils.TruncateAt.END);
            disclosure.setContentDescription("При работе с проектом нужные данные могут передаваться "+providerLabel+".");
            titleBox.addView(disclosure);
        }
        titleBox.setOnClickListener(v->actions.newProject());
        LinearLayout.LayoutParams titleLp=new LinearLayout.LayoutParams(0,-2,1);titleLp.leftMargin=dp(10);
        top.addView(titleBox,titleLp);
        final int codeColor=this.text;
        View code=new View(activity){
            final android.graphics.Paint paint=new android.graphics.Paint(3);
            @Override protected void onDraw(android.graphics.Canvas c){
                paint.setColor(codeColor);paint.setStrokeWidth(dp(2));paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeCap(android.graphics.Paint.Cap.SQUARE);paint.setStrokeJoin(android.graphics.Paint.Join.MITER);
                float x=getWidth()/2f,y=getHeight()/2f;
                android.graphics.Path left=new android.graphics.Path();
                left.moveTo(x-dp(5),y-dp(7));left.lineTo(x-dp(12),y);left.lineTo(x-dp(5),y+dp(7));c.drawPath(left,paint);
                android.graphics.Path right=new android.graphics.Path();
                right.moveTo(x+dp(5),y-dp(7));right.lineTo(x+dp(12),y);right.lineTo(x+dp(5),y+dp(7));c.drawPath(right,paint);
                c.drawLine(x+dp(2),y-dp(8),x-dp(2),y+dp(8),paint);
                int live=-1;
                try{live=actions.codeActivity();}catch(RuntimeException ignored){}
                if(live>=0){
                    android.graphics.Paint dot=new android.graphics.Paint(3);dot.setStyle(android.graphics.Paint.Style.FILL);
                    dot.setColor(accent);dot.setAlpha(pulse?255:130);
                    c.drawCircle(getWidth()-dp(11),dp(13),dp(5),dot);
                }
            }
            boolean pulse=true,polling;
            final Runnable poll=new Runnable(){@Override public void run(){if(!polling)return;pulse=!pulse;invalidate();postDelayed(this,700);}};
            @Override protected void onAttachedToWindow(){super.onAttachedToWindow();polling=true;postDelayed(poll,700);}
            @Override protected void onDetachedFromWindow(){polling=false;removeCallbacks(poll);super.onDetachedFromWindow();}
        };
        View history=new View(activity){
            final android.graphics.Paint paint=new android.graphics.Paint(3);
            @Override protected void onDraw(android.graphics.Canvas c){
                paint.setColor(codeColor);paint.setStrokeWidth(dp(2));paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                float x=getWidth()/2f,y=getHeight()/2f,r=dp(9);
                c.drawArc(new android.graphics.RectF(x-r,y-r,x+r,y+r),-60,300,false,paint);
                android.graphics.Path arrow=new android.graphics.Path();
                arrow.moveTo(x-r-dp(3),y-dp(6));arrow.lineTo(x-r+dp(1),y-dp(1));arrow.lineTo(x-r+dp(5),y-dp(7));c.drawPath(arrow,paint);
                c.drawLine(x,y-dp(5),x,y,paint);c.drawLine(x,y,x+dp(4),y+dp(3),paint);
            }
        };
        history.setContentDescription("Лента состояния: вернуться к точке диалога");ripple(history);
        history.setOnClickListener(v->showTimeline());
        top.addView(history,new LinearLayout.LayoutParams(dp(44),dp(48)));
        code.setContentDescription("Код, файлы, терминал");ripple(code);
        code.setOnClickListener(v->actions.openCode());
        top.addView(code,new LinearLayout.LayoutParams(dp(52),dp(48)));
        root.addView(top,new LinearLayout.LayoutParams(-1,dp(56)));
        View divider=separator();divider.setAlpha(.30f);
        root.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));

        rendered.clear();streamed=null;lastPreview="";renderedModel=modelLabel;
        transcriptScroll=new ScrollView(activity);transcriptScroll.setFillViewport(true);transcriptScroll.setVerticalScrollBarEnabled(false);
        transcript=new LinearLayout(activity);transcript.setOrientation(LinearLayout.VERTICAL);transcript.setPadding(dp(12),dp(13),dp(12),dp(14));
        transcriptScroll.addView(transcript);root.addView(transcriptScroll,new LinearLayout.LayoutParams(-1,0,1));
        newActions=label("Новые действия ↓",11,true,accent);newActions.setGravity(Gravity.CENTER);newActions.setMinHeight(dp(40));newActions.setVisibility(View.GONE);
        newActions.setOnClickListener(v->{transcriptScroll.fullScroll(View.FOCUS_DOWN);newActions.setVisibility(View.GONE);});root.addView(newActions);
        if(messages==null||messages.length()==0)empty(transcript,project,connected);

        LinearLayout dock=new LinearLayout(activity);
        dock.setOrientation(LinearLayout.VERTICAL);
        dock.setPadding(dp(10),dp(4),dp(10),dp(6));
        LinearLayout composer=new LinearLayout(activity);
        composer.setOrientation(LinearLayout.VERTICAL);
        composer.setPadding(dp(6),dp(2),dp(6),dp(2));
        composer.setBackground(shape(dark?0xFF253238:Color.blue(this.subtle)>Color.red(this.subtle)+12?this.subtle:0xFFF2F4F3,20,this.border,1));
        LinearLayout.LayoutParams panelParams=new LinearLayout.LayoutParams(-1,-2);
        panelParams.topMargin=dp(2);
        dock.addView(composer,panelParams);

        EditText input=new EditText(activity);inputField=input;
        input.setTextColor(this.text);
        input.setHintTextColor(this.muted);
        input.setTextSize(14);
        input.setGravity(Gravity.TOP|Gravity.START);
        input.setSingleLine(false);
        input.setMinLines(1);
        input.setMaxLines(6);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPadding(dp(10),dp(8),dp(8),dp(2));
        input.setHint("Спросить Hubble Agent");
        input.setOnClickListener(v->input.post(()->{
            android.view.inputmethod.InputMethodManager keyboard=(android.view.inputmethod.InputMethodManager)
                    activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if(keyboard!=null&&input.hasWindowFocus())keyboard.showSoftInput(input,
                    android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        }));
        input.setText(draft==null?"":draft);
        input.setSelection(input.length());
        input.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){
                actions.draftChanged(s.toString());
            }
            @Override public void afterTextChanged(Editable e){}
        });
        input.setMinimumHeight(dp(34));
        composer.addView(input,new LinearLayout.LayoutParams(-1,-2));

        LinearLayout tools=horizontal();
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.addView(glyph("+","Вложения и инструменты",actions::openAttachments,28),
                new LinearLayout.LayoutParams(dp(36),dp(36)));

        ImageView robot=icon(R.drawable.ic_omni_robot,"Агент · разрешения",0xFF2E9D68);
        robot.setOnClickListener(v->actions.openAgentSettings());
        robot.setPadding(dp(7),dp(7),dp(7),dp(7));
        tools.addView(robot,new LinearLayout.LayoutParams(dp(34),dp(34)));
        String modelTitle=connected?modelLabel+" · "+providerLabel+" ▾":"Добавить подключение ▾";
        TextView model=label(modelTitle,12,true,connected?accent:text);
        model.setSingleLine();
        model.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        model.setGravity(Gravity.CENTER_VERTICAL);
        model.setPadding(dp(8),0,dp(6),0);
        model.setOnClickListener(v->actions.selectProvider());
        model.setContentDescription("Выбрать AI: "+modelTitle);
        tools.addView(model,new LinearLayout.LayoutParams(0,dp(36),1));

        ImageView mic=icon(R.drawable.ic_mic,"Диктовка",muted);
        mic.setOnClickListener(v->actions.voiceInput(input,mic));
        mic.setOnLongClickListener(v->{actions.voiceSettings();return true;});
        mic.setPadding(dp(7),dp(7),dp(7),dp(7));
        tools.addView(mic,new LinearLayout.LayoutParams(dp(34),dp(34)));

        TextView send=glyph(busy?"■":"↑",busy?"Остановить запрос":"Отправить",null,busy?19:27);
        sendControl=send;
        send.setTextColor(busy || input.length()>0 ? Color.WHITE : this.muted);
        send.setBackground(shape(busy?0xFFC07055:input.length()>0?this.accent:this.subtle,50,0,0));
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int count,int after){}
            public void onTextChanged(CharSequence s,int st,int before,int count){
                if(!requestBusy){send.setTextColor(s.toString().trim().isEmpty()?AgentChatScreen.this.muted:Color.WHITE);
                    send.setBackground(shape(s.toString().trim().isEmpty()?AgentChatScreen.this.subtle:AgentChatScreen.this.accent,50,0,0));}
            }
            public void afterTextChanged(Editable e){}
        });
        send.setGravity(Gravity.CENTER);
        send.setOnClickListener(v->{
            if(requestBusy){actions.cancelRequest();return;}
            String value=input.getText().toString().trim();
            if(value.isEmpty())return;
            if(value.length()>4900){android.widget.Toast.makeText(activity,"Сообщение превышает 4900 символов. Разбейте его на части.",android.widget.Toast.LENGTH_LONG).show();return;}
            actions.draftChanged("");input.setText("");
            actions.send(value,true);
        });
        LinearLayout.LayoutParams sendParams=new LinearLayout.LayoutParams(dp(34),dp(34));
        sendParams.leftMargin=dp(4);
        tools.addView(send,sendParams);
        composer.addView(tools,new LinearLayout.LayoutParams(-1,dp(38)));
        root.addView(dock,new LinearLayout.LayoutParams(-1,-2));
        if(messages!=null&&messages.length()>0)refresh(messages,busy);
    }

    private void empty(LinearLayout transcript,AgentProjectStore.Project p,boolean connected){
        transcript.setPadding(0,0,0,0);
        LinearLayout panel=new LinearLayout(activity);panel.setOrientation(LinearLayout.VERTICAL);
        WelcomeBrainView art=new WelcomeBrainView(activity);
        panel.addView(art,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout caption=new LinearLayout(activity);
        caption.setOrientation(LinearLayout.VERTICAL);caption.setGravity(Gravity.CENTER_HORIZONTAL);
        caption.setPadding(dp(16),dp(6),dp(16),dp(34));
        TextView title=label("Hubble Agent",28,true,text);title.setGravity(Gravity.CENTER);
        caption.addView(title);
        TextView subtitle=label("Единое пространство для ваших моделей и GitHub-проектов",14,false,muted);
        subtitle.setGravity(Gravity.CENTER);subtitle.setPadding(0,dp(4),0,0);
        caption.addView(subtitle);
        panel.addView(caption,new LinearLayout.LayoutParams(-1,-2));
        // With the IME open, keep the composer usable and avoid overlapping the illustration.
        panel.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int height=b-t;
            art.setVisibility(height<dp(470)?View.GONE:View.VISIBLE);
            caption.setVisibility(height<dp(200)?View.GONE:View.VISIBLE);
        });
        transcript.addView(panel,new LinearLayout.LayoutParams(-1,-1));
    }

    private View message(JSONObject entry,String model){
        String role=entry.optString("role","system");
        String body=entry.optString("body","");
        boolean user="user".equals(role),system="system".equals(role);
        LinearLayout wrapper=horizontal();
        wrapper.setGravity(user?Gravity.END:Gravity.START);
        wrapper.setPadding(user?dp(28):dp(1),dp(5),user?dp(1):dp(10),dp(6));
        LinearLayout bubble=new LinearLayout(activity);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setPadding(user?dp(14):dp(5),dp(8),user?dp(14):dp(5),dp(5));
        if(user)bubble.setBackground(shape(subtle,21,Color.TRANSPARENT,0));
        else if(system)bubble.setBackground(shape(dark?0xFF272E37:Color.blue(subtle)>Color.red(subtle)+12?subtle:0xFFF1F3F5,13,Color.TRANSPARENT,0));
        if(!user){
            TextView tag=label(system?"Система":"Hubble Agent"+(model.isEmpty()?"":" · "+model),11,true,system?muted:accent);
            bubble.addView(tag);
        }
        if(user){TextView content=label(body,14,false,text);content.setTextIsSelectable(false);bubble.addView(content);}
        else new AgentMarkdownView(activity,text,muted,accent,subtle,border).selectable(false).wideTables(true).render(bubble,body);
        // Only host-authored structured events can display completed file operations.
        if(system){
            JSONArray operations=entry.optJSONArray("operations");
            for(int i=0;operations!=null&&i<operations.length();i++){
                JSONObject op=operations.optJSONObject(i);if(op!=null)fileOperation(bubble,op);
            }
        }
        JSONArray media=entry.optJSONArray("attachments");
        for(int i=0;media!=null&&i<media.length();i++){
            JSONObject item=media.optJSONObject(i);if(item==null)continue;
            try{
                java.io.File root=new java.io.File(activity.getFilesDir(),"attachments").getCanonicalFile();
                java.io.File file=new java.io.File(item.optString("path")).getCanonicalFile();
                if(!file.isFile()||!file.getPath().startsWith(root.getPath()+java.io.File.separator)||!item.optString("mime").startsWith("image/"))continue;
                android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();bounds.inJustDecodeBounds=true;
                android.graphics.BitmapFactory.decodeFile(file.getPath(),bounds);bounds.inJustDecodeBounds=false;bounds.inSampleSize=1;
                while(bounds.outWidth/bounds.inSampleSize>720||bounds.outHeight/bounds.inSampleSize>720)bounds.inSampleSize*=2;
                android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeFile(file.getPath(),bounds);if(bitmap==null)continue;
                ImageView preview=new ImageView(activity);preview.setImageBitmap(bitmap);preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                preview.setContentDescription("Изображение: "+item.optString("name"));bubble.addView(preview,new LinearLayout.LayoutParams(dp(260),dp(220)));
                String path=file.getPath(),mime=item.optString("mime","image/png");
                TextView save=label("⤓  Сохранить изображение",12,true,accent);save.setPadding(0,dp(8),0,dp(8));
                save.setOnClickListener(v->actions.exportMedia(path,mime));preview.setOnClickListener(v->{
                    ImageView full=new ImageView(activity);full.setImageBitmap(bitmap);full.setAdjustViewBounds(true);
                    new app.githubble.mobile.ui.SheetDialog.Builder(activity).setView(full).setPositiveButton("Сохранить",(d,w)->actions.exportMedia(path,mime)).setNegativeButton("Закрыть",null).show();
                });bubble.addView(save);
            }catch(Exception unavailable){/* Keep text history readable when media was removed. */}
        }
        if(!system){
            final String key=building;
            final long at=entry.optLong("at");
            final float[] touch={0,0};
            bindLongPress(bubble,touch,()->showMessageMenu(bubble,touch[0],touch[1],key,body,user,at));
            if(!user)sourcesChip(bubble,body);
        }
        wrapper.addView(bubble,new LinearLayout.LayoutParams(user?-2:-1,-2));
        return wrapper;
    }

    private void fileOperation(LinearLayout parent,JSONObject op){
        String path=op.optString("path"),kind=op.optString("kind");
        String folder=path.contains("/")?path.substring(0,path.lastIndexOf('/')):"Проект";
        TextView directory=label("📂  "+folder,11,false,muted);
        directory.setPadding(dp(2),dp(7),0,dp(2));parent.addView(directory);
        LinearLayout row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);
        TextView pencil=glyph("✎","create".equals(kind)?"Файл создан":"Файл изменён",null,18);
        pencil.setTextColor(accent);row.addView(pencil,new LinearLayout.LayoutParams(dp(26),dp(30)));
        TextView file=label(path.substring(path.lastIndexOf('/')+1),13,true,text);
        file.setSingleLine();file.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        file.setContentDescription(path);row.addView(file,new LinearLayout.LayoutParams(0,-2,1));
        int added=op.optInt("added"),removed=op.optInt("removed");
        if(op.optBoolean("approximate"))row.addView(label("≈ ",12,false,muted));
        TextView plus=label(" +"+added,12,true,0xFF2E9D68);row.addView(plus);
        TextView minus=label(" −"+removed,12,true,removed>0?0xFFE06464:muted);row.addView(minus);
        if("unchanged".equals(kind))row.addView(label(" · без изменений",10,false,muted));
        row.setContentDescription(path+" добавлено "+added+", удалено "+removed);
        parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }

    private boolean legacyTool(JSONObject entry){return entry!=null&&entry.optJSONObject("run")==null&&"system".equals(entry.optString("role"))
        &&entry.optString("body").matches("(?s)^✓\\s+(?:read_file|list_files|search_files|symbol_index)\\b.*");}
    private View legacyGroup(JSONArray entries){
        LinearLayout group=new LinearLayout(activity);group.setOrientation(LinearLayout.VERTICAL);
        TextView header=label("▸ Предыдущие действия · "+entries.length(),12,true,muted);header.setMinHeight(dp(48));header.setGravity(Gravity.CENTER_VERTICAL);group.addView(header);
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);body.setVisibility(View.GONE);group.addView(body);
        for(int i=0;i<entries.length();i++){JSONObject e=entries.optJSONObject(i);TextView row=label(e==null?"":e.optString("body"),11,false,muted);row.setPadding(dp(14),dp(4),0,dp(4));body.addView(row);}
        header.setOnClickListener(v->{boolean show=body.getVisibility()!=View.VISIBLE;body.setVisibility(show?View.VISIBLE:View.GONE);header.setText((show?"▾ ":"▸ ")+"Предыдущие действия · "+entries.length());});return group;
    }

    public void syncDraft(String value){if(inputField!=null&&!inputField.getText().toString().equals(value)){inputField.setText(value);inputField.setSelection(inputField.length());}}
    public boolean attached(){return root.isAttachedToWindow()&&transcriptScroll!=null;}
    public void refresh(JSONArray messages,boolean busy){
        requestBusy=busy;
        if(messages!=null)lastMessages=messages;
        if(sendControl!=null){sendControl.setText(busy?"■":"↑");sendControl.setContentDescription(busy?"Остановить запрос":"Отправить");
            boolean filled=inputField!=null&&!inputField.getText().toString().trim().isEmpty();
            sendControl.setTextColor(busy||filled?Color.WHITE:muted);sendControl.setBackground(shape(busy?0xFFC07055:filled?accent:subtle,50,0,0));}
        if(transcriptScroll==null||messages==null)return;
        boolean bottom=forceBottom||transcript.getHeight()-transcriptScroll.getScrollY()-transcriptScroll.getHeight()<dp(90);
        forceBottom=false;
        int oldY=transcriptScroll.getScrollY();
        if(rendered.isEmpty()&&messages.length()>0)transcript.removeAllViews();
        java.util.Set<String> keep=new java.util.HashSet<>();int position=0;String lastAgentKey="";
        JSONObject running=actions.activeRun();String entryModel="";
        int lastRun=-1;for(int k=0;k<messages.length();k++){JSONObject m=messages.optJSONObject(k);if(m!=null&&m.optJSONObject("run")!=null&&!m.optJSONObject("run").optString("id").isEmpty())lastRun=k;}
        for(int i=0;i<messages.length();i++){
            JSONObject entry=messages.optJSONObject(i);if(entry==null)continue;JSONObject run=entry.optJSONObject("run");
            if(run!=null&&run.optString("id").isEmpty())run=null;
            if(run!=null&&running!=null&&run.optString("id").equals(running.optString("id")))run=running;
            JSONArray legacy=null;
            if(run==null&&legacyTool(entry)){
                legacy=new JSONArray().put(entry);
                while(i+1<messages.length()&&legacyTool(messages.optJSONObject(i+1)))legacy.put(messages.optJSONObject(++i));
            }
            if(run!=null)entryModel=run.optString("model");
            String key=run!=null?"run:"+run.optString("id"):legacy!=null?"legacy:"+entry.optLong("at"):"message:"+i+":"+entry.optLong("at");keep.add(key);
            View view=rendered.get(key);
            if(legacy!=null&&view==null)view=legacyGroup(legacy);
            if(run!=null){if(!(view instanceof AgentRunView))view=new AgentRunView(activity,text,muted,accent,subtle,border,run,actions::openDiff);else ((AgentRunView)view).update(run);
                final String runId=run.optString("id");((AgentRunView)view).setResumeHandler(i==lastRun?()->actions.resumeTask(runId):null);}
            else if(view==null){building=key;view=message(entry,entryModel);}
            if(run==null&&legacy==null&&!"user".equals(entry.optString("role"))&&!"system".equals(entry.optString("role")))lastAgentKey=key;
            rendered.put(key,view);
            if(view.getParent()==null)transcript.addView(view,position,new LinearLayout.LayoutParams(-1,-2));
            else if(transcript.indexOfChild(view)!=position){transcript.removeView(view);transcript.addView(view,position);}
            position++;
        }
        if(running!=null&&app.githubble.mobile.agent.AgentRunRegistry.live(running.optString("id"),running.optString("account"),running.optString("conversation"))){
            String key="run:"+running.optString("id");
            if(!keep.contains(key)){
                keep.add(key);View view=rendered.get(key);
                if(view instanceof AgentRunView)((AgentRunView)view).update(running);
                else view=new AgentRunView(activity,text,muted,accent,subtle,border,running,actions::openDiff);
                rendered.put(key,view);if(view.getParent()==null)transcript.addView(view,position,new LinearLayout.LayoutParams(-1,-2));
            }
        }
        java.util.Iterator<java.util.Map.Entry<String,View>> iterator=rendered.entrySet().iterator();while(iterator.hasNext()){
            java.util.Map.Entry<String,View> entry=iterator.next();if(!keep.contains(entry.getKey())){transcript.removeView(entry.getValue());retryIcons.remove(entry.getKey());iterator.remove();}
        }
        lastAgentKeyNow=lastAgentKey;
        String preview=busy&&running!=null?running.optString("preview"):"";
        if(!preview.isEmpty()){
            if(streamed==null){streamed=new LinearLayout(activity);streamed.setOrientation(LinearLayout.VERTICAL);streamed.setPadding(dp(5),dp(12),dp(5),dp(8));transcript.addView(streamed);}
            if(!preview.equals(lastPreview)){streamed.removeAllViews();new AgentMarkdownView(activity,text,muted,accent,subtle,border).selectable(false).wideTables(true).render(streamed,preview);lastPreview=preview;}
        }else if(streamed!=null){transcript.removeView(streamed);streamed=null;lastPreview="";}
        transcriptScroll.post(()->{if(bottom){transcriptScroll.fullScroll(View.FOCUS_DOWN);newActions.setVisibility(View.GONE);}else{transcriptScroll.scrollTo(0,oldY);newActions.setVisibility(View.VISIBLE);}});
    }

    /** Long press anywhere inside the message opens the context menu, wherever the finger is. */
    private void bindLongPress(View view,float[] touch,Runnable show){
        view.setOnTouchListener((v,e)->{
            if(e.getActionMasked()==android.view.MotionEvent.ACTION_DOWN){touch[0]=e.getRawX();touch[1]=e.getRawY();}
            return false;
        });
        view.setOnLongClickListener(v->{v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);show.run();return true;});
        if(view instanceof android.view.ViewGroup){
            android.view.ViewGroup group=(android.view.ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)bindLongPress(group.getChildAt(i),touch,show);
        }
    }

    private String menuTime(long at){
        if(at<=0)return "";
        java.util.Calendar now=java.util.Calendar.getInstance(),then=java.util.Calendar.getInstance();then.setTimeInMillis(at);
        String clock=new java.text.SimpleDateFormat("HH:mm",java.util.Locale.getDefault()).format(new java.util.Date(at));
        if(now.get(java.util.Calendar.YEAR)==then.get(java.util.Calendar.YEAR)){
            int diff=now.get(java.util.Calendar.DAY_OF_YEAR)-then.get(java.util.Calendar.DAY_OF_YEAR);
            if(diff==0)return clock;
            if(diff==1)return "Вчера, "+clock;
        }
        return new java.text.SimpleDateFormat("d MMM, HH:mm",java.util.Locale.getDefault()).format(new java.util.Date(at));
    }

    private void showMessageMenu(View anchor,float x,float y,String key,String body,boolean user,long at){
        final android.widget.PopupWindow[] popup={null};
        LinearLayout card=new LinearLayout(activity);card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(6),dp(4),dp(6),dp(6));
        card.setBackground(shape(dark?0xFF2B3238:0xFFFFFFFF,20,border,1));
        String time=menuTime(at);
        if(!time.isEmpty()){
            TextView stamp=label(time,12,false,muted);stamp.setPadding(dp(12),dp(8),dp(12),dp(6));card.addView(stamp);
            View line=separator();line.setAlpha(.5f);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.setMargins(dp(8),0,dp(8),dp(2));card.addView(line,lp);
        }
        java.util.List<Object[]> items=new java.util.ArrayList<>();
        items.add(new Object[]{R.drawable.ic_msg_copy,"Копировать сообщение",(Runnable)()->{
            ClipboardManager cb=(ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if(cb!=null)cb.setPrimaryClip(ClipData.newPlainText("Hubble Agent",body));
            android.widget.Toast.makeText(activity,"Скопировано",android.widget.Toast.LENGTH_SHORT).show();}});
        items.add(new Object[]{R.drawable.ic_agent_scan,"Выделить текст",(Runnable)()->selectText(body)});
        if(user){
            items.add(new Object[]{R.drawable.ic_msg_edit,"Изменить и отправить заново",(Runnable)()->editMessage(key,body,at)});
            items.add(new Object[]{R.drawable.ic_msg_retry,"Вернуться к этой точке",(Runnable)()->{
                try{rewindDialog(Integer.parseInt(key.split(":")[1]),at,body);}catch(Exception bad){/* key without an index */}}});
        }else{
            final AgentSpeaker speaker=AgentSpeaker.of(activity);
            boolean speaking=speaker.speaking(key);
            items.add(new Object[]{speaking?R.drawable.ic_msg_stop:R.drawable.ic_msg_play,speaking?"Остановить озвучивание":"Озвучить",(Runnable)()->speaker.toggle(key,body)});
            items.add(new Object[]{R.drawable.ic_msg_share,"Поделиться",(Runnable)()->{
                android.content.Intent send=new android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT,body);
                activity.startActivity(android.content.Intent.createChooser(send,"Поделиться ответом"));}});
            if(body.length()>800||body.contains("```")||body.contains("\n## "))
                items.add(new Object[]{R.drawable.ic_msg_doc,"Открыть документ · .md",(Runnable)()->AgentDocumentSheet.document(activity,body,text,muted,accent,subtle,border,surface,()->actions.exportMarkdown(body))});
            if(key.equals(lastAgentKeyNow)&&!requestBusy)
                items.add(new Object[]{R.drawable.ic_msg_retry,"Повторить ответ",(Runnable)()->actions.retryLast()});
        }
        for(Object[] item:items){
            LinearLayout row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(12),0,dp(14),0);
            ImageView icon=new ImageView(activity);icon.setImageResource((Integer)item[0]);icon.setColorFilter(text);
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            row.addView(icon,new LinearLayout.LayoutParams(dp(22),dp(22)));
            TextView title=label((String)item[1],15,false,text);title.setPadding(dp(16),0,0,0);title.setSingleLine();
            row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
            final Runnable run=(Runnable)item[2];
            ripple(row);
            row.setOnClickListener(v->{if(popup[0]!=null)popup[0].dismiss();run.run();});
            card.addView(row,new LinearLayout.LayoutParams(-1,dp(48)));
        }
        android.util.DisplayMetrics screen=activity.getResources().getDisplayMetrics();
        int width=Math.min(dp(300),screen.widthPixels-dp(24));
        card.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        int height=card.getMeasuredHeight();
        android.widget.PopupWindow window=new android.widget.PopupWindow(card,width,height,true);
        popup[0]=window;
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        window.setOutsideTouchable(true);
        int left=Math.max(dp(12),Math.min(screen.widthPixels-width-dp(12),(int)x-width/2));
        int top=(int)y+dp(12);
        if(top+height>screen.heightPixels-dp(24))top=Math.max(dp(40),(int)y-height-dp(12));
        window.showAtLocation(anchor,Gravity.TOP|Gravity.START,left,top);
    }

    /**
     * "Edit and resend": the message is edited in place. Everything that followed it is removed and the dialogue
     * restarts from this point, instead of adding a copy at the bottom.
     */
    private void editMessage(String key,String body,long at){
        if(requestBusy){android.widget.Toast.makeText(activity,"Сначала дождитесь ответа или остановите запрос",android.widget.Toast.LENGTH_SHORT).show();return;}
        final int index;
        try{index=Integer.parseInt(key.split(":")[1]);}catch(Exception bad){return;}
        int after=0;boolean work=false,attachment=false;
        for(int i=index;i<lastMessages.length();i++){
            JSONObject e=lastMessages.optJSONObject(i);if(e==null)continue;
            if(i>index){after++;if(e.optJSONObject("run")!=null||(e.optJSONArray("operations")!=null&&e.optJSONArray("operations").length()>0))work=true;}
            else{JSONArray a=e.optJSONArray("attachments");attachment=a!=null&&a.length()>0;}
        }
        final EditText field=new EditText(activity);
        field.setText(body);field.setSelection(body.length());field.setTextSize(15);field.setTextColor(text);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setMinLines(3);field.setMaxLines(10);field.setGravity(Gravity.TOP|Gravity.START);
        field.setPadding(dp(14),dp(12),dp(14),dp(12));field.setBackground(shape(subtle,14,border,1));
        final int[] effect=impact(index);
        final android.widget.CheckBox files=new android.widget.CheckBox(activity);
        files.setText("Откатить и файлы агента ("+effect[1]+")");files.setTextColor(text);files.setTextSize(14);files.setChecked(true);
        LinearLayout form=new LinearLayout(activity);form.setOrientation(LinearLayout.VERTICAL);
        form.addView(field);
        if(effect[1]>0){LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(-1,-2);fp.topMargin=dp(8);form.addView(files,fp);}
        StringBuilder note=new StringBuilder();
        note.append(after>0?"Сообщения ниже ("+after+") будут удалены, и диалог продолжится с этого места.":"Диалог продолжится с этого сообщения.");
        if(effect[2]>0)note.append(" Уже опубликованное в GitHub не откатывается.");
        if(attachment)note.append(" Прикреплённое фото не сохранится.");
        new app.githubble.mobile.ui.SheetDialog.Builder(activity).setTitle("Изменить сообщение")
            .setMessage(note.toString()).setView(form)
            .setPositiveButton("Отправить заново",(d,w)->{
                String edited=field.getText().toString().trim();
                if(edited.isEmpty()){android.widget.Toast.makeText(activity,"Сообщение пустое",android.widget.Toast.LENGTH_SHORT).show();return;}
                forceBottom=true;actions.editResend(index,at,edited,effect[1]>0&&files.isChecked());})
            .setNegativeButton("Отмена",null).show();
    }

    /** {messages that will be removed, agent file changes that can be undone, files already published}. */
    private int[] impact(int index){
        JSONObject first=index>=0&&index<lastMessages.length()?lastMessages.optJSONObject(index):null;
        long since=first==null?Long.MAX_VALUE:first.optLong("at");
        int after=Math.max(0,lastMessages.length()-index),undo=0,kept=0;
        JSONArray sets=actions.changeSets();
        for(int i=0;i<sets.length();i++){
            JSONObject s=sets.optJSONObject(i);if(s==null)continue;
            if(s.optLong("at")<since&&s.optLong("applied")<since)continue;
            if(s.optBoolean("published"))kept+=s.optInt("files");else undo+=s.optInt("files");
        }
        return new int[]{after,undo,kept};
    }

    private String dayGroup(long at){
        String label=menuTime(at);
        if(label.startsWith("Вчера"))return "Вчера";
        if(at>0&&!label.contains(","))return "Сегодня";
        return new java.text.SimpleDateFormat("d MMMM",java.util.Locale.getDefault()).format(new java.util.Date(at));
    }

    /** The state timeline: every message you sent is a point you can return to, like local history in an IDE. */
    private void showTimeline(){
        java.util.List<Integer> turns=new java.util.ArrayList<>();
        for(int i=0;i<lastMessages.length();i++){
            JSONObject e=lastMessages.optJSONObject(i);
            if(e!=null&&"user".equals(e.optString("role"))&&!e.optString("body").trim().isEmpty())turns.add(i);
        }
        if(turns.isEmpty()){android.widget.Toast.makeText(activity,"Лента появится после первого сообщения",android.widget.Toast.LENGTH_SHORT).show();return;}
        JSONArray sets=actions.changeSets();
        ListSheet sheet=ListSheet.of(activity,new HomeScreen.Palette(background,surface,subtle,text,muted,accent,border,new int[]{accent},dark))
            .title("Лента состояния","Каждое ваше сообщение — точка. Вернитесь к любой: диалог и изменения агента откатятся.");
        for(int k=turns.size()-1;k>=0;k--){
            final int index=turns.get(k);JSONObject entry=lastMessages.optJSONObject(index);
            final long at=entry.optLong("at");final String body=entry.optString("body");
            int end=k+1<turns.size()?turns.get(k+1):lastMessages.length();
            long next=k+1<turns.size()?lastMessages.optJSONObject(end).optLong("at"):Long.MAX_VALUE;
            int answers=0;
            for(int j=index+1;j<end;j++){JSONObject m=lastMessages.optJSONObject(j);
                if(m!=null&&!"user".equals(m.optString("role"))&&!"system".equals(m.optString("role")))answers++;}
            int files=0;boolean pushed=false;
            for(int j=0;j<sets.length();j++){JSONObject s=sets.optJSONObject(j);
                if(s!=null&&s.optLong("at")>=at&&s.optLong("at")<next){files+=s.optInt("files");pushed|=s.optBoolean("published");}}
            String snippet=body.replace('\n',' ').trim();if(snippet.length()>70)snippet=snippet.substring(0,70)+"…";
            String sub=menuTime(at)+" · "+(answers==0?"без ответа":"ответов: "+answers)+(files>0?" · ✎ файлов: "+files:"")+(pushed?" · ↑ в GitHub":"");
            sheet.row(dayGroup(at),snippet,sub,k==turns.size()-1?"сейчас":"",()->rewindDialog(index,at,body));
        }
        sheet.show();
    }

    private void rewindDialog(final int index,final long at,final String body){
        if(requestBusy){android.widget.Toast.makeText(activity,"Сначала дождитесь ответа или остановите запрос",android.widget.Toast.LENGTH_SHORT).show();return;}
        int[] effect=impact(index);
        StringBuilder note=new StringBuilder("Вернёмся к моменту перед этим сообщением. Из диалога уйдёт сообщений: "+effect[0]+" (включая это).");
        if(effect[1]>0)note.append(" Изменения агента в задаче (файлов: ").append(effect[1]).append(") будут отменены.");
        if(effect[2]>0)note.append(" Уже опубликованное в GitHub (файлов: ").append(effect[2]).append(") не откатывается.");
        note.append(" Текст сообщения вернётся в поле ввода: поправьте его и отправьте заново.");
        SheetDialog.Builder dialog=new SheetDialog.Builder(activity).setTitle("Вернуться к этой точке?").setMessage(note.toString())
            .setPositiveButton(effect[1]>0?"Откатить диалог и файлы":"Откатить диалог",(d,w)->actions.rewind(index,at,body,true));
        if(effect[1]>0)dialog.setNeutralButton("Только диалог",(d,w)->actions.rewind(index,at,body,false));
        dialog.setNegativeButton("Отмена",null).show();
    }

    /** Full text in a selectable view, for partial copying. */
    private void selectText(String body){
        TextView view=new TextView(activity);view.setText(body);view.setTextSize(16);view.setTextIsSelectable(true);
        view.setLineSpacing(dp(2),1.05f);view.setPadding(dp(20),dp(12),dp(20),dp(8));
        ScrollView scroll=new ScrollView(activity);scroll.addView(view);
        new app.githubble.mobile.ui.SheetDialog.Builder(activity).setTitle("Выделить текст").setView(scroll)
            .setPositiveButton("Закрыть",null)
            .setNeutralButton("Копировать всё",(d,w)->{
                ClipboardManager cb=(ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);
                if(cb!=null)cb.setPrimaryClip(ClipData.newPlainText("Hubble Agent",body));
                android.widget.Toast.makeText(activity,"Скопировано",android.widget.Toast.LENGTH_SHORT).show();}).show();
    }

    private LinearLayout horizontal(){
        LinearLayout row=new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private TextView label(String value,int size,boolean bold,int color){
        TextView label=new TextView(activity);
        label.setText(value);
        label.setTextColor(color);
        label.setTextSize(size);
        if(bold)label.setTypeface(null,Typeface.BOLD);
        return label;
    }

    private TextView glyph(String value,String description,Runnable click,int size){
        TextView label=new TextView(activity){
            final android.graphics.Paint paint=new android.graphics.Paint(3);
            @Override protected void onDraw(android.graphics.Canvas c){
                // The send control changes between "↑" and "■" through setText; the shape must follow it,
                // not the value the view was created with (otherwise it stays a stop square after the run ends).
                final String shape=getText().length()>0?getText().toString():value;
                if(!"+".equals(shape)&&!"↑".equals(shape)&&!"✎".equals(shape)&&!"■".equals(shape)){super.onDraw(c);return;}
                paint.setColor(getCurrentTextColor());paint.setStrokeWidth(dp(2));
                paint.setStrokeCap(android.graphics.Paint.Cap.SQUARE);paint.setStyle(android.graphics.Paint.Style.STROKE);
                float x=getWidth()/2f,y=getHeight()/2f;
                if("+".equals(shape)){c.drawLine(x-dp(7),y,x+dp(7),y,paint);c.drawLine(x,y-dp(7),x,y+dp(7),paint);}
                else if("↑".equals(shape)){c.drawLine(x,y+dp(7),x,y-dp(7),paint);
                    c.drawLine(x,y-dp(7),x-dp(6),y-dp(1),paint);c.drawLine(x,y-dp(7),x+dp(6),y-dp(1),paint);}
                else if("■".equals(shape)){paint.setStyle(android.graphics.Paint.Style.FILL);c.drawRect(x-dp(5),y-dp(5),x+dp(5),y+dp(5),paint);}
                else {c.save();c.translate(x,y);c.rotate(45);paint.setStyle(android.graphics.Paint.Style.FILL);
                    c.drawRect(-dp(3),-dp(9),dp(3),dp(6),paint);
                    android.graphics.Path tip=new android.graphics.Path();tip.moveTo(-dp(3),dp(7));tip.lineTo(dp(3),dp(7));tip.lineTo(0,dp(11));tip.close();c.drawPath(tip,paint);c.restore();}
            }
        };
        label.setTextColor(text);label.setTextSize(size);
        label.setGravity(Gravity.CENTER);
        label.setContentDescription(description);
        if(click!=null)label.setOnClickListener(v->click.run());
        return label;
    }

    /** "● ● ● 3 источника": overlapping letter badges plus a count; tap lists the pages. */
    private void sourcesChip(LinearLayout bubble,String body){
        final java.util.List<MessageSources.Source> sources=MessageSources.extract(body);
        if(sources.isEmpty())return;
        LinearLayout chip=horizontal();chip.setGravity(Gravity.CENTER_VERTICAL);chip.setPadding(dp(3),dp(2),dp(8),dp(2));
        int shown=Math.min(3,sources.size());
        for(int i=0;i<shown;i++){
            TextView badge=label(MessageSources.letter(sources.get(i)),10,true,0xFFFFFFFF);badge.setGravity(Gravity.CENTER);
            int[] palette={0xFF2E9D68,0xFF4A7BD0,0xFFD0804A,0xFF8A5CC8};
            badge.setBackground(shape(palette[Math.abs(sources.get(i).host.hashCode())%palette.length],50,background,2));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(24),dp(24));if(i>0)p.setMargins(-dp(7),0,0,0);chip.addView(badge,p);
        }
        TextView count=label(MessageSources.count(sources.size()),12,false,muted);count.setPadding(dp(8),0,0,0);chip.addView(count);
        chip.setMinimumHeight(dp(34));chip.setContentDescription(MessageSources.count(sources.size()));
        chip.setOnClickListener(v->{
            String[] titles=new String[sources.size()];
            for(int i=0;i<titles.length;i++)titles[i]=sources.get(i).title+"\n"+sources.get(i).host;
            new app.githubble.mobile.ui.SheetDialog.Builder(activity).setTitle(MessageSources.count(sources.size())).setItems(titles,(d,which)->{
                try{activity.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(sources.get(which).url)));}
                catch(Exception ignored){android.widget.Toast.makeText(activity,"Нет приложения для открытия ссылки",android.widget.Toast.LENGTH_SHORT).show();}
            }).setNegativeButton("Закрыть",null).show();
        });
        bubble.addView(chip,new LinearLayout.LayoutParams(-2,-2));
    }

    /** Small unobtrusive icon for the row under a message. */
    private ImageView mini(int resource,String description,View.OnClickListener click){
        ImageView icon=new ImageView(activity);
        icon.setImageResource(resource);icon.setColorFilter(muted);icon.setAlpha(.75f);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setPadding(dp(6),dp(5),dp(6),dp(5));
        icon.setContentDescription(description);
        if(click!=null)icon.setOnClickListener(click);
        return icon;
    }

    private ImageView icon(int resource,String description,int tint){
        ImageView icon=new ImageView(activity);
        icon.setImageResource(resource);
        icon.setColorFilter(tint);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setPadding(dp(9),dp(9),dp(9),dp(9));
        icon.setContentDescription(description);
        return icon;
    }

    private TextView actionLabel(String name,Runnable click){
        TextView button=label(name,12,true,accent);
        button.setPadding(dp(12),dp(10),dp(12),dp(10));
        button.setGravity(Gravity.CENTER);
        button.setBackground(shape(subtle,17,border,1));
        button.setOnClickListener(v->click.run());
        return button;
    }

    private void ripple(View view){
        android.util.TypedValue value=new android.util.TypedValue();
        if(activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless,value,true))
            view.setBackgroundResource(value.resourceId);
    }

    private View separator(){
        View view=new View(activity);
        view.setBackgroundColor(border);
        return view;
    }

    private GradientDrawable shape(int color,int radius,int edge,int stroke){
        GradientDrawable background=new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        if(stroke>0)background.setStroke(dp(stroke),edge);
        return background;
    }

    private int dp(int value){
        return (int)(value*activity.getResources().getDisplayMetrics().density+.5f);
    }
}


