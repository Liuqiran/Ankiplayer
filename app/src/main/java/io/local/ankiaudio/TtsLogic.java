package io.local.ankiaudio;
import java.util.*;
import java.util.regex.*;
final class TtsLogic {
    static final class Speech {final String lang,text,voices;final float rate;Speech(String l,String t,float r,String v){lang=l;text=t;rate=r;voices=v;}}
    static final class Item {final String file;final Speech speech;Item(String f,Speech s){file=f;speech=s;}}
    static final Pattern TAG=Pattern.compile("\\[sound:([^\\]\\r\\n]+)\\]|\\[anki:play:([qa]):(\\d+)\\]",Pattern.CASE_INSENSITIVE);
    static final Pattern MUSTACHE=Pattern.compile("\\{\\{([^{}]+)\\}\\}");
    static final Pattern BLOCK=Pattern.compile("\\[anki:tts\\b([^\\]]*)\\](.*?)\\[/anki:tts\\s*\\]",Pattern.CASE_INSENSITIVE|Pattern.DOTALL);
    static final Pattern ATTR=Pattern.compile("([a-zA-Z_]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s]+))");
    static boolean hasRefs(String s){if(s==null)return false;Matcher m=TAG.matcher(s);while(m.find())if(m.group(2)!=null)return true;return false;}
    static Speech blockSpeech(String options,String body){
        Map<String,String> attrs=new HashMap<>();Matcher m=ATTR.matcher(options);
        while(m.find())attrs.put(m.group(1).toLowerCase(Locale.ROOT),m.group(2)!=null?m.group(2):m.group(3)!=null?m.group(3):m.group(4));
        String lang=attrs.get("lang");if(lang==null||lang.trim().isEmpty()||body.trim().isEmpty())return null;
        float rate=1f;try{float n=Float.parseFloat(attrs.getOrDefault("speed","1"));if(Float.isFinite(n))rate=Math.max(.1f,Math.min(3f,n));}catch(NumberFormatException ignored){}
        return new Speech(lang.replace('_','-'),body,rate,attrs.getOrDefault("voices",""));
    }
    static String withoutFront(String front,String back){
        if(back==null)return "";
        if(front!=null&&!front.isEmpty()){
            if(back.startsWith(front))return back.substring(front.length());
            String f=front.trim(),a=back.trim();if(!f.isEmpty()&&a.startsWith(f))return a.substring(f.length());
        }
        return back;
    }
    static List<Speech> fromTemplate(String template,Map<String,String> fields){
        List<Speech> out=new ArrayList<>();if(template==null)return out;
        Deque<Boolean> active=new ArrayDeque<>();active.push(true);Matcher m=MUSTACHE.matcher(template);
        while(m.find()){
            String x=m.group(1).trim();if(x.isEmpty())continue;
            if(x.charAt(0)=='#'||x.charAt(0)=='^'){String f=fields.getOrDefault(x.substring(1).trim(),"");boolean present=!f.trim().isEmpty();active.push(active.peek()&&(x.charAt(0)=='#'?present:!present));continue;}
            if(x.charAt(0)=='/'){if(active.size()>1)active.pop();continue;}
            if(!active.peek()||!x.startsWith("tts "))continue;
            int colon=x.indexOf(':');if(colon<0)continue;
            String[] opts=x.substring(4,colon).trim().split("\\s+");if(opts.length==0)continue;
            String field=x.substring(colon+1).trim();if(field.startsWith("text:"))field=field.substring(5).trim();if(!fields.containsKey(field))continue;String value=fields.get(field);if(value==null||value.trim().isEmpty())continue;
            float rate=1f;String voices="";for(String opt:opts){if(opt.startsWith("speed="))try{rate=Math.max(.1f,Math.min(3f,Float.parseFloat(opt.substring(6))));}catch(NumberFormatException ignored){}else if(opt.startsWith("voices="))voices=opt.substring(7);}
            String lang=opts[0].startsWith("lang=")?opts[0].substring(5):opts[0];if(!lang.isEmpty()&&Float.isFinite(rate))out.add(new Speech(lang.replace('_','-'),value,rate,voices));
        }return out;
    }
    static List<Item> items(String front,String back,String rawBack,List<Speech> q,List<Speech> a){return items(front,back,null,rawBack,q,a);}
    static List<Item> items(String front,String back,String rawFront,String rawBack,List<Speech> q,List<Speech> a){
        // Some provider versions return literal TTS blocks only in the simple rendering.
        // Recover them only if no fixed sound refs would be lost; never guess mixed order.
        front=preferRawTts(front,rawFront);back=preferRawTts(back,rawBack);
        List<Item> result=new ArrayList<>();
        append(result,front,null,q,false);
        // Legacy AnkiDroid TTS blocks survive rendering as literal text. FrontSide
        // duplicates that literal block in the answer, unlike native AV references.
        String fixedBack=back,unfixedBack=rawBack;
        if(front!=null&&BLOCK.matcher(front).find()){
            fixedBack=withoutFront(front,back);
            // Some providers wrap the duplicated front differently. The conventional
            // answer divider separates the front from the answer in such templates.
            if(Objects.equals(fixedBack,back)&&back!=null){
                Matcher divider=Pattern.compile("<hr\\b[^>]*\\bid\\s*=\\s*(?:\"answer\"|'answer'|answer)(?=\\s|/|>)[^>]*>",Pattern.CASE_INSENSITIVE).matcher(back);
                if(divider.find()&&BLOCK.matcher(back.substring(0,divider.start())).find())fixedBack=back.substring(divider.end());
            }
            // Preserve raw-reference alignment by dropping the corresponding prefix.
            if(!Objects.equals(fixedBack,back)&&rawBack!=null){
                Matcher divider=Pattern.compile("<hr\\b[^>]*\\bid\\s*=\\s*(?:\"answer\"|'answer'|answer)(?=\\s|/|>)[^>]*>",Pattern.CASE_INSENSITIVE).matcher(rawBack);
                if(divider.find())unfixedBack=rawBack.substring(divider.end());
                else unfixedBack=withoutFront(front,rawBack);
            }
        }
        append(result,fixedBack,unfixedBack,a,true);
        return result;
    }
    private static String preferRawTts(String fixed,String raw){
        if(raw==null||!BLOCK.matcher(raw).find()||hasRefs(raw))return fixed;
        if(fixed==null||!EVENTS.matcher(fixed).find())return raw;
        return fixed;
    }
    private static final Pattern EVENTS=Pattern.compile("\\[anki:tts\\b([^\\]]*)\\](.*?)\\[/anki:tts\\s*\\]|\\[sound:([^\\]\\r\\n]+)\\]|\\[anki:play:([qa]):(\\d+)\\]",Pattern.CASE_INSENSITIVE|Pattern.DOTALL);
    private static String removeBlocks(String s){return BLOCK.matcher(s==null?"":s).replaceAll("");}
    private static void append(List<Item> result,String fixed,String raw,List<Speech> speech,boolean back){
        if(fixed==null)return;
        List<String[]> f=tags(removeBlocks(fixed)),r=tags(removeBlocks(raw));boolean mapped=r.size()==f.size()&&!r.isEmpty();
        int unresolved=0;for(int i=0;i<f.size();i++){String[] v=f.get(i);if(v[1]!=null&&(!back||"a".equals(v[1])))unresolved++;}
        boolean canSpeak=unresolved==speech.size();int sp=0,idx=0;
        Matcher m=EVENTS.matcher(fixed);
        while(m.find()){
            if(m.group(1)!=null){Speech s=blockSpeech(m.group(1),m.group(2));if(s!=null)result.add(new Item(null,s));continue;}
            int i=idx++;
            if(back&&((mapped&&"q".equals(r.get(i)[1]))||"q".equals(m.group(4))))continue;
            if(m.group(3)!=null){for(String file:AudioLogic.sounds("[sound:"+m.group(3)+"]"))result.add(new Item(file,null));}
            else if(canSpeak&&sp<speech.size())result.add(new Item(null,speech.get(sp++)));
        }
    }
    private static List<String[]> tags(String s){List<String[]> out=new ArrayList<>();Matcher m=TAG.matcher(s==null?"":s);while(m.find())out.add(new String[]{m.group(1),m.group(2),m.group(3)});return out;}
}
