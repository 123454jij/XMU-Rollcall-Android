package app.kedian.mobile;
import static org.junit.Assert.*;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadow.api.Shadow;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import org.json.*;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={30,35},manifest=Config.NONE,qualifiers="zh-rCN-w360dp-h760dp")
@LooperMode(LooperMode.Mode.PAUSED)
public class UiFlowTest {
    private static String packet(String name,String value){
        JSONObject payload=Store.obj("course_id",70,"rollcall_id",11,"number_code",value);
        return "42"+Rules.NS+","+new JSONArray().put(name).put(payload);
    }
    static class ApiFixture extends Api {
        volatile boolean known=false, cancelled, closedOnMain, stoppedIO;
        volatile int answers,starts;
        volatile String code;
        ApiFixture(String cookies){super(cookies);}
        @Override JSONObject profile(){return Store.obj("id",911);}
        @Override List<Rules.Item> active()throws JSONException{
            JSONObject base=Store.obj("course_id",70,"rollcall_id",11,"course_title","测试课程",
                    "status","absent","is_expired",false,"is_number",true);
            if(known)base.put("status","on_call_fine");
            return Collections.singletonList(new Rules.Item(base));
        }
        @Override int[] counts(String id){return new int[]{10,50};}
        @Override void answer(Rules.Item i,String c,JSONObject p,String d){answers++;code=c;}
        @Override WebSocket openSocket(WebSocketListener listener){
            starts++;
            return (WebSocket)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{WebSocket.class},(v,m,a)->{
                if("cancel".equals(m.getName())){cancelled=true;return null;}
                if("send".equals(m.getName()))return true;
                throw new AssertionError(m.getName());
            });
        }
        @Override void close(){
            closedOnMain=Looper.myLooper()==Looper.getMainLooper();super.close();stoppedIO=true;
        }
    }
    MainActivity home;
    ActivityController<MainActivity> app;
    ServiceController<WatchService> active;
    ApiFixture mock;
    Store vault;
    View find(View v,String key,boolean button){
        if(v.getVisibility()!=View.VISIBLE)return null;
        if((!button||v.isClickable())&&(key.equals(v.getContentDescription())||(v instanceof TextView&&key.contentEquals(((TextView)v).getText()))))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){View found=find(g.getChildAt(i),key,button);if(found!=null)return found;}
        }
        return null;
    }
    boolean sees(String name){return find(home.getWindow().getDecorView(),name,false)!=null;}
    void tap(String name){View b=find(home.getWindow().getDecorView(),name,true);assertNotNull(name,b);assertTrue(b.performClick());}
    void advance(int ms){ShadowLooper.getShadowMainLooper().idleFor(ms,TimeUnit.MILLISECONDS);}
    void eventually(String name,BooleanSupplier predicate)throws Exception{
        for(int i=0;i<250;i++){
            advance(100);
            if(predicate.getAsBoolean())return;
            Thread.sleep(20);
        }
        fail(name);
    }
    @Before public void init(){
        WatchService.clients=cookie->mock=new ApiFixture(cookie);
        vault=Store.get(RuntimeEnvironment.getApplication());
        vault.storeUser("911","测试账号","sid=fixture","0");
        app=Robolectric.buildActivity(MainActivity.class).setup();
        home=app.get();
        advance(100);
        assertTrue(sees("开始监控"));
    }
    WatchService start(boolean resume)throws Exception{
        if(!resume)home.launch();else tap("继续监控");
        Intent intent=((ShadowApplication)Shadow.extract(RuntimeEnvironment.getApplication())).getNextStartedService();
        assertNotNull(intent);
        assertEquals(resume?WatchService.RESUME:null,intent.getAction());
        active=Robolectric.buildService(WatchService.class,intent).create().startCommand(0,1);
        WatchService s=active.get();
        eventually("started",()->s.polls>0&&mock.starts==1&&find(home.getWindow().getDecorView(),"暂停监控",true)!=null);
        return s;
    }
    void code(WatchService s,String value){assertTrue(s.push.codes.receive(packet("number_rollcall_start",value),s.now()));s.wake();}
    void pause(WatchService s,boolean notification)throws Exception{
        if(notification)s.onStartCommand(new Intent().setAction(WatchService.PAUSE),0,2);
        else tap("暂停监控");
        eventually("pause",()->mock.stoppedIO&&sees("监控已暂停")&&sees("继续监控"));
        assertSame(home,app.get());
        assertFalse(home.isFinishing());assertFalse(home.isDestroyed());assertNull(WatchService.running);
        assertFalse(mock.closedOnMain);assertTrue(mock.cancelled);
        assertFalse(sees("签到码"));assertTrue(sees("测试账号"));
        active.destroy();active=null;
    }
    @Test public void pauseResumeAndEnd()throws Exception{
        WatchService s=start(false);code(s,"0031");
        eventually("digits",()->sees("签到码")&&sees("0031")&&mock.answers==1);
        assertEquals("0031",mock.code);mock.known=true;s.wake();
        eventually("confirmed",()->sees("0031")&&sees("已签到"));
        assertFalse(vault.history().toString().contains("0031"));
        pause(s,false);
        WatchService.Paused saved=WatchService.pausedFor(vault.current());assertNotNull(saved);
        advance(120000);WatchService s2=start(true);
        assertTrue(s2.polls>saved.polls);assertTrue(s2.now()-s2.start<saved.elapsed+30000);
        assertFalse(sees("0031"));code(s2,"0031");
        eventually("fresh push",()->sees("0031"));assertEquals(0,mock.answers);
        s2.push.codes.receive(packet("instructor_stop_rollcall",""),s2.now());advance(1200);
        assertFalse(sees("0031"));pause(s2,true);
        tap("结束监控");assertNull(WatchService.pausedFor(vault.current()));assertTrue(sees("开始监控"));
    }
    @Test public void manualModeRotatesAndPauses()throws Exception{
        vault.set("number",false);
        WatchService s=start(false);code(s,"0005");
        eventually("reminder",()->sees("0005")&&sees("输入数字码"));
        assertEquals(0,mock.answers);
        app.pause().stop().restart().start().resume().visible();advance(1000);
        assertTrue(sees("0005"));assertEquals(0,mock.answers);
        pause(s,false);
        app.recreate();home=app.get();advance(1200);
        assertTrue(sees("继续监控"));assertFalse(sees("0005"));
        for(int i=0;i<3;i++){s=start(true);pause(s,i%2==1);}
        tap("结束监控");assertTrue(sees("开始监控"));
    }
    @Test public void pauseFreezesAutoStop()throws Exception{
        vault.set("timer",1);
        WatchService s=start(false);
        advance(15000);pause(s,false);
        WatchService.Paused p=WatchService.pausedFor(vault.current());
        assertNotNull(p);
        advance(100000);
        assertTrue(sees("继续监控"));assertNull(WatchService.running);
        WatchService again=start(true);
        long passed=again.now()-again.start;
        assertTrue(passed<60000);
        advance((int)(59900-passed));
        assertSame(again,WatchService.running);
        advance(1500);
        assertNull(WatchService.running);
        assertTrue(sees("开始监控"));assertFalse(home.isFinishing());
    }
    @After public void cleanup(){
        if(WatchService.running!=null)WatchService.running.finishWatch("测试结束",false);
        if(active!=null)active.destroy();
        if(app!=null)app.pause().stop().destroy();
        WatchService.resetSession();WatchService.clients=Api::new;
    }
}
