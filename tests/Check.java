package app.kedian.mobile;

import java.util.*;
import java.io.*;
import java.math.*;
import org.json.*;
import okhttp3.*;

public class Check {
    static int checks;
    static void verify(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
        checks++;
    }
    static JSONObject row(int id,int kind){
        return Store.obj("course_id",70,"rollcall_id",id,"course_title","测试课程","status","absent",
                "is_expired",false,"is_number",kind==1,"is_radar",kind==2);
    }
    static String start(String value){
        return "42/schoolTimeTable,[\"number_rollcall_start\",{\"rollcall_id\":11,\"course_id\":70,\"number_code\":\""+value+"\"}]";
    }
    static String stop="42/schoolTimeTable,[\"instructor_stop_rollcall\",{\"rollcall_id\":11,\"course_id\":70}]";
    static final JSONObject spot=Store.obj("lat",24.3,"lon",118.0);
    static class Fake extends Api implements Engine.Events{
        List<Rules.Item> live=new ArrayList<>();
        Rules.CodeCache cache=new Rules.CodeCache();
        int[] attendance={1,40};
        int submissions,countQueries,reads;
        boolean terminate,loseResponse,move,emptyLocation;
        Runnable atCounts;
        int fail;
        long now=100;
        String code;
        JSONObject point;
        List<String> log=new ArrayList<>();
        Fake(){super("session=example");}
        void live(JSONObject... rows)throws Exception{
            live=Rules.items(Store.obj("rollcalls",new JSONArray(Arrays.asList(rows))));
        }
        @Override List<Rules.Item> active(){reads++;return live;}
        @Override int[] counts(String id){
            countQueries++;
            if(atCounts!=null)atCounts.run();
            if(terminate)cache.receive(stop,now);
            if(move)cache.receive(start("0137"),now);
            return attendance;
        }
        @Override void answer(Rules.Item it,String c,JSONObject p,String d)throws IOException{
            submissions++;code=c;point=p;
            if(loseResponse)throw new IOException("offline");
            if(fail>0)throw new Api.Problem(fail,0);
        }
        public long now(){return now;}
        public boolean stopped(){return false;}
        public void event(String s,String msg,int level){log.add(s+" "+msg);}
        public JSONObject locate(){return emptyLocation?null:spot;}
        Engine make(String wait,boolean auto,int radar){
            return new Engine(this,cache,this,"device",wait,auto,radar,Store.obj("71",Store.obj("lat",24.4,"lon",118.1),"70",spot));
        }
    }
    static void checkRules()throws Exception{
        verify(Rules.code("0000")&&!Rules.code(1234)&&!Rules.code("００００")&&!Rules.code("1234\n"),"only ASCII");
        verify(Rules.id(0).isEmpty()&&Rules.id(true).isEmpty()&&Rules.id("038").isEmpty()&&Rules.id(8L).equals("8"),"id");
        verify(Rules.threshold("10%",41)==5,"ceil");
        verify(Rules.threshold("0.5%",10)==1&&Rules.threshold("3",100)==3,"wait");
        verify(Rules.waitValue(" 10.00％ ").equals("10%")&&Rules.waitValue("0%").equals("0"),"normalization");
        for(String s:new String[]{"-2","0.5","99.999%","101%","null","5m","1e3",""}){
            try{Rules.waitValue(s);throw new AssertionError("accepted invalid wait");}catch(IllegalArgumentException good){checks++;}
        }
        int[] count=Rules.counts(Store.obj("data",Store.obj("student_rollcalls",new JSONArray()
                .put(Store.obj("status","on_call")).put(Store.obj("rollcall_status","on_call_fine")).put(Store.obj("updated_at",55)))));
        verify(count[0]==1&&count[1]==3,"only positive signed count");
        verify(Rules.counts(Store.obj("student_rollcalls",new JSONArray().put(1)))==null,"bad counts");
        verify(Rules.point(-90,180)&&!Rules.point(91,0)&&!Rules.point(Double.NaN,0)&&!Rules.point(0,Double.POSITIVE_INFINITY),"coords");
        verify(Rules.backoff(1)==5&&Rules.backoff(4)==40&&Rules.backoff(5)==60&&Rules.backoff(10)==60,"backoff");
        Rules.CodeCache c=new Rules.CodeCache();
        verify(!c.receive("invalid",1)&&!c.receive(start("123"),1)&&!c.receive(start("1234").replace("70","-1"),1),"ignore junk");
        verify(c.receive(start("0058"),200)&&"0058".equals(c.read("70/11",201))&&c.read("71/11",201)==null,"match");
        verify(c.receive(start("0001"),300)&&c.read("70/11",1800200)==null,"no extending expiry");
        verify(c.receive(stop,1801000)&&!c.receive(start("0123"),1802000),"stop");
        verify(c.receive(start("0123"),4000000),"tombstone expiry");
        verify(!c.receive(start("1234").replace("schoolTimeTable","chat"),4000001),"namespace");
        String login=new Api.Sso().loginUrl();
        verify(login.startsWith(Api.IDP)&&login.contains("state=")&&login.contains("code_challenge_method=S256")&&!login.contains("code_verifier"),"SSO request");
        verify(!new Api("demo=a=b; two=y").http.followRedirects(),"redirects off");
    }
    static void cases()throws Exception{
        Fake f=new Fake(); f.live(row(11,1));Engine e=f.make("10%",true,0);
        e.tick();verify(f.submissions==0 && e.rows.get(0).canSend,"missing code");
        f.cache.receive(start("0123"),100);e.tick();verify(e.quick&&e.rows.get(0).waiting&&f.submissions==0,"wait");
        f.move=true;f.attendance[0]=4;e.tick();verify(f.submissions==1&&"0137".equals(f.code),"latest code");
        e.tick();verify(f.submissions==1&&!e.rows.get(0).canSend,"dedup");
        f.live(row(11,1).put("status","on_call_fine"));e.tick();verify(e.rows.get(0).status.equals("已签到"),"confirmed");
        f.live(row(11,1));e.tick();verify(f.submissions==1,"stale list");
        verify(!f.log.toString().contains("0137"),"redact");
        f=new Fake();f.live(row(11,1));e=f.make("1",true,0);f.terminate=true;f.cache.receive(start("1234"),99);e.tick();
        verify(f.submissions==0,"stop while waiting");
        f=new Fake();f.live(row(11,1),row(12,2),row(13,3));e=f.make("0",false,0);
        f.cache.receive(start("1234"),99);e.tick();verify(f.submissions==0&&e.rows.size()==3&&!e.rows.get(2).canSend,"manual + QR");
        Engine.Action manual=new Engine.Action(f.live.get(0),false,"0007",null);
        verify(e.request(manual)&&!e.request(manual),"dedup user action");
        e.tick();verify(f.submissions==1&&"0007".equals(f.code),"leading zeros");
        e.request(new Engine.Action(f.live.get(1),false,null,spot));e.tick();
        verify(f.submissions==2&&f.point==spot,"manual location");
        f=new Fake(); f.live(row(11,1));e=f.make("0",true,0);
        e.request(new Engine.Action(f.live.get(0),false,"4000",null));f.live();e.tick();verify(f.submissions==0,"gone before send");
        f=new Fake(); f.live(row(11,1).put("is_expired",true),row(12,2).put("is_expired",true));
        e=f.make("0",true,1);f.cache.receive(start("0123"),99);e.tick();verify(f.submissions==0,"expired");
        f=new Fake(); f.live(row(15,2));e=f.make("9",true,1);e.tick();f.now=300200;e.tick();
        verify(f.submissions==0&&!e.rows.get(0).waiting,"wait timeout");
        e.tick();e.request(new Engine.Action(f.live.get(0),true,null,null));e.tick();
        verify(f.submissions==1&&f.point==spot,"skip wait");
        f=new Fake(); f.live(row(11,2));f.emptyLocation=true;e=f.make("0",true,1);e.tick();verify(f.submissions==0&&!e.rows.get(0).canSend&&e.rows.get(0).status.contains(Engine.HANDOFF),"no fix");
        f=new Fake();f.live(row(11,2));e=f.make("0",true,2);f.fail=422;e.tick();f.fail=0;e.tick();e.tick();
        verify(f.submissions==1&&f.point.optDouble("lat")==24.3&&!e.rows.get(0).canSend,"one matched room, no fallback");
        f=new Fake();f.live(row(11,1));e=f.make("0",true,0);f.cache.receive(start("0000"),99);f.loseResponse=true;
        try{e.tick();throw new AssertionError();}catch(IOException ok){checks++;}
        f.loseResponse=false;e.tick();verify(f.submissions==1&&e.rows.get(0).canSend,"uncertain result");
        f=new Fake();f.live(row(11,1).put("course_id",77));e=f.make("0",true,0);f.cache.receive(start("0011"),99);e.tick();
        verify(f.submissions==0,"wrong course");
    }
    static void visibleCodes()throws Exception{
        Fake f=new Fake();
        f.live(row(11,1),row(11,1).put("course_id",71),row(12,2),row(13,3));
        Engine e=f.make("0",false,0);
        e.tick();
        Rules.Item first=e.rows.get(0).item,other=e.rows.get(1).item;
        verify(e.displayCode(first)==null,"no placeholder digits");
        f.cache.receive(start("0019"),f.now);
        verify("0019".equals(e.displayCode(first))&&e.displayCode(other)==null,"new push reaches only its own card before poll");
        f.cache.receive(start("0732").replace("70","71"),f.now);
        f.cache.receive(start("1010").replace("\"rollcall_id\":11","\"rollcall_id\":12"),f.now);
        f.cache.receive(start("1011").replace("\"rollcall_id\":11","\"rollcall_id\":13"),f.now);
        e.tick();
        verify("0732".equals(e.displayCode(other))&&"0019".equals(e.displayCode(first))&&f.submissions==0,"independent reminder cards");
        verify(e.displayCode(e.rows.get(2).item)==null&&e.displayCode(e.rows.get(3).item)==null,"no digits on radar or QR");
        f.cache.receive(start("0246"),f.now);
        verify("0246".equals(e.displayCode(first)),"updated digits");
        f.cache.receive(stop,f.now);
        verify(e.displayCode(first)==null&&"0732".equals(e.displayCode(other)),"stop hides instantly in one course");
        f.now+=Rules.CodeCache.TTL;
        verify(e.displayCode(other)==null,"expiry without another network call");
        f=new Fake();f.live(row(11,1));e=f.make("10%",true,0);f.cache.receive(start("0358"),f.now);
        Engine waiting=e;
        f.atCounts=()->verify(waiting.rows.size()==1&&"0358".equals(waiting.displayCode(waiting.rows.get(0).item))
                &&!waiting.rows.get(0).canSend,"code visible before slow attendance request returns");
        e.tick();f.atCounts=null;verify(e.rows.get(0).waiting&&"0358".equals(e.displayCode(e.rows.get(0).item)),"code during wait");
        f.attendance[0]=8;e.tick();
        verify(f.submissions==1&&"0358".equals(e.displayCode(e.rows.get(0).item)),"code on submitted card");
        f.live(row(11,1).put("status","on_call_fine"));e.tick();
        verify(!e.rows.get(0).canSend&&"0358".equals(e.displayCode(e.rows.get(0).item)),"visible on confirmed card");
        f.live(row(11,1));e.tick();
        verify(f.submissions==1&&!e.rows.get(0).canSend&&!f.log.toString().contains("0358"),"no replay or digits in events");
        f.live(row(11,1).put("is_expired",true).put("status","on_call_fine"));e.tick();
        verify(e.rows.isEmpty()&&e.displayCode(first)==null,"expired confirmed rollcall purges cache");
        f=new Fake();f.live(row(11,1));e=f.make("0",true,0);f.cache.receive(start("0003"),f.now);e.tick();
        f.cache.clear();
        verify(e.displayCode(first)==null,"pause clears digits");
        Engine resumed=f.make("0",true,0);
        resumed.attempted.addAll(e.attempted);
        f.cache.receive(start("0003"),f.now);resumed.tick();
        verify(f.submissions==1&&resumed.rows.get(0).canSend,"no duplicate auto submission on resume");
        f.live(row(14,1));f.cache.receive(start("1234").replace("11","14"),f.now);resumed.tick();
        verify(f.submissions==2,"next rollcall still works on resume");
    }

