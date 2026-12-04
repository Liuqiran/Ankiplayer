package io.local.ankiaudio;
import android.content.Context;
import android.speech.tts.TextToSpeech;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.json.JSONObject;

final class SpeechCache {
    static final long LIMIT=256L*1024*1024;
    private static long lastTrim=0;
    static File dir(Context c){File d=new File(c.getCacheDir(),"speech-v1");d.mkdirs();return d;}
    static File file(Context c,TextToSpeech tts,JSONObject clip) throws Exception {
        String key=new org.json.JSONArray().put(tts.getDefaultEngine()).put(tts.getVoice()==null?"":tts.getVoice().getName()).put(clip.getString("lang")).put(clip.optDouble("rate",1)).put(clip.getString("tts")).toString();
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
        StringBuilder b=new StringBuilder();for(byte n:hash)b.append(String.format(Locale.ROOT,"%02x",n&255));
        return new File(dir(c),b+".wav");
    }
    static synchronized void trim(Context c){
        long now=System.currentTimeMillis();if(now-lastTrim<60000)return;lastTrim=now;
        File[] files=dir(c).listFiles();if(files==null)return;long bytes=0;
        List<File> waves=new ArrayList<>();for(File f:files){if(f.getName().endsWith(".wav")){bytes+=f.length();waves.add(f);}else if(now-f.lastModified()>86400000L)f.delete();}
        waves.sort(Comparator.comparingLong(File::lastModified));
        for(File f:waves){if(bytes<=LIMIT)break;long n=f.length();if(f.delete())bytes-=n;}
    }
}
