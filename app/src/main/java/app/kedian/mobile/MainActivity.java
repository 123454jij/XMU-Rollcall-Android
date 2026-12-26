package app.kedian.mobile;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.text.*;
import android.net.Uri;
import android.provider.Settings;
import java.util.*;
import java.io.*;
import java.text.*;
import java.util.concurrent.*;
import org.json.*;

public final class MainActivity extends Ui {
    private LinearLayout body,nav;
    private ScrollView scroll;
    private Store store;
    private int tab,backTab,filter,limit=Attendance.RECENT;
    private boolean allTerms;
    private long syncVersion;
    private TextView timer,pushLine;
    private final List<CodeLine> numbers=new ArrayList<>();
    private boolean launching;
    private boolean visible;
    private long last;
    private final Handler h=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private Runnable grant;
    private final Runnable update=new Runnable(){
        public void run(){
            if(!visible)return;
            if(last!=WatchService.revision||syncVersion!=SchoolSync.version)render(false);
            clock();
            h.postDelayed(this,900);
        }
    };
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        store=Store.get(this);
        if(state!=null){
            tab=state.getInt("tab",0);backTab=state.getInt("backTab",0);
            filter=state.getInt("filter",0);allTerms=state.getBoolean("allTerms");
            limit=state.getInt("limit",Attendance.RECENT);
        }
        LinearLayout root=col();scroll=put(root,new ScrollView(this),M,0,1);
        scroll.setVerticalScrollBarEnabled(false);scroll.setFillViewport(true);scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        body=col();scroll.addView(body,new ScrollView.LayoutParams(M,W));
        View separator=put(root,new View(this),M,1);separator.setBackgroundColor(HAIR);
        nav=put(root,line());nav.setBackgroundColor(WHITE);
        frame(root);
        if(store.readError)toast("原有会话无法读取，请重新登录");
    }
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("tab",tab);b.putInt("backTab",backTab);b.putInt("filter",filter);b.putBoolean("allTerms",allTerms);b.putInt("limit",limit);}
    @Override protected void onResume(){
        super.onResume();visible=true;render(false);h.removeCallbacks(update);h.post(update);
    }
    @Override protected void onPause(){
        visible=false;h.removeCallbacks(update);
        for(CodeLine line:numbers)line.refresh(null);
        super.onPause();
    }
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);tab=0;render(true);}
    @Override public void onBackPressed(){if(tab!=0)go(tab==3?backTab:0);else super.onBackPressed();}
    void go(int next){
        if(next==3&&tab!=3)backTab=tab;
        if(next!=tab){filter=0;limit=Attendance.RECENT;allTerms=false;}
        tab=next;
        if((tab==1||tab==3)&&store.current()!=null)SchoolSync.start(store,tab==1,false);
        render(true);
    }
    String format(long time,String pattern){
        SimpleDateFormat fmt=new SimpleDateFormat(pattern,Locale.CHINA);fmt.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        return fmt.format(new Date(time));
    }
    String durationText(long elapsed){
        long seconds=elapsed/1000;
        return String.format(Locale.CHINA,"%02d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60);
    }
    void clock(){
        WatchService s=WatchService.running;
        if(s!=null && timer!=null){
            timer.setText(durationText(s.now()-s.start));
            if(pushLine!=null)pushLine.setText("数字推送"+(s.push==null?"准备中":s.push.status)+"   ·   已检查 "+s.polls+" 次");
        }
        for(CodeLine line:numbers)line.refresh(visible?s:null);
    }
    void render(boolean reset){
        if(isFinishing()||isDestroyed())return;
        int offset=reset?0:scroll.getScrollY();
        syncVersion=SchoolSync.version;last=WatchService.revision;body.removeAllViews();nav.removeAllViews();timer=null;pushLine=null;numbers.clear();
        int width=getResources().getConfiguration().screenWidthDp;
        int inset=Math.max(width<360?15:20,(width-565)/2);
        body.setPadding(dp(inset),dp(16),dp(inset),dp(26));
        if(tab==0)home();else if(tab==1)history();else if(tab==3)coursePage();else prefs();
        String[] names={"首页","记录","设置"},icons={"home","log","settings"};
        for(int i=0;i<3;i++){
            final int k=i;int color=tab==i?TEAL:SUB;
            LinearLayout t=put(nav,col(),0,W,1);t.setGravity(Gravity.CENTER);pad(t,4,8);
            View v=put(t,icon(icons[i],color),24,24);space(t,3);
            put(t,label(names[i],12,color,tab==i),W,W);
            click(t,WHITE,10,()->go(k));
            t.setSelected(i==tab);t.setContentDescription(names[i]);
        }
        clock();scroll.post(()->scroll.scrollTo(0,offset));
    }
    LinearLayout card(){
        LinearLayout box=put(body,col());box.setBackground(shape(WHITE,19));pad(box,3,4);return box;
    }
    void heading(String title,String action,Runnable r){
        space(body,20);LinearLayout head=put(body,line());pad(head,1,0);head.setMinimumHeight(dp(28));
        put(head,label(title,17,INK,true),0,W,1);
        if(action!=null){TextView act=put(head,txt(action,13,TEAL),W,W);pad(act,4,6);click(act,BG,10,r);}
        space(body,9);
    }
    void divider(LinearLayout card){
        View v=put(card,new View(this),M,1);v.setBackgroundColor(0xffeff3f3);
        LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)v.getLayoutParams();lp.leftMargin=dp(63);lp.rightMargin=dp(12);
    }
    LinearLayout entry(LinearLayout card,String icon,String name,String desc,String value,Runnable r){
        if(card.getChildCount()>0)divider(card);
        LinearLayout row=put(card,line());pad(row,12,14);
        int color=icon.equals("pin")?0xff2263a4:icon.equals("qr")?0xff8a5621:TEAL;
        int bg=icon.equals("pin")?0xffe6f1ff:icon.equals("qr")?0xfffcefdc:TINT;
        put(row,tile(icon,bg,color),38,38);space(row,11);
        LinearLayout text=put(row,col(),0,W,1);put(text,label(name,15,INK,true));
        if(desc!=null){space(text,4);put(text,txt(desc,12,SUB));}
        if(value!=null){
            space(row,5);TextView val=put(row,txt(value,13,TEAL),W,W);val.setMaxWidth(dp(127));
        }
        if(r!=null){
            space(row,2);put(row,icon("arrow",0xff86a09e),16,16);click(row,WHITE,16,r);
        }
        return row;
    }
    void top(String name){
        LinearLayout row=put(body,line());
        if(tab==0){put(row,tile("mark",TEAL,WHITE),36,36);space(row,10);}
        put(row,label(name,tab==0?21:24,INK,true),0,W,1);
        Store.Account a=store.current();
        LinearLayout user=put(row,line(),W,W);pad(user,11,9);put(user,icon("user",TEAL),18,18);space(user,5);
        TextView acct=put(user,single(label(a==null?"账号":a.name,13,INK,true)),W,W);
        acct.setMaxWidth(dp(82));click(user,WHITE,22,this::accounts);
        space(body,18);
    }
    String radarName(){int m=store.radarMode();return m==0?"仅提醒":m==1?"手机定位":"课程位置";}
    String waitValue(){Store.Account a=store.current();return a==null?store.str("defaultWait","10%"):a.wait;}
    void home(){
        top("课点签到");
        Store.Account a=store.current();WatchService s=WatchService.running;
        WatchService.Paused paused=WatchService.pausedFor(a);
        LinearLayout notice=put(body,line());pad(notice,13,12);notice.setBackground(shape(0xfffff0d4,16));
        put(notice,icon("bell",0xff965000),22,22);space(notice,10);
        LinearLayout warning=put(notice,col(),0,W,1);
        put(warning,label("数字签到必须在老师发起前开启监控",15,0xff794100,true));
        space(warning,4);
        put(warning,txt(s!=null?"请保持监控并确认数字推送已连接。错过推送需手动输入签到码。":
                "请提前点「"+(paused!=null?"继续监控":"开始监控")+"」，确认数字推送已连接。错过推送需手动输入签到码。",12,0xff87521e));
        space(body,14);
        FrameLayout hero=put(body,new FrameLayout(this));
        GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff102f37,0xff075151,0xff087865});
        gradient.setCornerRadius(dp(24));hero.setBackground(gradient);hero.setClipToOutline(true);
        int artWidth=Math.min(166,(int)(getResources().getConfiguration().screenWidthDp*0.41));
        FrameLayout.LayoutParams ap=new FrameLayout.LayoutParams(dp(artWidth),dp(artWidth),Gravity.END|Gravity.TOP);
        ap.topMargin=-dp(4);ap.rightMargin=-dp(4);
        hero.addView(artwork(),ap);
        LinearLayout data=col();hero.addView(data,new FrameLayout.LayoutParams(M,W));pad(data,20,20);
        LinearLayout eyebrow=put(data,line());
        View lamp=put(eyebrow,new View(this),7,7);lamp.setBackground(shape(paused!=null?0xffffcc79:s==null?0xffa7c9c9:0xff88ffb8,10));space(eyebrow,7);
        put(eyebrow,label(s!=null?"监控中":paused!=null?"监控已暂停":a==null?"厦门大学  /  TronClass":"监控已停止",12,0xffcde4df,true),W,W);
        space(data,16);
        String display=paused!=null?durationText(paused.elapsed):s!=null?"00:00:00":a==null?"连接教学平台":"准备就绪";
        timer=put(data,label(display,s==null&&paused==null?24:28,WHITE,true));
        space(data,7);
        String desc=paused!=null?"已检查 "+paused.polls+" 次 · 暂停期间不接收推送":s!=null?s.status:
            a==null?"登录后可开启课堂签到监控":"每 "+store.num("interval",60)+" 秒检查一次";
        TextView sub=put(data,txt(desc,13,0xffc8e4e2));sub.setMaxWidth(dp(222));sub.setMaxLines(2);
        space(data,23);
        LinearLayout buttons=put(data,line());
        LinearLayout main=put(buttons,line(),0,W,1);pad(main,10,13);main.setGravity(Gravity.CENTER);
        String action=s!=null?"暂停监控":paused!=null?"继续监控":a==null?"登录厦大账号":"开始监控";
        put(main,label(action,16,0xff073c37,true),W,W);
        main.setContentDescription(action);
        if(s==null){space(main,7);put(main,icon("next",0xff073c37),18,18);}
        click(main,0xffbdffdf,15,()->{
            if(s!=null){launching=false;s.pauseWatch();render(true);}
            else if(a==null)login();
            else if(paused!=null){if(WatchService.pausedFor(store.current())==paused)prepare();}
            else startWatch();
        });
        if(s!=null){
            space(buttons,10);
            TextView now=put(buttons,btn("立即检查",WHITE,0x28ffffff,()->{s.wake();toast("已请求检查");}),W,W);
            now.setMinHeight(dp(48));space(data,13);pushLine=put(data,txt("",12,0xffd9f4ec));
        }else if(paused!=null){
            space(buttons,10);
            put(buttons,btn("结束监控",WHITE,0x28ffffff,()->{
                if(WatchService.pausedFor(store.current())!=paused||launching)return;
                WatchService.resetSession();
                render(true);
            }),W,W).setMinHeight(dp(48));
        }
        if(s==null && a!=null && !WatchService.lastNote.isEmpty()&&!"监控已停止".equals(WatchService.lastNote)){
            space(body,10);
            TextView note=put(body,txt(WatchService.lastNote+" · 查看账号",13,WARM));pad(note,13,12);click(note,0xfffcf0dc,14,this::accounts);
        }
        WatchService.Reminder alert=WatchService.reminder;
        boolean shown=false;
        if(s!=null)for(Engine.Row row:s.rows()){
            task(s,row);
            if(alert!=null&&alert.key.equals(row.item.key)&&row.status.contains(Engine.HANDOFF))shown=true;
        }
        if(!shown&&alert!=null&&a!=null&&alert.uid.equals(a.id)){
            space(body,12);LinearLayout note=card();pad(note,15,14);
            put(note,label(alert.title,16,INK,true));space(note,6);
            put(note,label(alert.message,14,RED,true));space(note,10);
            LinearLayout buttons2=put(note,line());
            put(buttons2,btn("打开教学平台",WHITE,TEAL,this::platform),0,W,1);space(buttons2,8);
            put(buttons2,btn("知道了",TEAL,TINT,()->{if(WatchService.reminder==alert)WatchService.reminder=null;render(false);}),W,W);
        }
        heading("签到方式",s==null?"监控设置":"查看设置",()->{tab=2;render(true);});
        LinearLayout modes=card();
        entry(modes,"number","数字签到","接收课堂数字码",store.yes("number",true)?"自动提交":"仅提醒",this::numberMode);
        entry(modes,"pin","雷达签到","每次最多提交一次",radarName(),this::radarMode);
        entry(modes,"qr","二维码签到","请在校方应用中扫码","仅提醒",()->info("二维码签到","检测到二维码签到时，课点会提醒你。在校方应用中扫描老师展示的二维码即可。"));
        List<JSONObject> latest=store.history();
        if(a!=null&&!latest.isEmpty()){
            heading("最近签到","全部记录",()->go(1));
            LinearLayout recent=card();int count=0;
            for(JSONObject log:latest){attendanceRow(recent,log,false);if(++count==2)break;}
        }else{
            space(body,14);LinearLayout note=put(body,line());pad(note,4,0);
            put(note,icon("lock",SUB),15,15);space(note,6);
            put(note,txt("非官方客户端 · 登录会话仅在本机加密保存",12,SUB),0,W,1);
        }
    }
    // Read the current push value at display time. A stop event and cache
    // expiry can both precede the next successful HTTP poll.
    private final class CodeLine {
        final WatchService owner;
        final Rules.Item item;
        final LinearLayout strip;
        final TextView digits;
        CodeLine(LinearLayout box,WatchService service,Rules.Item it){
            owner=service;item=it;
            strip=put(box,line());strip.setBackground(shape(TINT,13));pad(strip,14,10);
            ((LinearLayout.LayoutParams)strip.getLayoutParams()).topMargin=dp(11);
            put(strip,label("签到码",14,TEAL,true),0,W,1);
            digits=put(strip,label("",29,TEAL,true),W,W);
            digits.setLetterSpacing(0.12f);digits.setSaveEnabled(false);
            strip.setVisibility(View.GONE);
        }
        void refresh(WatchService service){
            String code=service==owner?owner.engine.displayCode(item):null;
            String text=code==null?"":code;
            if(!TextUtils.equals(text,digits.getText()))digits.setText(text);
            strip.setVisibility(code==null?View.GONE:View.VISIBLE);
        }
    }
    void task(WatchService s,Engine.Row row){
        Rules.Item it=row.item;
        space(body,13);LinearLayout box=card();pad(box,16,16);
        put(box,label(it.type(),12,TEAL,true));space(box,6);put(box,label(it.title,18,INK,true));
        if(it.kind==Rules.NUMBER)numbers.add(new CodeLine(box,s,it));
        space(box,7);
        boolean manualRadar=it.kind==Rules.RADAR&&row.status.contains(Engine.HANDOFF);
        put(box,label(row.status,14,manualRadar?RED:SUB,manualRadar));
        if(manualRadar){space(box,10);put(box,btn("打开教学平台",WHITE,TEAL,this::platform));}
        if(!row.canSend)return;
        space(box,13);LinearLayout buttons=put(box,line());
        if(row.waiting){
            put(buttons,btn("跳过等待",WHITE,TEAL,()->send(s,new Engine.Action(it,true,null,null))),0,W,1);space(buttons,9);
        }
        put(buttons,btn(it.kind==Rules.NUMBER?"输入数字码":"用手机定位签到",TEAL,TINT,()->manual(s,it)),0,W,1);
    }
    void platform(){
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(Api.BASE+"/")));}
        catch(ActivityNotFoundException e){info("请手动签到","请打开厦大教学平台，核对本次签到情况并完成签到。");}
    }
    void attendanceRow(LinearLayout box,JSONObject item,boolean showCode){
        if(box.getChildCount()>0)divider(box);
        String state=item.optString("status",Attendance.UNKNOWN);
        long when=item.optLong("time");
        int kind=item.optInt("kind");
        boolean signed=Attendance.PRESENT.equals(state),absent=Attendance.ABSENT.equals(state);
        int ink=absent?RED:signed?TEAL:WARM;
        int tint=absent?0xffffece8:signed?TINT:0xfffff2db;
        LinearLayout row=put(box,line());pad(row,11,13);
        put(row,tile(signed?"done":absent?"info":"clock",tint,ink),39,39);space(row,11);
        LinearLayout description=put(row,col(),0,W,1);
        put(description,label(item.optString("title","课堂签到"),16,INK,true));
        space(description,5);
        String stamp=when<=0?"时间未知":format(when,format(when,"yyyy").equals(format(System.currentTimeMillis(),"yyyy"))?"MM-dd HH:mm":"yy-MM-dd HH:mm");
        put(description,txt(stamp+" · "+Attendance.title(kind),12,SUB));
        if(showCode&&kind==Rules.NUMBER){
            space(description,5);
            String code=item.optString("code","");
            if(Rules.code(code)){
                TextView digits=put(description,label("签到码  "+code,14,TEAL,true));
                digits.setSaveEnabled(false);
            }else put(description,txt("未获取到签到码",12,SUB));
        }
        space(row,6);
        LinearLayout right=put(row,col(),W,W);right.setGravity(Gravity.END);
        TextView badge=put(right,label(state,13,ink,true),W,W);pad(badge,9,5);badge.setBackground(shape(tint,10));
        if(item.optInt("total")>0){
            space(right,7);
            put(right,txt(item.optInt("signed")+" / "+item.optInt("total")+" 人",12,SUB),W,W);
        }
    }
    void noLogin(){
        LinearLayout box=card();pad(box,18,22);
        put(box,label("请先登录教学平台",17,INK,true));space(box,8);
        put(box,txt("登录后同步本人课程和最近签到记录。",14,SUB));space(box,18);
        put(box,btn("登录厦大账号",WHITE,TEAL,this::login));
    }
    void refresh(boolean history){
        if(!SchoolSync.start(store,history,true))toast(SchoolSync.running()?"正在同步，请稍候":"请稍候再刷新");
        render(false);
    }
    void summary(Store.Account a,List<JSONObject> rows){
        boolean records=rows!=null;
        LinearLayout panel=card();pad(panel,15,14);
        LinearLayout line=put(panel,line());
        long time=store.numLong((records?"historyAt":"coursesAt")+a.id);
        LinearLayout copy=put(line,col(),0,W,1);
        String stamp=time==0?"尚未同步":format(time,"MM-dd").equals(format(System.currentTimeMillis(),"MM-dd"))?
                "上次同步 "+format(time,"HH:mm:ss"):"上次同步 "+format(time,"MM-dd HH:mm");
        put(copy,label(stamp,15,INK,true));space(copy,4);
        String note=SchoolSync.note(a);
        if(note.isEmpty())note=records?"按签到时间排列":"已同步 "+store.courses().size()+" 门课程";
        put(copy,txt(note,12,note.contains("未")||note.contains("失效")?WARM:SUB));
        space(line,6);
        put(line,btn(SchoolSync.running()?"同步中":"刷新",TEAL,TINT,()->refresh(records)),W,W);
        if(records){
            space(panel,12);
            LinearLayout bottom=put(panel,line());
            int absent=0;
            for(JSONObject item:rows)if(Attendance.ABSENT.equals(item.optString("status")))absent++;
            put(bottom,label("共 "+rows.size()+" 次  ·  缺勤 "+absent+" 次",13,absent==0?SUB:RED,true),0,W,1);
            TextView manage=put(bottom,label("雷达坐标  ›",14,TEAL,true),W,W);pad(manage,7,7);
            click(manage,WHITE,10,this::places);
        }
    }
    void history(){
        top("签到记录");
        Store.Account a=store.current();if(a==null){noLogin();return;}
        List<JSONObject> items=store.history();
        summary(a,items);
        space(body,15);
        LinearLayout choices=put(body,line());
        String[] names={"全部","缺勤","数字码"};
        for(int i=0;i<names.length;i++){
            int k=i;
            if(i>0)space(choices,7);
            TextView b=put(choices,btn(names[i],k==filter?WHITE:SUB,k==filter?TEAL:WHITE,()->{
                filter=k;limit=Attendance.RECENT;render(true);
            }),0,W,1);
            b.setSelected(k==filter);
        }
        items.removeIf(o->filter==1&&!Attendance.ABSENT.equals(o.optString("status"))||filter==2&&o.optInt("kind")!=Rules.NUMBER);
        heading(filter==1?"缺勤记录":filter==2?"数字签到":"最近签到记录",items.isEmpty()?null:"清空本机记录",()->{
            if(SchoolSync.running()){toast("请在同步完成后清空");return;}
            ask("清空本机签到记录？","清除这个账号的全部签到记录和签到码，保留课程位置。教学平台的记录不受影响。","清空",()->{
                store.clearHistory(a);render(true);
            });
        });
        if(items.isEmpty()){
            LinearLayout box=card();box.setGravity(Gravity.CENTER);pad(box,20,32);
            put(box,tile("log",TINT,TEAL),46,46);space(box,14);
            put(box,label(filter==1?"暂无缺勤记录":filter==2?"暂无数字签到":SchoolSync.running()?"正在读取记录":"暂无签到记录",16,INK,true),W,W);
            space(box,6);put(box,txt("仅显示本人签到结果，最终以教学平台为准。",12,SUB),W,W);
        }else{
            for(int i=0;i<Math.min(limit,items.size());i++){
                attendanceRow(card(),items.get(i),true);space(body,10);
            }
            if(items.size()>limit)put(body,btn("再看 "+Math.min(10,items.size()-limit)+" 条",TEAL,WHITE,()->{limit+=10;render(false);}));
            space(body,6);put(body,txt("刷新会核对最近 10 次签到。本机最多保留 120 条，未确认结果请到教学平台核对。",12,SUB));
        }
    }
    void prefs(){
        top("设置");Store.Account a=store.current();
        entry(card(),"user",a==null?"登录厦大账号":a.name,"添加、切换或移除本机账号",null,this::accounts);
        heading("监控",null,null);LinearLayout m=card();
        entry(m,"clock","检查间隔",null,store.num("interval",60)+" 秒",this::interval);
        entry(m,"log","定时停止",null,store.num("timer",0)==0?"手动停止":store.num("timer",0)+" 分钟",this::duration);
        entry(m,"reload","断线重试",null,store.yes("retry",true)?"已开启":"已关闭",this::retry);
        entry(m,"bell","通知权限",null,getSystemService(NotificationManager.class).areNotificationsEnabled()?"已允许":"未开启",this::notificationSettings);
        heading("签到",null,null);LinearLayout modes=card();
        entry(modes,"number","数字签到",null,store.yes("number",true)?"自动提交":"仅提醒",this::numberMode);
        entry(modes,"pin","雷达签到",null,radarName(),this::radarMode);
        entry(modes,"list","课程位置","按课程管理雷达坐标",store.rooms().length()+" 门已设",this::places);
        entry(modes,"clock","自动提交前",null,Rules.waitLabel(waitValue()),this::waitPref);
        heading("关于",null,null);LinearLayout about=card();
        entry(about,"lock","隐私与使用说明",null,null,this::privacy);
        entry(about,"info","开源许可",null,"1.2.0",this::licenses);
    }

    boolean idle(){
        if(WatchService.running==null&&!launching)return true;
        toast("请先在首页暂停监控");return false;
    }
    void login(){
        if(!idle())return;
        startActivityForResult(new Intent(this,LoginActivity.class),202);
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code==202 && result==RESULT_OK){
            WatchService.resetSession();
            SchoolSync.start(store,true,true);go(0);
        }
    }
    void accounts(){
        if(!idle())return;
        ArrayList<Store.Account> users=store.users();
        if(users.isEmpty()){login();return;}
        String[] labels=new String[users.size()+1];
        for(int i=0;i<users.size();i++){
            Store.Account a=users.get(i);
            labels[i]=a.name+(a.id.equals(store.str("now",""))?"   ·   当前使用":"");
        }
        labels[users.size()]="+  添加账号";
        choose("管理本机账号",labels,index->{
            if(index==users.size()){login();return;}
            Store.Account a=users.get(index);
            choose(a.name,new String[]{"切换到此账号","重新登录","从本机移除"},i->{
                if(i==0){if(!a.id.equals(store.str("now","")))WatchService.resetSession();store.set("now",a.id);SchoolSync.start(store,true,false);go(0);}
                else if(i==1)login();
                else ask("移除 "+a.name+"？","该账号的会话、签到记录、签到码和课程位置会一并删除。","移除",()->{
                    if(WatchService.pausedFor(a)!=null)WatchService.resetSession();
                    store.remove(a.id);WatchService.reminder=null;WatchService.lastNote="";getSystemService(NotificationManager.class).cancelAll();render(true);
                });
            });
        });
    }
    interface Pick{void on(int index);}
    void choose(String title,String[] values,Pick pick){
        new AlertDialog.Builder(this).setTitle(title).setItems(values,(d,i)->pick.on(i)).setNegativeButton("取消",null).show();
    }
    void save(String k,Object value){store.set(k,value);render(false);}
    void numberMode(){
        if(idle())choose("数字签到",new String[]{"收到本课堂推送后自动提交","仅提醒，手动输入数字码"},i->save("number",i==0));
    }
    void radarMode(){
        Store.Account a=store.current();
        if(a==null){login();return;}
        choose("雷达签到",new String[]{"仅提醒，手动获取手机定位","自动使用手机当前位置","自动使用本课位置","管理课程位置"},i->{
            if(i==3){places();return;}
            changeRadar(a,i);
        });
    }
    void changeRadar(Store.Account a,int mode){
        if(!idle())return;
        String key="radarMode"+a.id;
        if(mode==0){save(key,0);return;}
        if(mode==2&&store.enrolledRooms().length()==0){
            toast("请先给课程设置位置");if(tab!=3)places();return;
        }
        ask(mode==2?"使用课程位置？":"启用手机定位？",mode==2?
            "只匹配本门课的坐标，同时核对手机当前位置。缺少坐标、位置不符或提交失败时，请改用教学平台。每次签到只提交一次。":
            "检测到雷达签到时，使用手机精确定位提交一次。若未通过，请在教学平台签到。",
            "启用",()->needLocation(()->save(key,mode)));
    }
    void interval(){
        if(!idle())return;
        input("检查间隔","两次常规查询的间隔（秒），可填 5 到 3600。",String.valueOf(store.num("interval",60)),true,"保存",s->{
            int val=Integer.parseInt(s);if(val<5||val>3600)throw new IllegalArgumentException();
            save("interval",val);
        });
    }
    void duration(){
        if(idle())choose("定时停止",new String[]{"手动停止","45 分钟","90 分钟","120 分钟","180 分钟","300 分钟"},
            i->save("timer",new int[]{0,45,90,120,180,300}[i]));
    }
    void retry(){
        if(idle())choose("网络中断后",new String[]{"逐步延长间隔，最多重试 10 次","结束监控并提醒我"},i->save("retry",i==0));
    }
    void waitPref(){
        if(!idle())return;
        input("自动提交前","输入人数或比例。例如 5 表示等 5 人，10% 表示等全班的 10%。填 0 立即提交。",waitValue(),false,"保存",s->{
            String value=Rules.waitValue(s);Store.Account a=store.current();
            if(a==null)store.set("defaultWait",value);else store.storeUser(a.id,a.name,a.cookies,value);
            render(false);
        });
    }
    interface Accept{void ok(String s)throws Exception;}
    EditText field(LinearLayout root,String hint,String value,int type){
        EditText v=put(root,new EditText(this));v.setHint(hint);v.setSingleLine(true);
        v.setTextSize(16);v.setTextColor(INK);v.setInputType(type);v.setText(value);v.setSelection(value.length());return v;
    }
    void input(String title,String desc,String value,boolean numeric,String action,Accept accept){
        LinearLayout l=col();pad(l,23,12);put(l,txt(desc,14,SUB));space(l,11);
        EditText v=field(l,"请输入",value,numeric?InputType.TYPE_CLASS_NUMBER:InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle(title).setView(l).setNegativeButton("取消",null).setPositiveButton(action,null).show();
        dlg.getButton(-1).setOnClickListener(b->{
            try{accept.ok(v.getText().toString().trim());dlg.dismiss();}
            catch(Exception e){v.setError("请检查输入格式和范围");}
        });
    }
    String coords(JSONObject p){return String.format(Locale.US,"%.6f, %.6f",p.optDouble("lat"),p.optDouble("lon"));}
    void places(){if(store.current()==null){login();return;}go(3);}
    void coursePage(){
        LinearLayout header=put(body,line());
        put(header,btn("‹  返回",TEAL,WHITE,()->go(backTab)),W,W);space(header,13);
        put(header,label("课程位置",22,INK,true),0,W,1);space(body,15);
        Store.Account a=store.current();if(a==null){noLogin();return;}
        summary(a,null);
        space(body,13);
        LinearLayout mode=card();pad(mode,14,14);
        LinearLayout top=put(mode,line());
        boolean enabled=store.radarMode()==2;
        put(top,label(enabled?"已启用课程位置":"雷达 · "+radarName(),15,INK,true),0,W,1);
        put(top,btn(enabled?"更改模式":"启用课程位置",TEAL,TINT,()->{if(enabled)radarMode();else changeRadar(a,2);}),W,W);
        space(mode,8);
        put(mode,txt("每门课保存一个位置。到课后核对手机定位，只提交一次。失败时请立即改用教学平台。",13,SUB));
        if(WatchService.running!=null){space(mode,8);put(mode,txt("修改位置前请先暂停监控。",13,WARM));}
        JSONObject map=store.rooms();
        List<JSONObject> courses=store.courses();
        boolean hasCurrent=false,hasOld=false;
        for(JSONObject c:courses){if(c.optInt("rank")==4)hasCurrent=true;if(c.optInt("rank")<3)hasOld=true;}
        final boolean current=hasCurrent&&hasOld;
        List<JSONObject> shown=new ArrayList<>();
        Set<String> active=new HashSet<>();
        for(JSONObject c:courses){
            active.add(c.optString("cid"));
            if(allTerms||!current||c.optInt("rank")>=3)shown.add(c);
        }
        heading((allTerms||!current?"我的课程":"当前课程")+" · "+shown.size(),
            current&&courses.size()>0?(allTerms?"只看当前":"全部学期"):null,()->{allTerms=!allTerms;render(false);});
        if(shown.isEmpty()){
            LinearLayout empty=card();pad(empty,16,20);
            put(empty,txt(SchoolSync.running()?"正在读取本人的教学平台课程…":"暂无课程，可点上方「刷新」重新同步。",14,SUB));
        }
        for(JSONObject c:shown){
            String cid=c.optString("cid"),term=c.optString("term");
            JSONObject position=map.optJSONObject(cid);
            String desc=(term.isEmpty()?"":term+"  ·  ")+"课程 "+cid;
            if(position!=null)desc+="\n"+position.optString("name")+"\n"+coords(position);
            entry(card(),"pin",c.optString("title"),desc,position==null?"设置":"管理",()->editRoom(a,c,position));
            space(body,9);
        }
        boolean old=false;
        for(Iterator<String> iter=map.keys();iter.hasNext();){
            String id=iter.next();if(active.contains(id))continue;
            if(!old){heading("已不在课表中的位置",null,null);old=true;}
            JSONObject p=map.optJSONObject(id);
            entry(card(),"pin",p.optString("title","课程 "+id),coords(p),"删除",()->deleteRoom(a,id,p));
            space(body,9);
        }
    }
    void deleteRoom(Store.Account owner,String id,JSONObject point){
        if(!idle())return;
        ask("删除此课程位置？",point.optString("name")+"  "+coords(point),"删除",()->{
            toast(store.room(owner,id,null)?"已删除课程位置":"删除失败，请重试");render(false);
        });
    }
    void editRoom(Store.Account owner,JSONObject course,JSONObject old){
        if(!idle())return;
        String id=course.optString("cid");
        PickLocation persist=p->{
            if(!idle())return;
            Attendance.put(p,"title",course.optString("title"));
            boolean ok=store.room(owner,id,p);
            toast(!ok?"未能保存，请刷新课程":store.radarMode()==2?"已更新本课位置":"已保存，启用课程位置后生效");
            render(false);
        };
        String[] choices=old==null?new String[]{"保存手机当前位置","手动填写教室坐标"}:
            new String[]{"更新为手机当前位置","编辑名称和坐标","删除此位置"};
        choose(course.optString("title"),choices,i->{
            if(i==0)obtain(p->positionInput(course,p,persist));
            else if(i==1)positionInput(course,old,persist);
            else deleteRoom(owner,id,old);
        });
    }
    interface PickLocation{void on(JSONObject p);}
    void positionInput(JSONObject course,JSONObject p,PickLocation use){
        LinearLayout l=col();pad(l,23,8);
        put(l,txt(course.optString("title")+"  ·  请先填纬度，再填经度",13,SUB));
        EditText name=field(l,"备注，如教室名称",p==null?"":p.optString("name",""),InputType.TYPE_CLASS_TEXT);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(36)});
        int type=InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL|InputType.TYPE_NUMBER_FLAG_SIGNED;
        EditText lat=field(l,"纬度（-90 至 90）",p==null?"":String.valueOf(p.optDouble("lat")),type);
        EditText lon=field(l,"经度（-180 至 180）",p==null?"":String.valueOf(p.optDouble("lon")),type);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("保存课程位置").setView(l)
            .setNegativeButton("取消",null).setPositiveButton("保存",null).show();
        d.getButton(-1).setOnClickListener(v->{
            try{
                double a=Double.parseDouble(lat.getText().toString()),b=Double.parseDouble(lon.getText().toString());
                if(!Rules.point(a,b))throw new IllegalArgumentException();
                String label=name.getText().toString().trim();
                JSONObject pos=Store.obj("name",label.isEmpty()?"课堂位置":label,"lat",a,"lon",b);
                use.on(pos);
                d.dismiss();
            }catch(Exception e){lat.setError("请检查经纬度数值");}
        });
    }
    void needLocation(Runnable next){
        if(Locator.permission(this)){next.run();return;}
        grant=next;
        requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},104);
    }
    void obtain(PickLocation use){
        needLocation(()->{
            final AlertDialog dialog=new AlertDialog.Builder(this).setTitle("正在定位").setMessage("等待手机返回精确位置，最长约 18 秒。").setNegativeButton("取消",null).show();
            Future<?> task=io.submit(()->{
                try{
                    JSONObject pos=Locator.fix(this);
                    runOnUiThread(()->{
                        if(!dialog.isShowing()||isDestroyed()||isFinishing())return;
                        dialog.dismiss();
                        if(pos!=null)use.on(pos);
                        else info("没有获取到位置","雷达签到请到教学平台手动完成。保存课程位置时也可手动填写教室坐标。");
                    });
                }catch(InterruptedException ignored){}
            });
            dialog.setOnDismissListener(d->task.cancel(true));
        });
    }
    void send(WatchService s,Engine.Action a){
        if(WatchService.running!=s){toast("监控已停止");return;}
        toast(s.act(a)?"正在重新核对签到状态":"已在处理中");
    }
    void manual(WatchService s,Rules.Item it){
        if(it.kind==Rules.NUMBER){
            input("输入数字码",it.title+"\n填写课堂上的 4 位数字，提交时跳过等待。","",true,"提交",v->{
                if(!Rules.code(v))throw new IllegalArgumentException();
                send(s,new Engine.Action(it,false,v,null));
            });return;
        }
        if(it.kind==Rules.RADAR)obtain(p->ask("使用手机定位签到？",it.title+"\n"+coords(p)+"\n本次只提交一次，失败请去教学平台签到。",
                "提交",()->send(s,new Engine.Action(it,false,null,p))));
    }
    void notificationSettings(){
        try{startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));}
        catch(ActivityNotFoundException ex){startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
    }
    void startWatch(){
        if(store.current()==null){login();return;}
        if(!idle())return;
        String number=store.yes("number",true)?"推送后自动提交":"仅提醒";
        String summary="当前账号　"+store.current().name+"\n数字签到　"+number+"\n雷达签到　"+radarName()+"\n提交条件　"+Rules.waitLabel(waitValue())+
            "\n\n数字签到必须在老师发起前开始监控。雷达签到最多提交一次，请本人到课后使用。";
        ask("开始本次监控？",summary,"开始",()->{
            if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},103);
            else prepare();
        });
    }
    void prepare(){
        if(store.radarMode()!=0&&!Locator.permission(this)){needLocation(this::launch);return;}
        launch();
    }
    void launch(){
        if(launching||WatchService.running!=null)return;
        try{
            Intent watch=new Intent(this,WatchService.class);
            if(WatchService.pausedFor(store.current())!=null)watch.setAction(WatchService.RESUME);
            startForegroundService(watch);
            launching=true;
            h.postDelayed(()->{launching=false;if(visible)render(false);},450);
        }catch(RuntimeException e){toast("启动失败，请回到应用前台后重试");}
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] result){
        super.onRequestPermissionsResult(code,names,result);
        if(code==103){
            if(result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED)prepare();
            else ask("暂未开启通知","离开首页后可能看不到课堂提醒。可在设置页开启通知。","继续监控",this::prepare);
        }
        if(code==104){
            Runnable next=grant;grant=null;
            if(Locator.permission(this)&&next!=null)next.run();
            else toast("未获得精确定位权限，请到教学平台手动签到");
        }
    }
    void privacy(){
        info("隐私与使用说明","课点签到为非官方客户端。请遵守课堂规定，仅在本人到课时使用。\n\n账号由学校网页认证。课程和签到记录通过教学平台读取。仅在本机加密保存会话、设置、课程位置及最近 120 条签到记录，包含收到的数字码和签到人数，不保存班级名单。移除账号同时删除该账号数据。\n\n数字签到必须在老师发起前开启监控。暂停会断开推送，历史记录保留已收到的码，错过的推送无法补收。记录页可以清空本机历史。重新同步会再次获取平台提供的数据。\n\n课程位置按账号、课程分别保存。雷达模式仅在需要定位时读取手机位置，匹配本课位置后才使用保存的坐标。每项雷达签到最多提交一次，失败请立刻在教学平台手动签到。签到结果以平台为准。");
    }
    void licenses(){
        StringBuilder text=new StringBuilder();
        try{
            for(String f:new String[]{"ABOUT.txt","LICENSE","THIRD_PARTY_LICENSES","APACHE-2.0.txt"}){
                try(BufferedReader r=new BufferedReader(new InputStreamReader(getAssets().open(f),"UTF-8"))){
                    String line;while((line=r.readLine())!=null)text.append(line).append('\n');text.append('\n');
                }
            }
        }catch(IOException e){toast("未能打开许可");}
        info("开源许可",text.toString());
    }
}

