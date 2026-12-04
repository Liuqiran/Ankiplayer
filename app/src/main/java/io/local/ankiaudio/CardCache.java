package io.local.ankiaudio;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import org.json.*;
import java.util.*;

final class CardCache extends SQLiteOpenHelper {
    static final long TTL=7L*24*60*60*1000;
    private final String epoch;
    private final JSONObject mods;
    private final LinkedHashMap<String,JSONObject> hot=new LinkedHashMap<String,JSONObject>(64,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<String,JSONObject> e){return size()>32;}
    };
    private int writes;
    CardCache(Context c,String epoch,JSONObject mods){super(c,"rendered_cards_v1.db",null,1);this.epoch=epoch;this.mods=mods;}
    public void onCreate(SQLiteDatabase d){d.execSQL("CREATE TABLE rendered (ref TEXT PRIMARY KEY, epoch TEXT NOT NULL, nid TEXT NOT NULL, modified INTEGER NOT NULL, saved INTEGER NOT NULL, payload TEXT NOT NULL)");}
    public void onUpgrade(SQLiteDatabase d,int a,int b){d.execSQL("DROP TABLE IF EXISTS rendered");onCreate(d);}
    private long mod(String nid){return mods==null?-1:mods.optLong(nid,-1);}
    JSONObject get(String ref){
        JSONObject cached=hot.get(ref);if(cached!=null)return cached;
        try(Cursor c=getReadableDatabase().query("rendered",new String[]{"nid","modified","saved","payload"},"ref=? AND epoch=?",new String[]{ref,epoch},null,null,null)){
            if(!c.moveToFirst())return null;
            long current=mod(c.getString(0)),now=System.currentTimeMillis();
            if(current<0||current!=c.getLong(1)||now-c.getLong(2)>TTL||now<c.getLong(2))return null;
            JSONObject data=new JSONObject(c.getString(3));hot.put(ref,data);return data;
        }catch(Exception e){return null;}
    }
    void put(String ref,JSONObject data){
        if(data.optJSONArray("audio")==null||data.optJSONArray("audio").length()==0||data.optBoolean("partial"))return;
        String nid=data.optString("nid","");long modified=mod(nid);
        hot.put(ref,data);
        if(modified<0)return;
        try{
            SQLiteDatabase d=getWritableDatabase();ContentValues v=new ContentValues();v.put("ref",ref);v.put("epoch",epoch);v.put("nid",nid);v.put("modified",modified);v.put("saved",System.currentTimeMillis());v.put("payload",data.toString());
            d.insertWithOnConflict("rendered",null,v,SQLiteDatabase.CONFLICT_REPLACE);
            if(++writes%256==1){d.delete("rendered","saved<? OR epoch<>?",new String[]{Long.toString(System.currentTimeMillis()-TTL),epoch});d.execSQL("DELETE FROM rendered WHERE ref IN (SELECT ref FROM rendered ORDER BY saved DESC LIMIT -1 OFFSET 50000)");}
        }catch(Exception ignored){}
    }
}
