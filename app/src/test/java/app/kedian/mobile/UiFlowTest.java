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
    @Before public void init()throws Exception{
        WatchService.resetSession();
        Store.instance=null;
        RuntimeEnvironment.getApplication().getSharedPreferences("vault",Context.MODE_PRIVATE).edit().clear().commit();
        WatchService.clients=cookie->mock=new ApiFixture(cookie);
        vault=Store.get(RuntimeEnvironment.getApplication());
        if(vault.readError){
            // A test-only AES key exercises storage without an Android Keystore provider on the JVM.
            java.lang.reflect.Field key=Store.class.getDeclaredField("key");key.setAccessible(true);
            key.set(vault,javax.crypto.KeyGenerator.getInstance("AES").generateKey());vault.readError=false;
        }
        vault.storeUser("911","测试账号","sid=fixture","0");
        assertFalse(vault.writeError);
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
        assertTrue(vault.history().toString().contains("0031"));
        assertEquals(1,vault.history().size());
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
    @Test public void historyShowsOnlyClassesAndTheirCodes()throws Exception{
        assertTrue(sees("数字签到必须在老师发起前开启监控"));
        WatchService s=start(false);code(s,"0031");
        eventually("saved push",()->vault.history().toString().contains("0031")&&mock.answers==1);
        mock.known=true;s.wake();
        eventually("confirmed",()->sees("已签到"));
        pause(s,false);tap("结束监控");
        Store.Account a=vault.current();
        assertEquals(1,vault.history().size());
        JSONObject row=vault.history().get(0);
        assertEquals("已签",row.getString("status"));
        assertFalse(vault.history().toString().contains("监控"));
        assertTrue(vault.note(a,new Rules.Item(Store.obj("course_id",71,"rollcall_id",12,"course_title","另一门课",
                "is_expired",true,"status","absent","rollcall_time","2026-01-05T10:12:00+08:00")),null,Attendance.ABSENT));
        vault.syncHistory(a,Collections.emptyList(),true);
        tap("记录");advance(500);
        assertTrue(sees("签到记录"));assertTrue(sees("签到码  0031"));assertTrue(sees("另一门课"));
        assertFalse(sees("暂停监控"));assertFalse(sees("结束监控"));
        tap("缺勤");assertTrue(sees("另一门课"));assertFalse(sees("签到码  0031"));
        tap("数字码");assertFalse(sees("另一门课"));assertTrue(sees("签到码  0031"));
        tap("首页");assertFalse(sees("签到码  0031"));
    }
    @Test public void coursePositionAndAccountIsolation()throws Exception{
        Store.Account a=vault.current();
        List<JSONObject> courses=Attendance.courses(Store.obj("courses",new JSONArray()
            .put(Store.obj("id",70,"name","微积分 I-1","is_current_semester",true))
            .put(Store.obj("id",71,"name","大学英语 A1","is_current_semester",true))));
        assertTrue(vault.syncCourses(a,courses));
        assertTrue(vault.room(a,"70",Store.obj("name","教室甲","lat",24.501,"lon",118.101)));
        assertTrue(vault.room(a,"71",Store.obj("name","教室乙","lat",24.601,"lon",118.201)));
        home.places();advance(1200);
        assertTrue(sees("课程位置")&&sees("微积分 I-1")&&sees("大学英语 A1"));
        assertEquals(2,vault.rooms().length());
        assertEquals("教室乙",vault.rooms().getJSONObject("71").getString("name"));
        assertFalse(vault.room(a,"72",Store.obj("lat",24.501,"lon",118.101)));
        vault.room(a,"70",Store.obj("name","调课教室","lat",24.601,"lon",118.103));
        assertEquals("调课教室",vault.rooms().getJSONObject("70").getString("name"));
        vault.set("radarMode911",2);assertTrue(vault.claimRadar(a,"70/11"));assertFalse(vault.claimRadar(a,"70/11"));
        String raw=RuntimeEnvironment.getApplication().getSharedPreferences("vault",Context.MODE_PRIVATE).getAll().toString();
        assertTrue(raw.contains("body")&&!raw.contains("教室乙")&&!raw.contains("118.201")&&!raw.contains("sid=fixture"));
        vault.storeUser("912","第二账号","sid=second","0");
        assertEquals(0,vault.radarMode());assertEquals(0,vault.rooms().length());assertTrue(vault.courses().isEmpty());
        assertFalse(vault.syncCourses(a,courses));
        assertFalse(vault.radarUsed(vault.current(),"70/11"));
        vault.set("now","911");assertEquals(2,vault.radarMode());assertTrue(vault.radarUsed(a,"70/11"));
        vault.clearHistory(a);assertTrue(vault.radarUsed(a,"70/11"));
        vault.room(a,"70",null);assertEquals(1,vault.rooms().length());
        vault.room(a,"71",null);assertEquals(0,vault.rooms().length());assertEquals(0,vault.radarMode());
        vault.remove("911");vault.storeUser("911","重新添加","sid=again","0");
        assertFalse(vault.radarUsed(a,"70/11"));assertTrue(vault.courses().isEmpty());
    }
    @Test public void refreshShowsPlatformStatusWithNoMonitor()throws Exception{
        AtomicInteger requests=new AtomicInteger();
        WatchService.clients=cookie->new ApiFixture(cookie){
            @Override JSONObject get(String path){
                requests.incrementAndGet();
                if(path.startsWith("/api/my-courses?"))return Store.obj("courses",new JSONArray().put(Store.obj("id",70,"name","课堂 A")));
                if(path.startsWith("/api/course/70/student/911/rollcalls"))return Store.obj("rollcalls",new JSONArray().put(
                    Store.obj("id",11,"is_number",true,"is_expired",true,"rollcall_time","2026-10-05T14:20:00")));
                if(path.equals("/api/rollcall/11/student_rollcalls"))return Store.obj("number_code","0057","student_rollcalls",new JSONArray()
                    .put(Store.obj("user_id",911,"rollcall_status","absent"))
                    .put(Store.obj("user_id",101,"rollcall_status","on_call")));
                throw new AssertionError(path);
            }
        };
        tap("记录");
        eventually("synced platform record",()->!SchoolSync.running()&&sees("签到码  0057"));
        assertTrue("course name",sees("课堂 A"));
        assertTrue("class count",sees("1 / 2 人"));
        assertTrue("summary uses the same snapshot",sees("共 1 次  ·  缺勤 1 次"));
        assertTrue(sees("10-05 14:20 · 数字签到")||sees("26-10-05 14:20 · 数字签到"));
        assertEquals(3,requests.get());assertNull(WatchService.running);
        tap("雷达坐标  ›");assertTrue(sees("课堂 A"));assertEquals(3,requests.get());
        tap("‹  返回");assertTrue(sees("签到记录"));assertEquals(3,requests.get());
    }
    @Test public void fastPushAndRemovedCourse()throws Exception{
        Store.Account a=vault.current();
        vault.syncCourses(a,Attendance.courses(Store.obj("courses",new JSONArray().put(Store.obj("id",70,"name","短时签到课")))));
        vault.set("number",false);
        WatchService s=start(false);
        String event=packet("number_rollcall_start","0012").replace("\"rollcall_id\":11","\"rollcall_id\":99");
        assertTrue(s.push.codes.receive(event,s.now()));
        assertTrue(s.push.codes.receive(packet("instructor_stop_rollcall","").replace("\"rollcall_id\":11","\"rollcall_id\":99"),s.now()));
        assertTrue(vault.history().toString().contains("0012"));
        assertNull(s.push.codes.read("70/99",s.now()));
        assertFalse(vault.received(a,"71","99","0031"));
        pause(s,false);
        assertTrue(vault.room(a,"70",Store.obj("lat",24.5,"lon",118.2,"name","测试教室")));
        assertEquals(1,vault.enrolledRooms().length());vault.syncCourses(a,Collections.emptyList());
        assertEquals(1,vault.rooms().length());assertEquals(0,vault.enrolledRooms().length());
    }
    @Test public void radarFailureReachesHome()throws Exception{
        WatchService s=start(false);
        Rules.Item item=new Rules.Item(Store.obj("course_id",70,"rollcall_id",32,"course_title","雷达示例",
                "status","absent","is_expired",false,"is_radar",true));
        s.radarWarning(item,"雷达签到未通过，"+Engine.HANDOFF);
        advance(1100);
        assertTrue(sees("打开教学平台"));assertTrue(sees("雷达签到未通过，"+Engine.HANDOFF));
        tap("知道了");assertFalse(sees("打开教学平台"));pause(s,true);
    }
    @After public void cleanup(){
        if(WatchService.running!=null)WatchService.running.finishWatch("测试结束",false);
        if(active!=null)active.destroy();
        if(app!=null)app.pause().stop().destroy();
        WatchService.resetSession();WatchService.clients=Api::new;
        Store.instance=null;
    }
}
