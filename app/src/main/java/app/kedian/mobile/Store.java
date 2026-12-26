package app.kedian.mobile;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import java.security.KeyStore;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;

/** The application's only durable state is one private, authenticated ciphertext. */
final class Store {
    static final String ALIAS="kedian-session-v1";
    static Store instance;
    static synchronized Store get(Context c){
        if(instance==null)instance=new Store(c.getApplicationContext());
        return instance;
    }
    static final class Account {
        final String id,name,cookies,wait;
        Account(JSONObject a){
            id=a.optString("id");name=a.optString("name","厦大账号");cookies=a.optString("cookies");wait=a.optString("wait","10%");
        }
    }
    static JSONObject obj(Object... pairs){
        JSONObject o=new JSONObject();
        try{for(int i=0;i<pairs.length;i+=2)o.put((String)pairs[i],pairs[i+1]);}catch(JSONException e){throw new IllegalArgumentException(e);}
        return o;
    }
    private final SharedPreferences pref;
    private JSONObject data=new JSONObject();
    private SecretKey key;
    boolean readError,writeError;
    private Store(Context ctx){
        pref=ctx.getSharedPreferences("vault",Context.MODE_PRIVATE);
        try{
            KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
            if(!ks.containsAlias(ALIAS)){
                KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
                g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build());
                key=g.generateKey();
            }else key=(SecretKey)ks.getKey(ALIAS,null);
            if(pref.contains("body")){
                byte[] iv=Base64.decode(pref.getString("iv",""),Base64.NO_WRAP);
                Cipher c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,iv));
                data=new JSONObject(new String(c.doFinal(Base64.decode(pref.getString("body",""),Base64.NO_WRAP)),StandardCharsets.UTF_8));
            }
        }catch(Exception e){readError=true;}
    }
    private void save(){save(false);}
    private void save(boolean sync){
        try{
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key);
            byte[] out=c.doFinal(data.toString().getBytes(StandardCharsets.UTF_8));
            SharedPreferences.Editor e=pref.edit().putString("iv",Base64.encodeToString(c.getIV(),Base64.NO_WRAP))
                .putString("body",Base64.encodeToString(out,Base64.NO_WRAP));
            if(sync)writeError=!e.commit();
            else{e.apply();writeError=false;}
        }catch(Exception e){writeError=true;}
    }
    synchronized void set(String k,Object value){
        try{data.put(k,value);}catch(JSONException e){throw new IllegalArgumentException(e);}
        save();
    }
    synchronized String str(String k,String d){return data.optString(k,d);}
    synchronized int num(String k,int d){return data.optInt(k,d);}
    synchronized boolean yes(String k,boolean d){return data.optBoolean(k,d);}
    private JSONArray array(String key){
        JSONArray a=data.optJSONArray(key);return a==null?new JSONArray():a;
    }
    synchronized ArrayList<Account> users(){
        ArrayList<Account> res=new ArrayList<>();JSONArray all=array("users");
        for(int i=0;i<all.length();i++)res.add(new Account(all.optJSONObject(i)));
        return res;
    }
    synchronized Account current(){
        String id=str("now","");
        for(Account a:users()) if(a.id.equals(id))return a;
        return null;
    }
    synchronized void storeUser(String id,String name,String cookie,String wait){
        JSONArray list=new JSONArray();
        for(Account a:users()){
            if(a.id.equals(id)){if(wait==null)wait=a.wait;}
            else list.put(obj("id",a.id,"name",a.name,"cookies",a.cookies,"wait",a.wait));
        }
        list.put(obj("id",id,"name",name,"cookies",cookie,"wait",wait==null?str("defaultWait","10%"):wait));
        try{data.put("users",list);}catch(JSONException ignored){}
        set("now",id);
    }
    synchronized void remove(String id){
        JSONArray a=array("users");
        for(int i=a.length()-1;i>=0;i--) if(a.optJSONObject(i).optString("id").equals(id))a.remove(i);
        for(String k:new String[]{"events","courses","coursesAt","historyAt","attendance","rooms","radarUsed","radarMode"})data.remove(k+id);
        if(str("now","").equals(id)){
            try{data.put("now",a.length()>0?a.optJSONObject(0).optString("id"):"");}
            catch(JSONException ignored){}
        }
        // Account deletion must survive immediate process death.
        save(true);
    }
    synchronized long numLong(String k){return data.optLong(k,0L);}
    private boolean matches(Account expected){
        Account current=current();
        return current!=null&&expected!=null&&expected.id.equals(current.id);
    }
    synchronized void refreshSession(Account original,String cookie){
        if(!matches(original)||cookie.isEmpty()||cookie.equals(original.cookies))return;
        Account a=current();
        if(original.cookies.equals(a.cookies))storeUser(a.id,a.name,cookie,a.wait);
    }
    synchronized boolean syncCourses(Account a,List<JSONObject> courses){
        if(!matches(a))return false;
        Attendance.put(data,"courses"+a.id,new JSONArray(courses));
        set("coursesAt"+a.id,System.currentTimeMillis());
        return true;
    }
    synchronized void syncHistory(Account a,List<JSONObject> updates,boolean success){
        if(!matches(a))return;
        if(success)Attendance.put(data,"historyAt"+a.id,System.currentTimeMillis());
        String k="attendance"+a.id;
        set(k,Attendance.combine(array(k),updates));
    }
    private ArrayList<JSONObject> forAccount(String prefix){
        Account a=current();ArrayList<JSONObject> entries=new ArrayList<>();
        if(a!=null){
            JSONArray arr=array(prefix+a.id);
            for(int i=0;i<arr.length();i++)entries.add(arr.optJSONObject(i));
        }
        return entries;
    }
    synchronized ArrayList<JSONObject> history(){return forAccount("attendance");}
    synchronized ArrayList<JSONObject> courses(){return forAccount("courses");}
    synchronized void clearHistory(Account a){
        if(!matches(a))return;
        data.remove("attendance"+a.id);
        data.remove("events"+a.id);
        Attendance.put(data,"historyAt"+a.id,System.currentTimeMillis());
        save(true);
    }
    // Only course and attendance values are stored. Pause/resume, retries and
    // other service messages are transient and never enter the attendance tab.
    synchronized boolean received(Account a,String course,String task,String code){
        if(!matches(a)||!Rules.code(code))return false;
        String title="";
        for(JSONObject c:courses())if(course.equals(c.optString("cid"))){title=c.optString("title");break;}
        for(JSONObject row:history())if((course+"/"+task).equals(Attendance.key(row))){
            if(row.optInt("kind")!=Rules.NUMBER)return false;
            title=row.optString("title");break;
        }
        if(title.isEmpty())return false;
        Rules.Item item=new Rules.Item(obj("course_id",course,"rollcall_id",task,"course_title",title,
                "is_expired",false,"is_number",true,"status","absent"));
        return note(a,item,code,Attendance.OPEN);
    }
    synchronized boolean note(Account a,Rules.Item it,String digits,String state){
        if(!matches(a)||it.course.isEmpty()||it.rid.isEmpty())return false;
        String k="attendance"+a.id;
        JSONArray rows=array(k);
        JSONObject old=null;
        for(int i=0;i<rows.length();i++)if(it.key.equals(Attendance.key(rows.optJSONObject(i)))){
            old=rows.optJSONObject(i);break;
        }
        if(it.expired&&it.time<=0&&old==null)return false;
        long when=it.time>0?it.time:old==null?System.currentTimeMillis():old.optLong("time");
        JSONObject row=obj("cid",it.course,"rid",it.rid,"title",it.title,"time",when,"kind",it.kind,
                "status",state,"local",true,"estimate",it.time==0);
        if(it.kind==Rules.NUMBER&&Rules.code(digits))Attendance.put(row,"code",digits);
        Attendance.merge(old,row);
        if(old!=null&&old.optString("status").equals(row.optString("status"))&&old.optInt("kind")==it.kind&&
                old.optString("code").equals(row.optString("code"))&&old.optLong("time")==when)return false;
        set(k,Attendance.combine(rows,Collections.singletonList(row)));
        return true;
    }
    synchronized int radarMode(){
        Account a=current();return a==null?0:num("radarMode"+a.id,0);
    }
    synchronized JSONObject rooms(){
        Account a=current();JSONObject o=a==null?null:data.optJSONObject("rooms"+a.id);
        try{return o==null?new JSONObject():new JSONObject(o.toString());}catch(JSONException e){return new JSONObject();}
    }
    synchronized JSONObject enrolledRooms(){
        JSONObject all=rooms(),result=new JSONObject();
        for(JSONObject c:courses()){
            String id=c.optString("cid");JSONObject point=all.optJSONObject(id);
            if(point!=null)Attendance.put(result,id,point);
        }
        return result;
    }
    synchronized boolean room(Account a,String course,JSONObject point){
        if(!matches(a)||Rules.id(course).isEmpty())return false;
        JSONObject map=rooms();
        if(point!=null){
            if(!Rules.point(point.optDouble("lat"),point.optDouble("lon")))return false;
            boolean enrolled=false;
            for(JSONObject item:courses())if(course.equals(item.optString("cid")))enrolled=true;
            if(!enrolled)return false;
            Attendance.put(map,course,point);
        }else map.remove(course);
        Attendance.put(data,"rooms"+a.id,map);
        if(map.length()==0&&radarMode()==2)Attendance.put(data,"radarMode"+a.id,0);
        save(true);return !writeError;
    }
    // Commit the one-shot guard BEFORE sending. Clearing the displayed
    // history, stopping the process or opening the same course cannot replay a PUT.
    synchronized boolean radarUsed(Account a,String key){
        if(!matches(a))return true;
        JSONArray seen=array("radarUsed"+a.id);
        for(int i=0;i<seen.length();i++)if(key.equals(seen.optString(i)))return true;
        return false;
    }
    synchronized boolean claimRadar(Account a,String key){
        if(radarUsed(a,key))return false;
        String name="radarUsed"+a.id;
        JSONArray seen=array(name);seen.put(key);
        while(seen.length()>512)seen.remove(0);
        Attendance.put(data,name,seen);save(true);
        return !writeError;
    }
}