    // Application interceptors return local fixtures. No network or school account is involved.
    static void httpFixtures()throws Exception{
        Api.Sso f=new Api.Sso();
        List<Request> seen=new ArrayList<>();
        OkHttpClient mock=Api.client().newBuilder().addInterceptor(chain->{
            Request req=chain.request();seen.add(req);
            String path=req.url().encodedPath();
            int status=200;
            Response.Builder res=new Response.Builder().protocol(Protocol.HTTP_1_1).request(req).message("fixture");
            String data="{}";
            if(path.endsWith("/token")){
                res.addHeader("Set-Cookie","IDP=discard; Secure; Path=/");data="{\"access_token\":\"fixture\"}";
            }else if(path.equals("/api/login")){
                res.addHeader("Set-Cookie","SID=one; Secure; HttpOnly; Path=/");
            }else if(path.equals("/api/profile")){
                data="{\"id\":89,\"name\":\"tester\"}";res.addHeader("Set-Cookie","SID=two; Secure; HttpOnly; Path=/");
            }else if(path.equals("/api/radar/rollcalls")){
                data=Store.obj("rollcalls",new JSONArray().put(row(11,1)).put(row(12,2))).toString();
            }else if(path.endsWith("student_rollcalls")){
                data="{\"student_rollcalls\":[{\"rollcall_status\":\"on_call_fine\"}]}";
            }else if(path.endsWith("answer_number_rollcall")||path.endsWith("/answer")){
                data="{\"success\":true}";
            }else if(path.endsWith("/auth")){
                status=302;res.header("Location","https://invalid.example/");
            }else if(path.endsWith("/throttle")){
                status=429;res.header("Retry-After","80");
            }else if(path.endsWith("/form")){
                data="<html>Login</html>";
            }else throw new AssertionError(path);
            return res.code(status).body(ResponseBody.create(Api.JSON,data)).build();
        }).build();
        Api client=new Api("",mock);
        client.login(f,"auth-fixture");
        verify(seen.get(0).url().toString().equals(Api.IDP+"token")&&seen.get(0).header("Cookie")==null,"code endpoint scope");
        verify(text(seen.get(0)).contains("code_verifier="+f.verifier),"PKCE correlation");
        verify(seen.get(1).url().toString().equals(Api.BASE+"/api/login?login=access_token"),"login");
        verify(!text(seen.get(1)).contains("auth-fixture")&&text(seen.get(1)).contains("fixture"),"token exchange");
        verify(client.cookie().equals("SID=one"),"cookie filter");
        verify(client.profile().getInt("id")==89&&seen.get(2).header("Cookie").equals("SID=one"),"profile");
        List<Rules.Item> items=client.active();
        verify(items.size()==2&&seen.get(3).header("Cookie").equals("SID=two"),"cookie rotation");
        verify(client.counts("11")[0]==1,"attendance");
        client.answer(items.get(0),"0038",null,"test-id");
        client.answer(items.get(1),null,spot,"test-id");
        Request a=seen.get(5),b=seen.get(6);
        verify(a.url().encodedPath().equals("/api/rollcall/11/answer_number_rollcall")&&a.method().equals("PUT")
            &&"0038".equals(new JSONObject(text(a)).getString("numberCode")),"number payload");
        verify(b.url().encodedPath().equals("/api/rollcall/12/answer")&&b.method().equals("PUT")
            &&24.3==new JSONObject(text(b)).getDouble("latitude")&&new JSONObject(text(b)).isNull("heading"),"position payload");
        verify(b.body().isOneShot(),"transport must not replay a radar request");
        verify(!text(b).contains("access_token")&&!text(b).contains("numberCode"),"payload isolation");
        try{client.get("/auth");throw new AssertionError();}catch(Api.Problem e){verify(e.auth&&e.status==302,"no redirects");}
        try{client.get("/form");throw new AssertionError();}catch(Api.Problem e){verify(e.auth,"html login");}
        try{client.get("/throttle");throw new AssertionError();}catch(Api.Problem e){verify(e.retry&&e.retryAfter==80,"rate limit");}
        client.close();
        try{client.profile();throw new AssertionError();}catch(InterruptedIOException ok){verify(seen.size()==10,"no network after close");}
    }
    static String text(Request r)throws IOException{
        okio.Buffer buf=new okio.Buffer();r.body().writeTo(buf);return buf.readUtf8();
    }

