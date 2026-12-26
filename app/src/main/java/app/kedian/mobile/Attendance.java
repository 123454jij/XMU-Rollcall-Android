package app.kedian.mobile;

import java.time.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Normalize the student's course list and own attendance. No roster is persisted. */
final class Attendance {
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final String PRESENT="已签", ABSENT="缺勤", LEAVE="请假", LATE="迟到", UNKNOWN="待核实", OPEN="待签到";
    static final int MAX=120, RECENT=10;
    static String text(JSONObject row,String... names){
        if(row!=null)for(String field:names){
            Object val=row.opt(field);
            if(!(val instanceof String||val instanceof Number))continue;
            String s=val.toString().trim().replace('\n',' ');
            if(!s.isEmpty()&&!"null".equalsIgnoreCase(s))return s;
        }
        return "";
    }
    static JSONArray list(JSONObject root,String... fields){
        for(int i=0;i<4&&root!=null;i++,root=root.optJSONObject("data")){
            for(String field:fields)if(root.optJSONArray(field)!=null)return root.optJSONArray(field);
            if(root.optJSONArray("data")!=null)return root.optJSONArray("data");
        }
        return null;
    }
    static long time(JSONObject row){
        String value=text(row,"rollcall_time","created_at","start_time","time").replace(' ','T');
        if(value.matches("[0-9]{10}|[0-9]{13}"))return Long.parseLong(value)*(value.length()==10?1000L:1L);
        if(value.length()<16)return 0;
        try{return OffsetDateTime.parse(value.replaceFirst("([+-][0-9]{2})([0-9]{2})$","$1:$2")).toInstant().toEpochMilli();}
        catch(DateTimeException ignored){}
        try{return LocalDateTime.parse(value).atZone(ZONE).toInstant().toEpochMilli();}
        catch(DateTimeException ignored){return 0;}
    }
    static String title(int kind){
        return kind==Rules.NUMBER?"数字签到":kind==Rules.RADAR?"雷达签到":kind==Rules.QR?"二维码签到":"课堂签到";
    }
    static int kind(JSONObject o){
        String s=text(o,"rollcall_type","type","kind").toLowerCase(Locale.ROOT);
        if(o.optBoolean("is_radar")||s.contains("radar")||s.contains("雷达"))return Rules.RADAR;
        if(o.optBoolean("is_number")||s.contains("number")||s.contains("数字"))return Rules.NUMBER;
        if(o.optBoolean("is_qrcode")||o.optBoolean("is_qr")||s.contains("qr")||s.contains("二维码"))return Rules.QR;
        return 0;
    }
    static String status(String s){
        switch(s.toLowerCase(Locale.ROOT)){
            case "on_call":case "on_call_fine":case "signed":case "present":case "已签":case "已签到":case "出勤":return PRESENT;
            case "absent":case "缺勤":case "缺席":case "未到":return ABSENT;
            case "on_call_arrive_late":case "late":case "迟到":return LATE;
            case "on_leave":case "on_personal_leave":case "on_sick_leave":case "on_public_leave":case "leave":case "请假":return LEAVE;
            default:return UNKNOWN;
        }
    }
    static String verdict(JSONObject row){
        String answer=UNKNOWN;
        for(String field:new String[]{"rollcall_status","student_rollcall_status","status","state"}){
            String value=status(text(row,field));
            if(value.equals(UNKNOWN))continue;
            if(answer.equals(UNKNOWN)||answer.equals(value))answer=value;
            else if((answer.equals(PRESENT)&&value.equals(LATE))||(value.equals(PRESENT)&&answer.equals(LATE)))answer=LATE;
            else return UNKNOWN;
        }
        return answer;
    }
    static int term(String value){
        Matcher date=Pattern.compile("(20[0-9]{2})(?:\\s*[-–—/]\\s*20[0-9]{2})?(?:学年|年度)?\\s*[-_./]?\\s*第?([123一二三])(?:学期|$)").matcher(value);
        if(!date.find())return 0;
        return Integer.parseInt(date.group(1))*10+("123一二三".indexOf(date.group(2))%3)+1;
    }
    static int currentTerm(){
        LocalDate d=LocalDate.now(ZONE);int m=d.getMonthValue();
        return (d.getYear()-(m<8?1:0))*10+(m>=8||m==1?1:2);
    }
    static List<JSONObject> courses(JSONObject root)throws JSONException{
        JSONArray all=list(root,"courses","my_courses","items","list","results");
        if(all==null)throw new JSONException("No course list");
        int now=currentTerm();
        Map<String,JSONObject> unique=new LinkedHashMap<>();
        for(int i=0;i<all.length();i++){
            JSONObject raw=all.optJSONObject(i);
            if(raw==null)continue;
            JSONObject o=raw.optJSONObject("course");if(o==null)o=raw;
            String id=Rules.id(text(o,"course_id","id","courseId","cid"));
            String name=text(o,"name","title","course_title","course_name","display_name");
            if(id.isEmpty()||name.isEmpty()||o.optBoolean("is_deleted")||raw.optBoolean("is_dropped"))continue;
            String role=text(raw,"course_role","role").toLowerCase(Locale.ROOT);
            if(role.equals("teacher")||role.equals("instructor")||role.equals("assistant"))continue;
            JSONObject semester=o.optJSONObject("semester");
            String label=text(semester,"name","title");
            if(label.isEmpty())label=text(o,"semester_name","term_name","term","semester");
            String code=text(semester,"code");
            if(code.isEmpty())code=text(o,"semester_code");
            int key=term(code);if(key==0)key=term(label);
            if(label.isEmpty())label=code;
            boolean current=o.optBoolean("is_current_semester")||(semester!=null&&semester.optBoolean("is_current"))||key==now;
            boolean archived=o.optBoolean("is_closed")||o.optBoolean("is_archived");
            int rank=archived?0:current?4:key==0?3:key<now?2:1;
            unique.put(id,Store.obj("cid",id,"title",name,"term",label,"termKey",key,"rank",rank));
        }
        if(all.length()>0&&unique.isEmpty())throw new JSONException("No valid courses");
        List<JSONObject> result=new ArrayList<>(unique.values());
        result.sort(Comparator.<JSONObject>comparingInt(o->o.optInt("rank")).thenComparingInt(o->o.optInt("termKey")).reversed());
        return result;
    }
    static String code(JSONObject obj){
        for(int i=0;i<4&&obj!=null;i++,obj=obj.optJSONObject("data")){
            String val=text(obj,"number_code","numberCode");
            if(Rules.code(val))return val;
            val=text(obj.optJSONObject("rollcall"),"number_code","numberCode");
            if(Rules.code(val))return val;
        }
        return "";
    }
    static String key(JSONObject row){return row.optString("cid")+"/"+row.optString("rid");}
    static JSONObject record(JSONObject course,JSONObject raw){
        if(raw==null)return null;
        String rid=Rules.id(text(raw,"rollcall_id","id")),cid=course.optString("cid");
        String declared=Rules.id(raw.opt("course_id"));
        if(rid.isEmpty()||!cid.equals(Rules.id(cid))||cid.isEmpty()||(!declared.isEmpty()&&!cid.equals(declared)))return null;
        long t=time(raw);
        int kind=kind(raw);
        JSONObject row=Store.obj("cid",cid,"rid",rid,"title",course.optString("title"),"time",t,"kind",kind);
        // An open rollcall normally says "absent" until the student submits.
        boolean open=raw.optBoolean("is_in_progress")||raw.optBoolean("is_active")||
            (!raw.isNull("is_expired")&&!raw.optBoolean("is_expired",true));
        if(raw.isNull("is_expired")&&t>0&&System.currentTimeMillis()-t<1800000L&&!raw.optBoolean("is_ended"))open=true;
        String st=verdict(raw);
        put(row,"status",open&&ABSENT.equals(st)?OPEN:st);
        put(row,"open",open);
        if(kind==Rules.NUMBER&&Rules.code(code(raw)))put(row,"code",code(raw));
        int signed=raw.optInt("on_call_count",-1),total=raw.optInt("student_count",-1);
        if(total>0&&signed>=0&&signed<=total){put(row,"signed",signed);put(row,"total",total);}
        return row;
    }
    static void put(JSONObject row,String key,Object value){
        try{row.put(key,value);}catch(JSONException e){throw new IllegalArgumentException(e);}
    }
    static boolean mine(JSONObject student,JSONObject profile){
        String sid=Rules.id(text(profile,"id")),no=text(profile,"user_no","username","student_no","account","login_name","number");
        if(no.isEmpty())no=text(profile.optJSONObject("user"),"user_no","username","student_no","number");
        String rowId=Rules.id(text(student,"user_id","student_id","userId"));
        String rowNo=text(student,"user_no","username","student_no","number","account");
        if(rowId.isEmpty())rowId=Rules.id(text(student.optJSONObject("user"),"id","user_id"));
        if(rowNo.isEmpty())rowNo=text(student.optJSONObject("user"),"user_no","username","student_no");
        if(!rowId.isEmpty()&&!rowId.equals(sid))return false;
        if(!no.isEmpty()&&!rowNo.isEmpty()&&!no.equals(rowNo))return false;
        return (!sid.isEmpty()&&sid.equals(rowId))||(!no.isEmpty()&&no.equals(rowNo))||
                student.optBoolean("is_current_user")||student.optBoolean("is_self");
    }
    static void detail(JSONObject row,JSONObject payload,JSONObject profile){
        String dc=Rules.id(payload.opt("course_id")),dr=Rules.id(payload.opt("rollcall_id"));
        if((!dc.isEmpty()&&!dc.equals(row.optString("cid")))||(!dr.isEmpty()&&!dr.equals(row.optString("rid"))))return;
        String number=code(payload);
        JSONArray roster=list(payload,"student_rollcalls","students","items","list");
        if(roster!=null&&roster.length()>0){
            int present=0,observed=0;
            Set<String> own=new HashSet<>();
            for(int i=0;i<roster.length();i++){
                JSONObject s=roster.optJSONObject(i);
                if(s==null)continue;
                String verdict=verdict(s);
                if(PRESENT.equals(verdict)||LATE.equals(verdict))present++;
                if(!UNKNOWN.equals(verdict))observed++;
                if(!mine(s,profile))continue;
                if(!UNKNOWN.equals(verdict))own.add(verdict);
                if(number.isEmpty())number=code(s);
            }
            if(observed==roster.length()){
                put(row,"signed",present);put(row,"total",observed);
            }
            if(!own.isEmpty()){
                if(own.contains(LATE))own.remove(PRESENT);
                String result=own.size()==1?own.iterator().next():UNKNOWN;
                put(row,"status",row.optBoolean("open")&&ABSENT.equals(result)?OPEN:result);
            }
        }
        if(row.optInt("kind")==0&&Rules.code(number))put(row,"kind",Rules.NUMBER);
        if(row.optInt("kind")==Rules.NUMBER&&Rules.code(number))put(row,"code",number);
    }
    static final Comparator<JSONObject> NEWEST=Comparator.comparingLong((JSONObject o)->o.optLong("time")).reversed();
    static JSONObject merge(JSONObject old,JSONObject in){
        if(old==null)return in;
        String before=old.optString("status",UNKNOWN),after=in.optString("status",UNKNOWN);
        boolean closed=PRESENT.equals(before)||LEAVE.equals(before)||LATE.equals(before);
        if(OPEN.equals(after)&&("待确认".equals(before)||"请核对".equals(before)))put(in,"status",before);
        if(!in.optBoolean("local")&&!in.optBoolean("open")&&UNKNOWN.equals(after)&&OPEN.equals(before))before=UNKNOWN;
        if(UNKNOWN.equals(after)||(closed&&(OPEN.equals(after)||in.optBoolean("local")&&!PRESENT.equals(after))))
            put(in,"status",before);
        if(in.optLong("time")<=0||in.optBoolean("estimate")&&old.optLong("time")>0)
            put(in,"time",old.optLong("time"));
        if(in.optInt("kind")==0)put(in,"kind",old.optInt("kind"));
        if(!in.has("total")&&old.has("total")){put(in,"total",old.optInt("total"));put(in,"signed",old.optInt("signed"));}
        if(in.optInt("kind")==Rules.NUMBER&&!in.has("code")&&Rules.code(old.optString("code")))put(in,"code",old.optString("code"));
        return in;
    }
    static JSONArray combine(JSONArray previous,List<JSONObject> updates){
        Map<String,JSONObject> keyed=new LinkedHashMap<>();
        for(int i=0;i<previous.length();i++){
            JSONObject item=previous.optJSONObject(i);
            if(item!=null)keyed.put(key(item),item);
        }
        for(JSONObject row:updates)keyed.put(key(row),merge(keyed.get(key(row)),row));
        List<JSONObject> list=new ArrayList<>(keyed.values());list.sort(NEWEST);
        JSONArray out=new JSONArray();
        for(JSONObject o:list){if(out.length()==MAX)break;out.put(o);}
        return out;
    }
}
