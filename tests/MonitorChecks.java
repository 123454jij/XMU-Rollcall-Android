package app.kedian.mobile;

import android.app.*;
import android.content.*;
import android.os.*;
import android.service.notification.StatusBarNotification;
import android.view.*;
import android.widget.TextView;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import okhttp3.*;
import org.json.*;

/** Exercises the shipped Activity, Service, notification and push listener on
 * a blank emulator. Only the network client is replaced. */
final class MonitorChecks {
    private final Instrumentation test;
    private final Store store;
    private final boolean screenshots;
    private MainActivity screen;
    private final AtomicReference<Fixture> latest=new AtomicReference<>();
    private final AtomicInteger submissions=new AtomicInteger();
    MonitorChecks(Instrumentation t,Store s,boolean capture){
        test=t;store=s;screenshots=capture;
    }
    private final class Fixture extends Api {
        final CountDownLatch ready=new CountDownLatch(1),closed=new CountDownLatch(1);
        volatile WebSocketListener listener;
        volatile WebSocket channel;
        volatile boolean cancelled,mainThread,confirmed,block,blocked;
        Fixture(String session){super(session);}
        @Override JSONObject profile(){return Store.obj("id",901,"name","测试账号");}
        @Override List<Rules.Item> active()throws IOException,JSONException{
            if(block){
                blocked=true;
                try{Thread.sleep(60000);}catch(InterruptedException ex){throw new InterruptedIOException();}
            }
            JSONObject row=Check.row(11,1).put("course_title","测试课程");
            if(confirmed)row.put("status","on_call_fine");
            return Collections.singletonList(new Rules.Item(row));
        }
        @Override int[] counts(String rid){throw new AssertionError("unexpected counts");}
        @Override void answer(Rules.Item item,String code,JSONObject point,String device){
            if(!"0058".equals(code)||!"70/11".equals(item.key))throw new AssertionError("unexpected submission");
            submissions.incrementAndGet();
        }
        @Override WebSocket openSocket(WebSocketListener l){
            listener=l;
            channel=(WebSocket)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{WebSocket.class},
                (proxy,method,args)->{
                    mainThread|=Looper.myLooper()==Looper.getMainLooper();
                    if("send".equals(method.getName()))return true;
                    if("cancel".equals(method.getName())){cancelled=true;return null;}
                    throw new AssertionError(method.getName());
                });
            ready.countDown();
            return channel;
        }
        void join()throws Exception{
            Check.verify(ready.await(45,TimeUnit.SECONDS),"mock socket connected");
            packet("0{}");packet("40/schoolTimeTable,{}");
        }
        void packet(String message){listener.onMessage(channel,message);}
        @Override void close(){
            mainThread|=Looper.myLooper()==Looper.getMainLooper();
            super.close();
            closed.countDown();
        }
    }
    private void ui(Runnable action){
        AtomicReference<Throwable> err=new AtomicReference<>();
        test.runOnMainSync(()->{try{action.run();}catch(Throwable e){err.set(e);}});
        if(err.get()!=null)throw new AssertionError(err.get());
    }
    private static View find(View view,String name,boolean click){
        if(view.getVisibility()!=View.VISIBLE)return null;
        if((!click||view.isClickable())&&(name.equals(view.getContentDescription())||
              view instanceof TextView&&name.contentEquals(((TextView)view).getText())))return view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                View result=find(group.getChildAt(i),name,click);
                if(result!=null)return result;
            }
        }
        return null;
    }
    private boolean shows(String text){return present(text,false);}
    private boolean present(String text,boolean button){
        AtomicBoolean seen=new AtomicBoolean();
        ui(()->seen.set(find(screen.getWindow().getDecorView(),text,button)!=null));
        return seen.get();
    }
    private void tap(String text){
        ui(()->{
            View button=find(screen.getWindow().getDecorView(),text,true);
            if(button==null||!button.performClick())throw new AssertionError("not clickable: "+text);
        });
    }
    private void await(String task,BooleanSupplier done){
        long end=SystemClock.elapsedRealtime()+45000;
        while(!done.getAsBoolean()){
            if(SystemClock.elapsedRealtime()>end)throw new AssertionError("timed out: "+task);
            SystemClock.sleep(120);
        }
        Check.verify(true,task);
    }
    private void capture(String stage)throws Exception{
        if(!screenshots)return;
        test.waitForIdleSync();
        SystemClock.sleep(350);
        android.graphics.Bitmap image=test.getUiAutomation().takeScreenshot();
        if(image==null)return;
        try(OutputStream out=new FileOutputStream(new File(test.getTargetContext().getExternalFilesDir(null),stage+".png"))){
            image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
        }finally{image.recycle();}
    }
    private void checkPaused(Fixture api,String oldCode)throws Exception{
        await("paused home screen",()->WatchService.running==null&&shows("监控已暂停")&&present("继续监控",true));
        Check.verify(api.closed.await(30,TimeUnit.SECONDS)&&api.cancelled&&!api.mainThread,"cleanup off UI thread");
        Check.verify(!screen.isFinishing()&&!screen.isDestroyed()&&shows("测试账号"),"same Activity and account");
        Check.verify(!shows(oldCode)&&!shows("签到码"),"pause hides digits");
    }
    private Fixture connected(Fixture old)throws Exception{
        await("watch active",()->latest.get()!=null&&latest.get()!=old&&WatchService.running!=null&&present("暂停监控",true));
        Fixture f=latest.get();f.join();return f;
    }
    private Notification.Action pauseAction(){
        NotificationManager nm=screen.getSystemService(NotificationManager.class);
        for(StatusBarNotification n:nm.getActiveNotifications()){
            Notification note=n.getNotification();
            if(n.getId()==24&&note.actions!=null)for(Notification.Action a:note.actions){
                if("暂停监控".contentEquals(a.title))return a;
            }
        }
        return null;
    }
    void run()throws Exception{
        WatchService.ClientFactory real=WatchService.clients;
        try{
            WatchService.clients=cookie->{
                if(!"sid=offline".equals(cookie))throw new AssertionError("wrong fixture account");
                Fixture f=new Fixture(cookie);latest.set(f);return f;
            };
            store.storeUser("901","测试账号","sid=offline","0");
            Context context=test.getTargetContext();
            screen=(MainActivity)test.startActivitySync(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            await("initial screen",()->shows("开始监控"));
            ui(screen::launch);
            Fixture first=connected(null);
            first.packet(Check.start("0058"));
            await("code rendered on accepted card",()->submissions.get()==1&&shows("签到码")&&shows("0058"));
            first.confirmed=true;WatchService s=WatchService.running;s.wake();
            await("code retained on confirmed card",()->shows("已签到")&&shows("0058"));
            Check.verify(store.history().toString().contains("0058"),"code kept in attendance");
            for(StatusBarNotification n:screen.getSystemService(NotificationManager.class).getActiveNotifications()){
                Bundle extras=n.getNotification().extras;
                Check.verify(!String.valueOf(extras.getCharSequence(Notification.EXTRA_TEXT)).contains("0058"),"digits not in notification");
            }
            capture("confirmed");
            int count=s.polls;
            tap("暂停监控");checkPaused(first,"0058");
            WatchService.Paused paused=WatchService.pausedFor(store.current());
            Check.verify(paused!=null&&paused.polls>=count&&paused.elapsed>0,"pause keeps elapsed time and count");
            Check.verify(WatchService.pausedFor(new Store.Account(Store.obj("id",902)))==null,"pause is account scoped");
            capture("paused");
            first.packet(Check.start("0321"));
            Check.verify(s.rows().size()==1&&s.engine.displayCode(s.rows().get(0).item)==null,"late packet ignored");
            tap("继续监控");
            Fixture second=connected(first);
            await("resume timer and polls",()->WatchService.running.polls>paused.polls);
            Check.verify(WatchService.running.now()-WatchService.running.start>=paused.elapsed&&!shows("0058"),"fresh display on resume");
            second.packet(Check.start("0058"));
            await("same task is not auto-submitted twice",()->shows("0058")&&shows("之前已尝试提交，请先核对平台记录"));
            Check.verify(submissions.get()==1,"no double PUT");
            second.packet(Check.stop);
            await("teacher stop hides without waiting for next poll",()->!shows("0058")&&!shows("签到码"));
            second.block=true;WatchService.running.wake();
            await("pending request",()->second.blocked);
            if(screen.getSystemService(NotificationManager.class).areNotificationsEnabled()){
                await("notification action visible",()->pauseAction()!=null);
                pauseAction().actionIntent.send();
            }else context.startService(new Intent(context,WatchService.class).setAction(WatchService.PAUSE));
            checkPaused(second,"0058");
            store.set("number",false);
            tap("继续监控");
            Fixture third=connected(second);
            third.packet(Check.start("0049"));
            await("reminder display",()->shows("0049"));
            tap("暂停监控");checkPaused(third,"0049");
            tap("结束监控");
            await("end without leaving app",()->shows("开始监控")&&WatchService.pausedFor(store.current())==null);
            Check.verify(submissions.get()==1&&store.history().toString().contains("0049"),"reminder isolation");
        }finally{
            ui(()->{
                WatchService running=WatchService.running;
                if(running!=null)running.finishWatch("测试结束",false);
                WatchService.resetSession();
                if(screen!=null)screen.finish();
            });
            WatchService.clients=real;
            store.set("number",true);store.remove("901");
            test.getTargetContext().getSystemService(NotificationManager.class).cancelAll();
        }
    }
}