    static void historyCases()throws Exception{
        verify(!new Rules.Item(row(71,2).put("rollcall_status","on_leave")).pending,"conflicting live status prevents submission");
        verify(new Rules.Item(row(72,1).put("status","on_call_arrive_late")).signed,"late is already resolved");
        verify(Attendance.term("2026-2027学年 第一学期")==20261&&Attendance.term("2026-2")==20262,"term codes");
        verify(Attendance.time(Store.obj("created_at","2026-12-24 08:00:00"))==
            Attendance.time(Store.obj("rollcall_time","2026-12-24T00:00:00Z")),"China time");
        verify(Attendance.time(Store.obj("time",1234567890))==1234567890000L,"second timestamp");
        List<JSONObject> catalog=Attendance.courses(Store.obj("data",Store.obj("courses",new JSONArray()
            .put(Store.obj("id",12,"name","同名课","semester_code","2022-1"))
            .put(Store.obj("id",13,"name","同名课","semester",Store.obj("is_current",true)))
            .put(Store.obj("id",13,"name","同名课","is_current_semester",true))
            .put(Store.obj("id",14,"name","非学生","role","teacher"))
            .put(Store.obj("id","../15","name","错误课程")))));
        verify(catalog.size()==2&&catalog.get(0).getString("cid").equals("13"),"same name, distinct courses and current first");
        JSONObject course=catalog.get(0);
        JSONObject profile=Store.obj("id",91,"user_no","S1");
        JSONObject details=Store.obj("data",Store.obj("number_code","0012","student_rollcalls",new JSONArray()
            .put(Store.obj("user_no","S2","status","absent"))
            .put(Store.obj("user_no","S1","rollcall_status","on_call_fine"))
            .put(Store.obj("user_no","S3","status","on_call_arrive_late"))));
        JSONObject raw=Store.obj("id",17,"rollcall_type","number","rollcall_time","2026-05-04T10:20:00+08:00");
        JSONObject digit=Attendance.record(course,raw);
        Attendance.detail(digit,details,profile);
        verify("已签".equals(digit.getString("status"))&&digit.getString("code").equals("0012"),"own verdict and leading zero");
        verify(digit.getInt("signed")==2&&digit.getInt("total")==3,"aggregate includes late");
        verify(!digit.toString().contains("S1")&&!digit.toString().contains("S2")&&!digit.toString().contains("user_no"),"no roster retained");
        verify(Attendance.record(course,Store.obj("course_id",12,"id",17))==null,"foreign course ignored");
        JSONObject other=Attendance.record(course,raw);
        Attendance.detail(other,details,Store.obj("id",100,"username","S9"));
        verify("待核实".equals(other.optString("status")),"unknown is never absent");
        JSONObject past=Attendance.record(course,raw);
        Attendance.detail(past,details,Store.obj("id",92,"username","S2"));
        verify("缺勤".equals(past.optString("status")),"explicit absence");
        JSONObject open=Attendance.record(course,raw.put("is_expired",false));
        Attendance.detail(open,details,Store.obj("id",92,"username","S2"));
        verify("待签到".equals(open.optString("status")),"open task not absent");
        verify(Attendance.verdict(Store.obj("status","on_leave")).equals("请假")&&
               Attendance.verdict(Store.obj("status","on_call","rollcall_status","on_call_arrive_late")).equals("迟到"),"late and leave");
        verify(Attendance.verdict(Store.obj("status","absent","rollcall_status","on_call")).equals("待核实"),"conflict");
        JSONObject qr=Attendance.record(catalog.get(1),Store.obj("id",17,"is_qrcode",true,"time",1000000000));
        Attendance.detail(qr,details,profile);
        verify(!qr.has("code")&&qr.optInt("kind")==Rules.QR,"QR has no digits");
        JSONObject next=Attendance.record(course,raw);
        JSONArray log=Attendance.combine(new JSONArray().put(digit),Arrays.asList(next,qr));
        verify(log.length()==2&&"13/17".equals(Attendance.key(log.getJSONObject(0))),"merge and sort by composite key");
        verify(log.getJSONObject(0).optString("code").equals("0012")&&log.getJSONObject(0).optString("status").equals("已签"),"partial sync keeps push and verified state");
        List<JSONObject> bulk=new ArrayList<>();
        for(int i=1;i<=126;i++)bulk.add(Attendance.record(course,Store.obj("id",i,"time",1000000000+i)));
        JSONArray bounded=Attendance.combine(new JSONArray(),bulk);
        verify(bounded.length()==120&&"126".equals(bounded.getJSONObject(0).getString("rid")),"bounded cache");
    }
    static void syncCases()throws Exception{
        List<String> seen=new ArrayList<>();
        Api client=new Api("sid=fixture"){
            @Override JSONObject get(String path)throws IOException,JSONException{
                seen.add(path);
                if(path.equals("/api/my-courses?per_page=1000"))return Store.obj("data",new JSONArray()
                    .put(Store.obj("id",80,"name","课甲","is_current_semester",true))
                    .put(Store.obj("id",81,"name","课乙","is_current_semester",true)));
                if(path.equals("/api/course/81/student/91/rollcalls?page=1&page_size=100"))throw new Api.Problem(403,0);
                if(path.equals("/api/course/80/student/91/rollcalls?page=1&page_size=100")){
                    JSONArray entries=new JSONArray();
                    for(int i=11;i<=22;i++)entries.put(Store.obj("rollcall_id",i,"time",1000000000+i,"is_number",true));
                    return Store.obj("data",Store.obj("rollcalls",entries));
                }
                if(path.startsWith("/api/rollcall/")&&path.endsWith("/student_rollcalls"))return Store.obj("number_code","0004",
                    "student_rollcalls",new JSONArray().put(Store.obj("user_id",91,"rollcall_status","absent")));
                throw new AssertionError(path);
            }
        };
        SchoolSync.Result batch=new SchoolSync.Result();
        batch.courses=SchoolSync.loadCourses(client);
        SchoolSync.collect(client,batch,Store.obj("id",91));
        verify(batch.partial&&batch.hasHistory&&batch.rows.size()==10,"course access failure preserves other results");
        verify(seen.size()==13&&!seen.contains("/api/rollcall/12/student_rollcalls"),"only ten recent details");
        verify(batch.rows.get(0).optString("rid").equals("22")&&batch.rows.get(0).optString("code").equals("0004"),"ordered history");
        verify(batch.rows.get(0).optString("status").equals("缺勤"),"id-only match");
        Api limited=new Api("sid=fixture"){
            @Override JSONObject get(String path)throws IOException{throw new Api.Problem(429,25);}
        };
        try{SchoolSync.loadCourses(limited);throw new AssertionError("rate limit ignored");}catch(Api.Problem p){verify(p.status==429,"stop on rate limits");}
        client.close();limited.close();
    }
    static void radarCases()throws Exception{
        Fake f=new Fake();f.live(row(71,2).put("course_id",72));
        Engine e=f.make("0",true,2);e.tick();e.tick();
        verify(f.submissions==0&&e.rows.get(0).status.contains(Engine.HANDOFF),"missing classroom");
        f=new Fake();f.live(row(72,2).put("course_id",71));e=f.make("0",true,2);e.tick();
        verify(f.submissions==0&&e.rows.get(0).status.contains("不符"),"never substitute another course");
        verify(!Engine.nearby(spot,null)&&!Engine.nearby(spot,Store.obj("lat",Double.MAX_VALUE,"lon",0)),"invalid fix");
        verify(Engine.nearby(spot,Store.obj("lat",24.3002,"lon",118,"accuracy",35)),"room fits within accuracy");
        for(int status:new int[]{400,401,403,422,429,500,503,0}){
            f=new Fake();f.live(row(77,2));f.fail=status;f.loseResponse=status==0;e=f.make("0",true,2);
            try{e.tick();}catch(IOException expected){}
            f.fail=0;f.loseResponse=false;
            e.request(new Engine.Action(f.live.get(0),false,null,spot));e.tick();e.tick();
            verify(f.submissions==1&&!e.rows.get(0).canSend,"single radar PUT, status "+status);
            verify(f.log.stream().filter(x->x.contains(Engine.HANDOFF)).count()==1,"one manual warning "+status);
            Engine resumed=f.make("0",true,2);resumed.attempted.addAll(e.attempted);resumed.tick();
            verify(f.submissions==1,"no resume replay "+status);
        }
        f=new Fake();f.live(row(89,2));e=f.make("0",true,2);e.tick();
        f.live(row(89,2).put("status","on_call_fine"));e.tick();
        verify(f.submissions==1&&f.log.stream().noneMatch(x->x.contains(Engine.HANDOFF)),"confirmed radar");
        f=new Fake();f.live(row(90,2));e=f.make("0",true,2);e.tick();e.tick();e.tick();
        verify(f.submissions==1&&e.rows.get(0).status.contains(Engine.HANDOFF),"accepted without confirmation asks to verify");
    }
    public static void main(String[] args)throws Exception{
        checkRules();cases();visibleCodes();httpFixtures();historyCases();syncCases();radarCases();
        System.out.println("Passed "+checks+" offline checks.");
    }
}
