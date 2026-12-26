package app.kedian.mobile;

import org.json.*;
import java.util.*;
import java.io.*;
import java.util.concurrent.*;

/** A single worker owns all transitions and PUTs. UI requests are consumed only
 * after fetching a fresh list for this same account. */
final class Engine {
    interface Events {
        long now();
        void event(String title,String message,int level);
        JSONObject locate() throws InterruptedException;
        boolean stopped();
        default void rowsChanged(){}
        default void remember(Rules.Item item,String number,String state){}
        default void radarWarning(Rules.Item item,String reason){event(item.title,reason,3);}
        default boolean used(String key){return false;}
        default boolean reserve(String key){return true;}
    }
    static final class Row {
        final Rules.Item item;final String status;
        final boolean canSend,waiting;
        Row(Rules.Item i,String s,boolean send,boolean w){item=i;status=s;canSend=send;waiting=w;}
    }
    static final class Action {
        final String key,number;
        final JSONObject point;
        final int kind;
        final boolean skip;
        Action(Rules.Item it,boolean skip,String number,JSONObject point){
            this.key=it.key;this.kind=it.kind;this.skip=skip;this.number=number;this.point=point;
        }
    }
    private static class Track {
        boolean seen,attempted,accepted,verified,skip,blocked;
        long since;
        String result="";
    }
    private final Map<String,Track> tracks=new LinkedHashMap<>();
    private final ConcurrentHashMap<String,Action> pending=new ConcurrentHashMap<>();
    // Only identifiers survive a pause. Never retain a code, a position or a queued PUT.
    final Set<String> attempted=ConcurrentHashMap.newKeySet();
    private final Rules.CodeCache codes;
    private final String device,wait;
    private final Events events;
    private final Api api;
    private final int radar;
    private final boolean number;
    private final JSONObject rooms;
    static final String HANDOFF="请到教学平台手动签到";
    volatile List<Row> rows=Collections.emptyList();
    boolean quick;
    Engine(Api api,Rules.CodeCache cache,Events events,String device,String wait,boolean number,int radar,JSONObject rooms){
        this.api=api;this.events=events;this.codes=cache;this.device=device;this.wait=wait;
        this.number=number;this.radar=radar;this.rooms=rooms;
    }
    boolean request(Action a){return pending.putIfAbsent(a.key,a)==null;}
    String displayCode(Rules.Item item){
        if(events.stopped()||item.kind!=Rules.NUMBER||item.expired||!(item.pending||item.signed))return null;
        return codes.read(item.key,events.now());
    }
    // Publish matched cards before network-dependent work such as counting
    // attendance or submitting. A slow response must not hide a received code.
    private void previewNumbers(List<Rules.Item> live){
        Map<String,Row> old=new HashMap<>();
        for(Row row:rows)old.put(row.item.key,row);
        List<Row> preview=new ArrayList<>();
        for(Rules.Item item:live){
            if(item.expired)continue;
            Row row=old.get(item.key);
            if(row!=null&&row.item.kind==item.kind&&row.item.pending==item.pending&&row.item.signed==item.signed){
                preview.add(row);
            }else if(item.kind==Rules.NUMBER&&(item.pending||item.signed)){
                preview.add(locked(item,item.signed?"已签到":"正在核对签到状态"));
            }
        }
        if(!preview.equals(rows)){
            rows=Collections.unmodifiableList(preview);
            events.rowsChanged();
        }
    }
    void tick()throws Exception{
        Set<String> requested=new HashSet<>(pending.keySet());
        List<Rules.Item> live=api.active();
        if(events.stopped())return;
        quick=false;
        previewNumbers(live);
        List<Row> shown=new ArrayList<>();
        for(Rules.Item it:live){
            if(events.stopped())return;
            Action action=requested.remove(it.key)?pending.remove(it.key):null;
            Track t=tracks.get(it.key);
            if(t==null){
                t=new Track();
                if(attempted.contains(it.key)){
                    t.attempted=true;
                    t.result="之前已尝试提交，请先核对平台记录";
                }
                tracks.put(it.key,t);
            }
            String state=it.pending?Attendance.OPEN:it.verdict;
            if(it.expired&&Attendance.ABSENT.equals(state)&&it.time==0)state=Attendance.UNKNOWN;
            events.remember(it,displayCode(it),state);
            Row row=check(it,t,action);
            if(row!=null)shown.add(row);
        }
        for(String key:requested)if(pending.remove(key)!=null)events.event("任务已结束","列表中已无这项签到，已取消提交",0);
        while(tracks.size()>200)tracks.remove(tracks.keySet().iterator().next());
        rows=Collections.unmodifiableList(shown);
    }
    private Row locked(Rules.Item it,String what){return new Row(it,what,false,false);}
    private Row manual(Rules.Item it,String what){return new Row(it,what,it.kind!=Rules.QR,false);}
    private Row handoff(Rules.Item it,Track track,String reason){
        track.attempted=true;track.accepted=false;
        track.result=reason+"，"+HANDOFF;
        if(attempted.add(it.key))events.reserve(it.key);
        events.remember(it,null,"请核对");
        events.radarWarning(it,track.result);
        return locked(it,track.result);
    }
    /** Only bind the saved classroom to a fresh fix consistent with that room. */
    static boolean nearby(JSONObject room,JSONObject phone){
        if(phone==null||room==null)return false;
        double a=room.optDouble("lat"),b=room.optDouble("lon"),x=phone.optDouble("lat"),y=phone.optDouble("lon");
        if(!Rules.point(a,b)||!Rules.point(x,y))return false;
        double lat=Math.toRadians(x-a),lon=Math.toRadians(y-b);
        double h=Math.pow(Math.sin(lat/2),2)+Math.cos(Math.toRadians(a))*Math.cos(Math.toRadians(x))*Math.pow(Math.sin(lon/2),2);
        double meters=12742000d*Math.asin(Math.min(1d,Math.sqrt(h)));
        double radius=Math.max(20,Math.min(120,phone.optDouble("accuracy",20)));
        return meters<=radius;
    }
    private Row check(Rules.Item it,Track t,Action action)throws Exception {
        if(it.signed){
            if(t.seen&&!t.verified)events.event(it.title,Attendance.LATE.equals(it.verdict)?"平台记录为迟到":"平台已确认签到",1);
            // A student's confirmation does not end the class rollcall. The code
            // stays visible while it is active, but t.verified still blocks a retry.
            t.verified=true;
            if(it.expired)codes.close(it.key,events.now());
            return it.expired?null:locked(it,Attendance.LATE.equals(it.verdict)?"迟到":"已签到");
        }
        if(!it.pending||t.verified||codes.stopped(it.key,events.now())){
            if(it.expired || !it.pending)codes.close(it.key,events.now());
            return it.expired?null:locked(it,"当前无需提交");
        }
        if(it.kind==Rules.RADAR){
            if(t.accepted)return handoff(it,t,"平台尚未确认");
            if(t.attempted||events.used(it.key)){
                return locked(it,t.result.contains(HANDOFF)?t.result:"本次已停止自动提交，"+HANDOFF);
            }
        }
        if(!t.seen){
            t.seen=true;
            events.event(it.title,it.type()+(it.kind==Rules.QR?" · 请用校方应用扫码":" · 已发现"),2);
        }
        if(it.kind==Rules.QR)return locked(it,"请打开校方应用扫码");
        if(t.accepted)return locked(it,"已提交，请在平台核对");
        if(action!=null && it.kind!=action.kind)return manual(it,"签到方式已变，请重新确认");
        if(action!=null && action.skip)t.skip=true;
        boolean direct=action!=null && !action.skip;
        if(t.attempted&&!direct)return manual(it,t.result);
        String code=null; JSONObject place=null;
        if(direct){
            code=action.number;place=action.point;
            if(it.kind==Rules.NUMBER?!Rules.code(code):place==null||!Rules.point(place.optDouble("lat"),place.optDouble("lon")))
                return manual(it,"内容有误，请重新填写");
        }else {
            if(it.kind==Rules.NUMBER){
                if(!number)return manual(it,"等你输入课堂数字码");
                if(codes.read(it.key,events.now())==null)return manual(it,"等待推送，也可手动输入");
            }else {
                if(radar==0)return manual(it,"仅提醒 · 可使用手机定位签到");
                if(radar==2&&rooms.optJSONObject(it.course)==null)return handoff(it,t,"本课未保存位置");
            }
            if(!t.skip&&!wait.equals("0")){
                if(t.since==0)t.since=events.now();
                if(events.now()-t.since>=300000){
                    t.since=0;
                    return manual(it,"等待超时，下一轮重新检查");
                }
                int[] count=null;
                if(!t.blocked){
                    try{count=api.counts(it.rid);}
                    catch(Api.Problem e){
                        if(e.status==403||e.status==404)t.blocked=true;
                        else throw e;
                    }catch(JSONException ignored){}
                }
                if(count==null||count[0]<Rules.threshold(wait,count[1])){
                    quick|=!t.blocked;
                    String status=count==null?"暂无人数，可跳过等待":"已签 "+count[0]+" 人 · 等到 "+Rules.threshold(wait,count[1])+" 人";
                    return new Row(it,status,true,true);
                }
            }
            if(it.kind==Rules.NUMBER){
                code=codes.read(it.key,events.now());
                if(code==null)return manual(it,"数字码已失效，请手动输入");
            }else{
                JSONObject phone=events.locate();
                if(events.stopped())return locked(it,"已停止");
                if(phone==null)return handoff(it,t,"未获取到手机定位");
                if(radar==2){
                    JSONObject room=rooms.optJSONObject(it.course);
                    if(!nearby(room,phone))return handoff(it,t,"手机定位与课程位置不符");
                    place=Store.obj("lat",room.getDouble("lat"),"lon",room.getDouble("lon"),
                            "accuracy",phone.optDouble("accuracy",35),"altitude",phone.optDouble("altitude",0));
                }else place=phone;
            }
        }
        // Recheck the authoritative list after a potentially slow wait or GPS fix.
        if(!direct && ((!t.skip && !wait.equals("0")) || it.kind==Rules.RADAR)){
            boolean allowed=false;
            for(Rules.Item next:api.active())if(next.key.equals(it.key)&&it.kind==next.kind&&next.pending)allowed=true;
            if(!allowed)return locked(it,"状态已变化，已取消提交");
        }
        if(events.stopped()||codes.stopped(it.key,events.now()))return locked(it,"已停止");
        if(!direct&&it.kind==Rules.NUMBER){
            code=codes.read(it.key,events.now());
            if(code==null)return manual(it,"推送已失效，请手动输入");
        }
        if(it.kind==Rules.RADAR&&!events.reserve(it.key)){
            attempted.add(it.key);
            return handoff(it,t,"未能确认本次提交状态");
        }
        attempted.add(it.key);
        if(events.stopped())return locked(it,"已停止");
        t.attempted=true;t.result="结果未知，请核对后再操作";
        try{
            api.answer(it,code,place,device);
            t.accepted=true;quick=true;
            events.remember(it,it.kind==Rules.NUMBER?code:null,"待确认");
            events.event(it.title,it.type()+"已提交，待平台确认",0);
            return locked(it,"已提交，等待确认");
        }catch(Api.Problem e){
            if(it.kind==Rules.RADAR){
                Row warning=handoff(it,t,e.status==422||e.status==400?"雷达签到未通过":"提交结果未确认");
                if(e.auth||e.retry)throw e;
                return warning;
            }
            if(e.auth||e.retry){events.event(it.title,t.result,3);throw e;}
            t.result="提交未通过（"+e.status+"），请手动核对";
        }catch(IOException|JSONException e){
            if(it.kind==Rules.RADAR)handoff(it,t,"雷达签到结果未知");
            else events.event(it.title,t.result,3);
            throw e;
        }
        events.event(it.title,t.result,3);return manual(it,t.result);
    }
}

