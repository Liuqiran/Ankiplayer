package io.local.ankiaudio;
import java.util.*;
public class AudioLogicTest {
    private static int checks=0;
    static void expect(boolean condition,String label){checks++;if(!condition)throw new AssertionError(label);}
    public static void main(String[] args){
        expect(AudioLogic.sounds("word\u001f[sound:日本語.mp3][sound:test.opus][sound:日本語.mp3]").equals(Arrays.asList("日本語.mp3","test.opus","日本語.mp3")),"multi-field, Unicode, duplicate");
        expect(AudioLogic.sounds("[sound:../x.mp3][sound:a/b.ogg][sound:..][sound:a\\b.mp3]").isEmpty(),"reject paths");
        expect(AudioLogic.sounds(null).isEmpty(),"null field");
        expect(AudioLogic.sounds("[SOUND:a.ogg]").equals(Arrays.asList("a.ogg")),"case insensitive tag");
        expect(AudioLogic.cardSounds("[sound:q.mp3][sound:q.mp3]","[sound:q.mp3][sound:q.mp3]<hr id=answer>[sound:b.mp3][sound:q.mp3]","[anki:play:q:0][anki:play:q:1]<hr id=answer>[anki:play:a:0][anki:play:a:1]").equals(Arrays.asList("q.mp3","q.mp3","b.mp3","q.mp3")),"render order; exclude FrontSide references; retain intentional duplicates");
        expect(AudioLogic.cardSounds("[sound:q.mp3]","[sound:b.mp3][sound:q.mp3]","[anki:play:a:0][anki:play:a:1]").equals(Arrays.asList("q.mp3","b.mp3","q.mp3")),"explicit answer repeats");
        expect(AudioLogic.cardSounds("front [sound:q.mp3]","front [sound:q.mp3]<hr id=answer>[sound:b.mp3]",null).equals(Arrays.asList("q.mp3","b.mp3")),"legacy front prefix");
        expect(AudioLogic.cardSounds("front [sound:q.mp3]","[sound:q.mp3][sound:b.mp3]","[sound:q.mp3][sound:b.mp3]").equals(Arrays.asList("q.mp3","q.mp3","b.mp3")),"do not globally deduplicate");
        expect(AudioLogic.cardSounds("[sound:q.mp3]","[anki:play:q:1][sound:b.mp3]","[anki:play:q:1][anki:play:a:0]").equals(Arrays.asList("q.mp3","b.mp3")),"unresolved TTS");
        expect(AudioLogic.cardSounds("no audio","[sound:b.mp3]",null).equals(Arrays.asList("b.mp3")),"back only");
        expect(AudioLogic.deckQuery("Japanese::Core",1).equals("\"deck:Japanese::Core\" -is:suspended is:due"),"due deck query");
        expect(AudioLogic.deckQuery("A B",2).contains("-is:new"),"non-new filter");
        expect(AudioLogic.deckQuery("A\"B",0).contains("A\\\"B"),"quote escaping");
        List<List<Integer>> groups=Arrays.asList(Arrays.asList(0,1),Arrays.asList(2,3),Arrays.asList(4,5));
        AudioLogic.Picker seq=new AudioLogic.Picker(groups,Arrays.asList(70,20,10),false,new Random(1));
        for(int i=0;i<30;i++)expect(seq.next()==i%6,"sequential repeat");
        AudioLogic.Picker random=new AudioLogic.Picker(groups,Arrays.asList(70,20,10),true,new Random(99));int[] counts=new int[3];
        for(int i=0;i<100000;i++)counts[random.next()/2]++;
        expect(Math.abs(counts[0]/100000.0-.7)<.01,"70 percent");expect(Math.abs(counts[1]/100000.0-.2)<.01,"20 percent");expect(Math.abs(counts[2]/100000.0-.1)<.01,"10 percent");
        AudioLogic.Picker bag=new AudioLogic.Picker(Arrays.asList(Arrays.asList(1,2,3,4),Collections.emptyList()),Arrays.asList(1,999),true,new Random(1));
        for(int i=0;i<20;i++){Set<Integer> set=new HashSet<>();for(int j=0;j<4;j++)set.add(bag.next());expect(set.size()==4,"shuffle bag without repeats within cycle; ignores empty groups");}
        boolean rejected=false;try{new AudioLogic.Picker(Arrays.asList(Collections.emptyList()),Arrays.asList(1),true,new Random());}catch(IllegalArgumentException e){rejected=true;}expect(rejected,"empty queue rejected");
        Map<String,String> fields=new HashMap<>();fields.put("Tagalog","Magandang umaga");fields.put("English","Good morning");
        List<TtsLogic.Speech> speech=TtsLogic.fromTemplate("{{#Tagalog}}{{tts fil_PH speed=0.8:Tagalog}}{{/Tagalog}}{{^Tagalog}}{{tts en_US:English}}{{/Tagalog}}",fields);
        expect(speech.size()==1&&speech.get(0).lang.equals("fil-PH")&&speech.get(0).text.equals("Magandang umaga")&&speech.get(0).rate==0.8f,"TTS language, field, condition, speed");
        List<TtsLogic.Item> mix=TtsLogic.items("[sound:a.mp3][anki:play:q:1]","[sound:a.mp3][anki:play:q:1][sound:b.mp3]","[anki:play:q:0][anki:play:q:1][anki:play:a:0]",speech,Collections.emptyList());
        expect(mix.size()==3&&mix.get(0).file.equals("a.mp3")&&mix.get(1).speech.text.equals("Magandang umaga")&&mix.get(2).file.equals("b.mp3"),"mixed audio and TTS; skip FrontSide");
        expect(AudioLogic.cacheValid(42,42,100,110,20),"cache hit for unchanged note");
        expect(!AudioLogic.cacheValid(43,42,100,110,20),"edited note invalidates cache");
        expect(!AudioLogic.cacheValid(-1,-1,100,110,20),"unknown note modification not reused across sessions");
        expect(!AudioLogic.cacheValid(42,42,100,121,20),"expired cache");
        expect(!AudioLogic.cacheValid(42,42,120,110,20),"clock moved backwards");
        System.out.println("PASS: "+checks+" checks; random draw counts = "+Arrays.toString(counts));
    }
}
