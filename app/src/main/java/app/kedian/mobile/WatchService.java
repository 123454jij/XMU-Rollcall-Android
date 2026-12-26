package app.kedian.mobile;

import android.app.*;
import android.os.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import javax.net.ssl.*;

public final class WatchService extends Service implements Engine.Events {
    static final String PAUSE="app.kedian.mobile.PAUSE", RESUME="app.kedian.mobile.RESUME";
    interface ClientFactory {Api create(String cookies);}
    static volatile ClientFactory clients=Api::new;
    /** In-process only. A pause holds no Activity, session cookie, code, or location. */
    static final class Paused {
        final String id;
        final long elapsed;
        final int polls;
        final Set<String> attempted;
        Paused(WatchService service){
            id=service.user.id;
            elapsed=service.now()-service.start;
            polls=service.polls;
            attempted=new HashSet<>(service.engine.attempted);
        }
    }
    private static volatile Paused paused;
    static Paused pausedFor(Store.Account account){
        Paused p=paused;
        return p!=null&&account!=null&&p.id.equals(account.id)?p:null;
    }
    static final class Reminder {
        final String uid,key,title,message;
        Reminder(String id,Rules.Item item,String msg){uid=id;key=item.key;title=item.title;message=msg;}
    }
    static volatile Reminder reminder;
    static void resetSession(){paused=null;lastNote="";reminder=null;revision++;}
    static volatile WatchService running;
    static volatile String lastNote="";
    static volatile long revision;
    final Handler main=new Handler(Looper.getMainLooper());
    final Semaphore kick=new Semaphore(0);
    private volatile boolean closed;
    volatile long start,checked,next;
    volatile String status="正在核对账号";
    volatile int polls;
    volatile Engine engine;
    volatile Push push;
    private Store store;
    private Store.Account user;
    private Api api;
    private Thread worker;
    private NotificationManager notices;
    private int noticeId=50;
    public IBinder onBind(Intent i){return null;}
    public void onCreate(){
        super.onCreate();notices=getSystemService(NotificationManager.class);
        NotificationChannel ch=new NotificationChannel("watch","监控状态",NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);notices.createNotificationChannel(ch);
        notices.createNotificationChannel(new NotificationChannel("events","课堂签到提醒",NotificationManager.IMPORTANCE_HIGH));
    }
    private Notification notification(String title,String info,boolean ongoing){
        PendingIntent tap=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b=new Notification.Builder(this,ongoing?"watch":"events").setContentTitle(title)
            .setContentText(info).setSmallIcon(R.drawable.notify).setColor(0xff007565).setContentIntent(tap)
            .setOngoing(ongoing).setAutoCancel(!ongoing).setShowWhen(!ongoing).setVisibility(Notification.VISIBILITY_PRIVATE);
        if(ongoing){
            PendingIntent halt=PendingIntent.getService(this,1,new Intent(this,WatchService.class).setAction(PAUSE),PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"暂停监控",halt).build());
        }
        return b.build();
    }
    public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null){finishWatch("监控已停止",false);return START_NOT_STICKY;}
        if(PAUSE.equals(intent.getAction())){
            if(running==this)pauseWatch();else stopSelf(startId);
            return START_NOT_STICKY;
        }
        if(worker!=null)return START_NOT_STICKY;
        store=Store.get(this);user=store.current();
        int radar=store.radarMode();
        try{
            Notification n=notification("课点签到 · 正在连接","正在核对当前账号",true);
            if(Build.VERSION.SDK_INT>=29){
                int type=ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
                if(radar!=0 && Locator.permission(this))type|=ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
                startForeground(24,n,type);
            }else startForeground(24,n);
        }catch(RuntimeException e){finishWatch("无法启动前台服务，请检查系统权限和使用时长",true);return START_NOT_STICKY;}
        if(user==null){finishWatch("请先登录厦大账号",false);return START_NOT_STICKY;}
        if(radar!=0 && !Locator.permission(this)){finishWatch("请允许精确定位，或切换雷达模式",true);return START_NOT_STICKY;}
        String device=store.str("device","");
        if(device.isEmpty()){device=UUID.randomUUID().toString();store.set("device",device);}
        Paused previous=RESUME.equals(intent.getAction())?pausedFor(user):null;
        if(RESUME.equals(intent.getAction())&&previous==null){
            finishWatch("上次监控已结束，请重新开始",false);return START_NOT_STICKY;
        }
        api=clients.create(user.cookies);
        push=new Push(api,this::wake);
        push.codes.onCode=(course,task,code)->{
            if(!closed&&store.received(user,course,task,code))revision++;
        };
        engine=new Engine(api,push.codes,this,device,user.wait,store.yes("number",true),radar,store.enrolledRooms());
        long elapsed=previous==null?0:previous.elapsed;
        if(previous!=null){
            polls=previous.polls;
            engine.attempted.addAll(previous.attempted);
        }
        start=now()-elapsed;paused=null;running=this;lastNote="";revision++;
        int minutes=store.num("timer",0);
        if(minutes>0){
            long remain=60000L*minutes-elapsed;
            if(remain<=0){finishWatch("已按定时设置停止",true);return START_NOT_STICKY;}
            main.postDelayed(()->finishWatch("已按定时设置停止",true),remain);
        }
        worker=new Thread(()->runLoop(),"course-watch");worker.start();
        return START_NOT_STICKY;
    }
    public long now(){return SystemClock.elapsedRealtime();}
    public boolean stopped(){return closed;}
    public JSONObject locate()throws InterruptedException{
        message("正在获取当前位置");
        return Locator.fix(this);
    }
    void wake(){if(!closed && kick.availablePermits()==0)kick.release();}
    boolean act(Engine.Action action){
        if(!closed&&engine!=null&&engine.request(action)){wake();return true;}
        return false;
    }
    private void update(String title,String content,int id){
        if(Looper.myLooper()!=Looper.getMainLooper()){
            main.post(()->{if(!closed)update(title,content,id);});
            return;
        }
        if(!closed||id==25)try{notices.notify(id,notification(title,content,id==24));}catch(SecurityException ignored){}
    }
    public void event(String title,String msg,int level){
        if(closed||user==null)return;
        revision++;
        update(title,msg,50+((noticeId++)%12));
    }
    @Override public void radarWarning(Rules.Item item,String reason){
        if(closed)return;
        reminder=new Reminder(user.id,item,reason);
        event(item.title,reason,3);
    }
    @Override public boolean used(String key){return store.radarUsed(user,key);}
    @Override public boolean reserve(String key){return !closed&&store.claimRadar(user,key);}
    @Override public void remember(Rules.Item item,String code,String state){
        if(closed)return;
        Reminder last=reminder;
        if(last!=null&&user.id.equals(last.uid)&&last.key.equals(item.key)&&(item.signed||item.expired))reminder=null;
        if(store.note(user,item,code,state))revision++;
    }
    private void message(String msg){
        status=msg;revision++;
        if(!closed)update("课点签到 · 监控中",msg,24);
    }
    public void rowsChanged(){if(!closed)revision++;}
    List<Engine.Row> rows(){return engine==null?Collections.emptyList():engine.rows;}
    private void runLoop(){
        int failures=0;
        boolean connected=false;
        String saved=user.cookies;
        while(!closed){
            int delay;
            boolean retrying=false;
            try{
                if(!connected){
                    JSONObject p=api.profile();
                    if(!user.id.equals(Rules.id(p.opt("id"))))throw new Api.Problem(401,0);
                    if(closed)return;
                    connected=true;push.open();
                    if(closed)return;
                }
                engine.tick();
                if(closed)return;
                if(!api.cookie().isEmpty()&&!api.cookie().equals(saved)){
                    synchronized(store){
                        Store.Account current=store.current();
                        if(!closed&&current!=null&&user.id.equals(current.id)){
                            saved=api.cookie();store.storeUser(user.id,user.name,saved,current.wait);
                        }
                    }
                }
                polls++;checked=System.currentTimeMillis();failures=0;
                int count=rows().size();
                message(count>0?"发现 "+count+" 项课堂签到":"暂时没有新的签到");
                delay=engine.quick?5:store.num("interval",60);
            }catch(InterruptedException e){return;}
            catch(Exception error){
                if(closed)return;
                Api.Problem p=error instanceof Api.Problem?(Api.Problem)error:null;
                if(p!=null && p.auth){
                    end("登录已失效或无访问权限，请重新登录");return;
                }
                if(error instanceof SSLHandshakeException||error instanceof SSLPeerUnverifiedException){
                    end("无法验证学校服务器的证书，已停止连接");return;
                }
                if(p!=null&&!p.retry){end("平台返回 "+p.status+"，请稍后检查");return;}
                if(!(error instanceof IOException)){
                    end(error instanceof JSONException?"平台返回格式有变化，请在教学平台核对":"监控出错，已停止本次任务");return;
                }
                if(!store.yes("retry",true)||++failures>10){end("网络连接失败，请检查后重试");return;}
                delay=Rules.backoff(failures);
                if(p!=null)delay=Math.max(delay,p.retryAfter);
                retrying=true;
                message("网络异常，"+delay+" 秒后重试（"+failures+"/10）");
            }
            next=now()+1000L*delay;
            try{
                if(retrying)Thread.sleep(delay*1000L);
                else kick.tryAcquire(delay,TimeUnit.SECONDS);
                kick.drainPermits();
            }catch(InterruptedException ex){return;}
        }
    }
    private void end(String reason){main.post(()->finishWatch(reason,true));}
    void pauseWatch(){
        if(!closed&&running==this)shutdown("监控已暂停",false,true);
    }
    void finishWatch(String reason,boolean alert){
        shutdown(reason,alert,false);
    }
    // Closing pooled TLS connections can do network I/O. Mark all requests
    // cancelled immediately but never perform that cleanup on the Android UI thread.
    private void disconnect(){
        api.stopped=true;
        new Thread(()->{
            if(worker!=null)worker.interrupt();
            try{if(push!=null)push.stop();}
            catch(RuntimeException err){android.util.Log.w("Watch","Push cleanup failed: "+err.getClass().getSimpleName());}
            try{api.close();}
            catch(RuntimeException err){android.util.Log.w("Watch","HTTP cleanup failed: "+err.getClass().getSimpleName());}
        },"course-disconnect").start();
    }
    private void shutdown(String reason,boolean alert,boolean pause){
        if(!closed){
            closed=true;
            if(api!=null)disconnect();
            if(pause)paused=new Paused(this);
            lastNote=pause?"":reason;
            if(running==this)running=null;
            revision++;main.removeCallbacksAndMessages(null);
            if(alert)update("课点签到 · 监控结束",reason,25);
            stopForeground(STOP_FOREGROUND_REMOVE);
        }
        stopSelf();
    }
    @Override public void onTimeout(int startId,int fgsType){finishWatch("已达系统后台运行时限",true);}
    @Override public void onDestroy(){if(!closed)finishWatch("监控已停止",false);super.onDestroy();}
}

