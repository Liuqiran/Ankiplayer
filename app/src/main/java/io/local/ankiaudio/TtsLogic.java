package io.local.ankiaudio;
import java.util.*;
import java.util.regex.*;
final class TtsLogic {
    static final class Speech {final String lang,text,voices;final float rate;Speech(String l,String t,float r,String v){lang=l;text=t;rate=r;voices=v;}}
    static final class Item {final String file;final Speech speech;Item(String f,Speech s){file=f;speech=s;}}
    static final Pattern TAG=Pattern.compile("\\[sound:([^\\]\\r\\n]+)\\]|\\[anki:play:([qa]):(\\d+)\\]",Pattern.CASE_INSENSITIVE);
    static final Pattern MUSTACHE=Pattern.compile("\\{\\{([^{}]+)\\}\\}");
    static boolean hasRefs(String s){return s!=null&&s.contains("[anki:play:");}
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
            String field=x.substring(colon+1).trim();if(!fields.containsKey(field))continue;String value=fields.get(field);if(value==null||value.trim().isEmpty())continue;
            float rate=1f;String voices="";for(String opt:opts){if(opt.startsWith("speed="))try{rate=Math.max(.1f,Math.min(3f,Float.parseFloat(opt.substring(6))));}catch(NumberFormatException ignored){}else if(opt.startsWith("voices="))voices=opt.substring(7);}
            out.add(new Speech(opts[0].replace('_','-'),value,rate,voices));
        }return out;
    }
    static List<Item> items(String front,String back,String rawBack,List<Speech> q,List<Speech> a){
        List<Item> result=new ArrayList<>();append(result,front,null,q,false);append(result,back,rawBack,a,true);
        return result;
    }
    private static void append(List<Item> result,String fixed,String raw,List<Speech> speech,boolean back){
        if(fixed==null)return;
        List<String[]> f=tags(fixed),r=tags(raw);boolean mapped=r.size()==f.size()&&!r.isEmpty();
        int unresolved=0;for(int i=0;i<f.size();i++){String[] t=f.get(i);if(t[1]!=null&&(!back||"a".equals(t[1])))unresolved++;}
        // Do not guess which field belongs to a TTS reference if unsupported directives cause a mismatch.
        boolean canSpeak=unresolved==speech.size();int sp=0;
        for(int i=0;i<f.size();i++){
            String[] t=f.get(i);if(back&&((mapped&&"q".equals(r.get(i)[1]))||"q".equals(t[1])))continue;
            if(t[0]!=null){for(String file:AudioLogic.sounds("[sound:"+t[0]+"]"))result.add(new Item(file,null));}
            else if(canSpeak&&sp<speech.size())result.add(new Item(null,speech.get(sp++)));
        }
    }
    private static List<String[]> tags(String s){List<String[]> out=new ArrayList<>();Matcher m=TAG.matcher(s==null?"":s);while(m.find())out.add(new String[]{m.group(1),m.group(2),m.group(3)});return out;}
}
