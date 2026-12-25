package io.local.ankiaudio;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.session.*;
import android.net.Uri;
import android.speech.tts.*;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class PlaybackService extends Service {
    static volatile String status=Lang.tr("尚未开始"); static volatile boolean running=false;
    private final Handler h=new Handler(Looper.getMainLooper());
    private final ExecutorService loader=Executors.newSingleThreadExecutor(); private volatile int loadGeneration=0; private boolean loading=false;
    private AnkiReader.Resolver resolver; private JSONObject currentTrack; private volatile int requestGeneration=0; private TextToSpeech tts; private boolean ttsReady=false,ttsInitFailed=false; private File pendingSpeech, targetSpeech; private String utterance; private long utteranceId=0; private MediaPlayer player; private MediaSession session; private AudioManager manager; private AudioFocusRequest focus;
    private PowerManager.WakeLock wake; private JSONArray tracks; private AudioLogic.Picker picker;
    private int card=-1,part=0,played=0,repeat=1,gap=0,failed=0,historyPos=-1;
    private final ArrayList<Integer> history=new ArrayList<>(); private final ArrayDeque<Integer> upcoming=new ArrayDeque<>(); private volatile boolean paused=false; private boolean ready=false,focusHeld=false,resumeOnGain=false;
    private static final String CHANNEL="anki_audio"; private final AudioAttributes attrs=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private final BroadcastReceiver noisy=new BroadcastReceiver(){public void onReceive(Context c,Intent i){if(!paused)pause(false);}};
    @Override public void onCreate(){super.onCreate();Lang.init(this);running=true;tts=new TextToSpeech(this,code->new Handler(Looper.getMainLooper()).post(()->{if(!running)return;ttsReady=code==TextToSpeech.SUCCESS;ttsInitFailed=!ttsReady;if(ttsReady){tts.setAudioAttributes(attrs);tts.setOnUtteranceProgressListener(new UtteranceProgressListener(){public void onStart(String id){}public void onDone(String id){h.post(()->{if(id.equals(utterance))speechDone();});}public void onError(String id){h.post(()->{if(id.equals(utterance))speechError();});}});}}));manager=getSystemService(AudioManager.class);wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AnkiAudio:playback");wake.setReferenceCounted(false);
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs).setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(change->{if(change==AudioManager.AUDIOFOCUS_GAIN){focusHeld=true;if(resumeOnGain){resumeOnGain=false;resume();}}else if(change==AudioManager.AUDIOFOCUS_LOSS){focusHeld=false;pause(false);}else if(!paused){pause(true);}},h).build();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,"Anki audio playback",NotificationManager.IMPORTANCE_LOW));
        session=new MediaSession(this,"AnkiAudio");session.setCallback(new MediaSession.Callback(){@Override public void onPlay(){resume();}@Override public void onPause(){pause(false);}@Override public void onSkipToNext(){next();}@Override public void onSkipToPrevious(){previous();}@Override public void onStop(){stopSelf();}},h);session.setActive(true);
        IntentFilter f=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);if(Build.VERSION.SDK_INT>=33)registerReceiver(noisy,f,Context.RECEIVER_EXPORTED);else registerReceiver(noisy,f);
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){String a=i==null?"stop":i.getAction();if("load".equals(a)){status=Lang.tr("载入播放队列…");startForeground(22,notification());load();}else if("toggle".equals(a)){if(paused)resume();else pause(false);}else if("next".equals(a))next();else if("prev".equals(a))previous();else stopSelf();return START_NOT_STICKY;}
    private void load(){
        final int generation=++loadGeneration;final AnkiReader.Resolver old=resolver;resolver=null;requestGeneration++;currentTrack=null;upcoming.clear();loading=true;h.removeCallbacksAndMessages(null);release();picker=null;paused=false;unhold();
        loader.submit(()->{try{
            if(old!=null)old.close();
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=openFileInput("queue.json")){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
            JSONObject q=new JSONObject(out.toString(StandardCharsets.UTF_8.name()));JSONArray loadedTracks=q.getJSONArray("tracks");int loadedRepeat=q.getInt("repeat"),loadedGap=q.getInt("gap");JSONArray groups=q.getJSONArray("groups");
            List<List<Integer>> ids=new ArrayList<>();List<Integer> weights=new ArrayList<>();
            for(int j=0;j<groups.length();j++){JSONObject g=groups.getJSONObject(j);weights.add(g.getInt("weight"));JSONArray arr=g.getJSONArray("ids");List<Integer> list=new ArrayList<>();for(int k=0;k<arr.length();k++)list.add(arr.getInt(k));ids.add(list);}
            String mediaTree=q.optString("mediaTree","");AnkiReader.Resolver loadedResolver=new AnkiReader.Resolver(this,mediaTree.isEmpty()?null:Uri.parse(mediaTree),getSharedPreferences("cache",0).getString("epoch","0"),q.optJSONObject("noteMods"));
            AudioLogic.Picker loadedPicker=new AudioLogic.Picker(ids,weights,q.getBoolean("random"),new Random());
            h.post(()->{if(generation!=loadGeneration||!running){loadedResolver.close();return;}tracks=loadedTracks;resolver=loadedResolver;repeat=loadedRepeat;gap=loadedGap;picker=loadedPicker;history.clear();historyPos=-1;failed=0;loading=false;paused=false;resumeOnGain=false;next();});
        }catch(Exception e){h.post(()->{if(generation==loadGeneration&&running)failStop(Lang.tr("队列加载失败：")+e.getMessage());});}});
    }
    private boolean acquireFocus(){if(!focusHeld)focusHeld=manager.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;return focusHeld;}
    private void hold(){if(!wake.isHeld())wake.acquire();}
    private void unhold(){if(wake.isHeld())wake.release();}
    private void next(){if(picker==null)return;h.removeCallbacksAndMessages(null);release();if(historyPos+1<history.size())card=history.get(++historyPos);else{card=upcoming.isEmpty()?picker.next():upcoming.removeFirst();history.add(card);historyPos++;if(history.size()>500){history.remove(0);historyPos--;}}part=0;played=0;resolveCard();}
    private void previous(){if(picker==null)return;h.removeCallbacksAndMessages(null);release();if(historyPos>0)card=history.get(--historyPos);part=0;played=0;resolveCard();}
    private void resolveCard(){
        final int request=++requestGeneration,generation=loadGeneration,index=card;currentTrack=null;release();if(!paused)hold();
        status=Lang.tr("Reading card ")+(index+1)+" / "+tracks.length();publish();
        final JSONObject ref=tracks.optJSONObject(index);final AnkiReader.Resolver source=resolver;
        while(upcoming.size()<5)upcoming.addLast(picker.next());
        final List<JSONObject> warm=new ArrayList<>();for(int n:upcoming)if(n!=index)warm.add(tracks.optJSONObject(n));
        loader.submit(()->{JSONObject result=null;try{result=source.resolve(ref);}catch(Exception ignored){}final JSONObject loaded=result;
            h.post(()->{if(!running||generation!=loadGeneration||request!=requestGeneration)return;currentTrack=loaded;if(paused)return;if(loaded==null||loaded.optJSONArray("audio")==null||loaded.optJSONArray("audio").length()==0){skipEmpty();return;}play();});
            for(JSONObject next:warm){if(generation!=loadGeneration||request!=requestGeneration||!running||paused||Thread.currentThread().isInterrupted())break;try{source.resolve(next);}catch(Exception ignored){}}
        });
    }
    private void skipEmpty(){
        if(paused)return;failed++;if(failed>=100){status=Lang.tr("No playable audio/TTS yet; retrying in 30 seconds");publish();unhold();h.postDelayed(()->{failed=0;next();},30000);}else if(!paused)h.postDelayed(this::next,30);
    }
    private JSONObject clip() throws JSONException{return currentTrack.getJSONArray("audio").getJSONObject(part);}
    private void play(){if(currentTrack==null)return;release();if(paused){try{status=currentTrack.getString("deck")+"  ·  "+clip().getString("name");}catch(Exception ignored){}publish();return;}if(!acquireFocus()){pause(false);status=Lang.tr("无法获得音频焦点，请暂停其他播放器后重试");publish();return;}hold();try{JSONObject t=currentTrack,c=clip();status=t.getString("deck")+"  ·  "+c.getString("name")+"  ("+(played+1)+"/"+repeat+")";
        if(c.has("tts")){
            if(!ttsReady){if(ttsInitFailed){ttsFailure("Android TTS initialization failed");return;}status=Lang.tr("TTS engine not ready");publish();final int req=requestGeneration;h.postDelayed(()->{if(!paused&&req==requestGeneration){if(ttsReady)play();else ttsFailure("Android TTS engine initialization timeout");}},10000);return;}
            if(!configureVoice(c)){ttsFailure("TTS language unavailable: "+c.getString("lang"));return;}
            tts.setSpeechRate((float)c.optDouble("rate",1));String spoken=c.getString("tts");
            if(spoken.length()>TextToSpeech.getMaxSpeechInputLength()){ttsFailure("TTS text exceeds Android engine limit");return;}
            File file=SpeechCache.file(this,tts,c);
            if(file.isFile()&&file.length()>44){file.setLastModified(System.currentTimeMillis());try{playMedia(Uri.fromFile(file));return;}catch(Exception e){release();file.delete();speakDirect();return;}}
            targetSpeech=file;pendingSpeech=new File(file.getParentFile(),file.getName()+"."+UUID.randomUUID()+".tmp");utterance="anki-"+(++utteranceId);
            int rc=tts.synthesizeToFile(spoken,new Bundle(),pendingSpeech,utterance);
            if(rc==TextToSpeech.ERROR){speechError();}else{String id=utterance;h.postDelayed(()->{if(id.equals(utterance)&&pendingSpeech!=null){utterance=null;tts.stop();speechError();}},8000);publish();}return;
        }
        playMedia(Uri.parse(c.getString("uri")));
    }catch(Exception e){bad();}}
    private void playMedia(Uri uri) throws Exception {
        MediaPlayer p=new MediaPlayer();player=p;ready=false;p.setAudioAttributes(attrs);p.setDataSource(this,uri);p.setOnPreparedListener(mp->{if(player!=mp)return;ready=true;if(!paused){mp.start();publish();}});p.setOnCompletionListener(mp->{if(player==mp){failed=0;advance(false);}});p.setOnErrorListener((mp,what,extra)->{if(player==mp){if("file".equals(uri.getScheme())){new File(uri.getPath()).delete();release();speakDirect();}else bad();}return true;});p.prepareAsync();publish();
    }
    private void speechDone(){
        utterance=null;if(pendingSpeech==null){failed=0;advance(false);return;}
        File temp=pendingSpeech,dest=targetSpeech;pendingSpeech=null;targetSpeech=null;
        if(temp.length()>44&&temp.renameTo(dest)){try{playMedia(Uri.fromFile(dest));loader.submit(()->SpeechCache.trim(this));return;}catch(Exception e){dest.delete();}}
        temp.delete();speakDirect();
    }
    private void speechError(){utterance=null;if(pendingSpeech!=null){pendingSpeech.delete();pendingSpeech=null;targetSpeech=null;speakDirect();}else ttsFailure("Android TTS speech failed");}
    private void ttsFailure(String message){android.util.Log.w("AnkiAudioTTS",message);status=message;publish();h.postDelayed(()->{if(!paused)bad();},2500);}
    private static boolean sameLanguage(Locale a,Locale b){String x=a.getLanguage(),y=b.getLanguage();return x.equals(y)||(("fil".equals(x)||"tl".equals(x))&&("fil".equals(y)||"tl".equals(y)));}
    private boolean configureVoice(JSONObject c) throws JSONException {
        Locale wanted=Locale.forLanguageTag(c.getString("lang").replace('_','-'));
        Set<Voice> available=tts.getVoices();List<Voice> voices=available==null?Collections.emptyList():new ArrayList<>(available);
        for(String name:c.optString("voices","").split(",")){for(Voice v:voices)if(v.getName().equals(name.trim())&&sameLanguage(v.getLocale(),wanted)&&tts.setVoice(v)==TextToSpeech.SUCCESS)return true;}
        // Prefer installed voices, preserving the card's language and region. Never fall back to English for Filipino.
        boolean supported=tts.setLanguage(wanted)>=TextToSpeech.LANG_AVAILABLE;
        if(!supported&&("fil".equals(wanted.getLanguage())||"tl".equals(wanted.getLanguage())))supported=tts.setLanguage(Locale.forLanguageTag("fil".equals(wanted.getLanguage())?"tl-PH":"fil-PH"))>=TextToSpeech.LANG_AVAILABLE;
        if(supported)return true;
        List<Voice> matching=new ArrayList<>();for(Voice v:voices)if(sameLanguage(v.getLocale(),wanted)&&!v.getFeatures().contains("notInstalled"))matching.add(v);
        matching.sort(Comparator.comparing((Voice v)->!v.getLocale().getCountry().equals(wanted.getCountry())).thenComparing(Voice::isNetworkConnectionRequired).thenComparing(Voice::getName));
        for(Voice v:matching)if(tts.setVoice(v)==TextToSpeech.SUCCESS)return true;
        return false;
    }
    private void speakDirect(){try{utterance="anki-"+(++utteranceId);String id=utterance;String spoken=clip().getString("tts");status=Lang.tr("TTS")+": "+clip().getString("lang")+" · "+spoken;publish();if(tts.speak(spoken,TextToSpeech.QUEUE_FLUSH,null,id)==TextToSpeech.ERROR){utterance=null;ttsFailure("Android TTS rejected speech: "+clip().getString("lang"));}else h.postDelayed(()->{if(id.equals(utterance)){utterance=null;tts.stop();ttsFailure("Android TTS playback timeout");}},Math.max(30000L,spoken.length()*300L));}catch(Exception e){utterance=null;ttsFailure("Android TTS error: "+e.getClass().getSimpleName());}}
    private void cancelSpeech(){if(utterance!=null){utterance=null;if(tts!=null)tts.stop();}if(pendingSpeech!=null){pendingSpeech.delete();pendingSpeech=null;targetSpeech=null;}}
    private void bad(){failed++;if(failed>=100){status=Lang.tr("Audio unavailable; retrying in 30 seconds");publish();release();unhold();h.postDelayed(()->{failed=0;next();},30000);return;}advance(true);}
    private void advance(boolean error){release();try{part++;if(part>=currentTrack.getJSONArray("audio").length()){if(++played>=repeat){if(!paused)h.postDelayed(this::next,error?50:gap*1000L);return;}part=0;}if(!paused)h.postDelayed(this::play,error?50:gap*1000L);}catch(Exception e){failStop(Lang.tr("播放队列异常：")+e.getMessage());}}
    private void pause(boolean transientLoss){if(loading)return;resumeOnGain=transientLoss;paused=true;h.removeCallbacksAndMessages(null);cancelSpeech();if(player!=null&&ready)try{player.pause();}catch(Exception ignored){}if(!transientLoss){manager.abandonAudioFocusRequest(focus);focusHeld=false;}unhold();publish();}
    private void resume(){if(picker==null||!paused)return;paused=false;resumeOnGain=false;if(!acquireFocus()){paused=true;status=Lang.tr("音频焦点不可用");publish();return;}hold();if(currentTrack==null){resolveCard();return;}if(currentTrack.optJSONArray("audio")==null||currentTrack.optJSONArray("audio").length()==0){next();return;}if(player!=null&&ready){try{player.start();publish();return;}catch(Exception ignored){}}if(player!=null&&!ready){publish();return;}try{if(part>=currentTrack.getJSONArray("audio").length())next();else play();}catch(Exception e){failStop(Lang.tr("恢复播放失败"));}}
    private void release(){cancelSpeech();ready=false;if(player!=null){MediaPlayer p=player;player=null;p.release();}}
    private void failStop(String msg){status=msg;stopSelf();}
    private PendingIntent command(String action,int code){return PendingIntent.getService(this,code,new Intent(this,PlaybackService.class).setAction(action),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);}
    private Notification notification(){PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(paused?Lang.tr("Anki Audio · 已暂停"):"Anki Audio").setContentText(status).setContentIntent(open).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(!paused).addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous,Lang.tr("上一张"),command("prev",1)).build()).addAction(new Notification.Action.Builder(paused?android.R.drawable.ic_media_play:android.R.drawable.ic_media_pause,paused?Lang.tr("播放"):Lang.tr("暂停"),command("toggle",2)).build()).addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next,Lang.tr("下一张"),command("next",3)).build()).addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,Lang.tr("停止"),command("stop",4)).build()).setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0,1,2)).build();}
    private void publish(){if(session==null)return;session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,status).putString(MediaMetadata.METADATA_KEY_ARTIST,"Anki Audio Player").build());session.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_SKIP_TO_PREVIOUS|PlaybackState.ACTION_STOP).setState(paused?PlaybackState.STATE_PAUSED:PlaybackState.STATE_PLAYING,PlaybackState.PLAYBACK_POSITION_UNKNOWN,paused?0:1).build());getSystemService(NotificationManager.class).notify(22,notification());}
    @Override public void onDestroy(){running=false;loadGeneration++;requestGeneration++;final AnkiReader.Resolver old=resolver;if(old!=null)loader.submit(old::close);loader.shutdown();h.removeCallbacksAndMessages(null);release();if(tts!=null)tts.shutdown();if(manager!=null&&focus!=null)manager.abandonAudioFocusRequest(focus);unhold();unregisterReceiver(noisy);if(session!=null){session.setActive(false);session.release();}stopForeground(STOP_FOREGROUND_REMOVE);if(!status.contains("失败")&&!status.toLowerCase(Locale.ROOT).contains("failed"))status=Lang.tr("已停止");super.onDestroy();}
}
