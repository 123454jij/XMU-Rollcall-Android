package app.kedian.mobile;

import java.io.*;
import java.util.*;
import org.json.*;

/** User-scoped, read-only sync. One pass, bounded work and no background polling. */
final class SchoolSync {
    private static final int COURSE_LIMIT=24;
    static final class Result {
        List<JSONObject> courses;
        final List<JSONObject> rows=new ArrayList<>();
        boolean partial,hasHistory;
    }
    static volatile String busy="",owner="",message="";
    static volatile long version;
    private static String lastAccount="";
    private static long lastStarted,notBefore;
    private static boolean lastHistory;
    static boolean running(){return !busy.isEmpty();}
    static synchronized boolean start(Store store,boolean history,boolean force){
        Store.Account a=store.current();
        if(a==null||running())return false;
        long now=System.currentTimeMillis();
        if(!force&&now-store.numLong((history?"historyAt":"coursesAt")+a.id)<300000L)return false;
        if(now<notBefore)return false;
        if(a.id.equals(lastAccount)&&now-lastStarted<5000L&&(lastHistory||!history))return false;
        lastHistory=history;
        lastStarted=now;lastAccount=owner=busy=a.id;
        message=history?"正在同步课程和签到记录…":"正在同步我的课程…";version++;
        new Thread(()->run(store,a,history),"course-history").start();
        return true;
    }
    static String note(Store.Account a){return a!=null&&a.id.equals(owner)?message:"";}
    static void run(Store store,Store.Account a,boolean history){
        Api api=WatchService.clients.create(a.cookies);
        try{
            JSONObject profile=api.profile();
            if(!a.id.equals(Rules.id(profile.opt("id"))))throw new Api.Problem(401,0);
            Result result=new Result();
            result.courses=loadCourses(api);
            if(!store.syncCourses(a,result.courses))return;
            version++;
            if(history){
                try{collect(api,result,profile);}
                finally{if(!result.rows.isEmpty()||result.hasHistory)store.syncHistory(a,result.rows,result.hasHistory);}
            }
            message=result.courses.isEmpty()?"教学平台暂无课程":result.partial?"部分记录未能核实，已保留本机记录":
                history?"已同步 "+result.courses.size()+" 门课程":"已更新 "+result.courses.size()+" 门课程";
        }catch(Api.Problem p){
            if(p.status==429)notBefore=System.currentTimeMillis()+1000L*Math.max(60,p.retryAfter);
            message=p.auth?"会话失效或权限不足，请重新登录或在平台核对":p.status==429?"平台暂时限流，请稍后刷新":"同步未完成，请在教学平台核对";
        }catch(Exception e){
            message="同步未完成，已保留本机数据。请稍后刷新";
        }finally{
            try{store.refreshSession(a,api.cookie());api.close();}
            finally{busy="";version++;}
        }
    }
    static List<JSONObject> loadCourses(Api api)throws Exception{
        try{return Attendance.courses(api.get("/api/my-courses?per_page=1000"));}
        catch(Api.Problem error){if(error.status!=404)throw error;}
        catch(JSONException unsupported){/* Some deployments use the student courses page. */}
        return Attendance.courses(api.get("/api/courses?role=student&per_page=1000"));
    }
    private static boolean skip(Api.Problem p)throws Api.Problem{
        if(p.status==403||p.status==404||p.status==400)return true;
        throw p;
    }
    static void collect(Api api,Result result,JSONObject profile)throws Exception{
        String student=Rules.id(profile.opt("id"));
        if(student.isEmpty())throw new Api.Problem(401,0);
        Map<String,JSONObject> unique=new LinkedHashMap<>();
        int scanned=0;boolean haveResponse=false;
        for(JSONObject c:result.courses){
            if(scanned==COURSE_LIMIT){result.partial=true;break;}
            if(c.optInt("rank")<3&&unique.size()>=Attendance.RECENT)break;
            String id=Rules.id(c.opt("cid"));if(id.isEmpty())continue;
            scanned++;
            try{
                JSONObject page=api.get("/api/course/"+id+"/student/"+student+"/rollcalls?page=1&page_size=100");
                JSONArray rows=Attendance.list(page,"rollcalls","activities","items","list","results");
                if(rows==null){result.partial=true;continue;}
                haveResponse=true;
                for(int i=0;i<rows.length();i++){
                    JSONObject row=Attendance.record(c,rows.optJSONObject(i));
                    if(row!=null)unique.put(Attendance.key(row),row);
                }
            }catch(Api.Problem p){result.partial=skip(p);}
            catch(JSONException e){result.partial=true;}
        }
        result.hasHistory=haveResponse||result.courses.isEmpty();
        result.rows.addAll(unique.values());result.rows.sort(Attendance.NEWEST);
        if(result.rows.size()>Attendance.RECENT)result.rows.subList(Attendance.RECENT,result.rows.size()).clear();
        for(JSONObject row:result.rows){
            try{
                JSONObject details=api.get("/api/rollcall/"+row.getString("rid")+"/student_rollcalls");
                Attendance.detail(row,details,profile);
            }catch(Api.Problem p){result.partial=skip(p);}
            catch(JSONException e){result.partial=true;}
        }
    }
}
