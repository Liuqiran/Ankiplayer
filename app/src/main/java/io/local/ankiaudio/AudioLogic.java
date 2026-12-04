package io.local.ankiaudio;
import java.util.*;
import java.util.regex.*;
public final class AudioLogic {
    private static final Pattern SOUND = Pattern.compile("\\[sound:([^\\]\\r\\n]+)\\]", Pattern.CASE_INSENSITIVE);
    private AudioLogic() {}
    public static List<String> sounds(String fields) {
        List<String> names = new ArrayList<>();
        Matcher m = SOUND.matcher(fields == null ? "" : fields);
        while (m.find()) {
            String n = m.group(1);
            if (!n.isEmpty() && !n.equals(".") && !n.equals("..") && !n.contains("/") && !n.contains("\\")) names.add(n);
        }
        return new ArrayList<>(names);
    }

    // AnkiDroid returns fixed [sound:] tags and raw answer_simple AV references.
    // A q-reference in the answer belongs to FrontSide, not a new answer clip.
    private static final Pattern AV = Pattern.compile("\\[sound:([^\\]\\r\\n]+)\\]|\\[anki:play:([qa]):\\d+\\]", Pattern.CASE_INSENSITIVE);
    private static List<String[]> tokens(String html) {
        List<String[]> out = new ArrayList<>();
        Matcher m = AV.matcher(html == null ? "" : html);
        while (m.find()) out.add(new String[]{m.group(1),m.group(2),m.group()});
        return out;
    }
    public static List<String> cardSounds(String question,String answer,String rawAnswer) {
        List<String> out = sounds(question);
        List<String[]> fixed=tokens(answer), raw=tokens(rawAnswer);
        boolean mapped = raw.size()==fixed.size() && !raw.isEmpty();
        boolean hasRefs = false;
        if(mapped) for(int i=0;i<raw.size();i++){
            String[] r=raw.get(i), f=fixed.get(i);
            if(r[1]!=null) {
                hasRefs=true;
                if(f[1]!=null && !r[2].equals(f[2])) mapped=false;
            } else if(!Objects.equals(r[0],f[0])) mapped=false;
        }
        if(mapped && hasRefs){
            for(int i=0;i<fixed.size();i++) if(!"q".equalsIgnoreCase(raw.get(i)[1]) && fixed.get(i)[0]!=null) out.addAll(sounds(fixed.get(i)[2]));
            return out;
        }
        // Older providers may return literal tags on both sides. Only remove
        // a duplicated front when the actual markup matches, not by filename.
        String back = answer == null ? "" : answer;
        if(question!=null && !question.isEmpty() && back.startsWith(question)) back=back.substring(question.length());
        out.addAll(sounds(back));
        return out;
    }
    static boolean cacheValid(long current,long savedMod,long savedAt,long now,long ttl){
        return current>=0&&current==savedMod&&savedAt<=now&&now-savedAt<=ttl;
    }
    public static String deckQuery(String deck, int filter) {
        return "\"deck:" + deck.replace("\\", "\\\\").replace("\"", "\\\"") + "\" -is:suspended" + (filter == 1 ? " is:due" : filter == 2 ? " -is:new" : "");
    }
    public static final class Picker {
        private final List<List<Integer>> groups;
        private final List<Integer> weights;
        private final List<ArrayDeque<Integer>> bags = new ArrayList<>();
        private final List<Integer> ordered = new ArrayList<>();
        private final Random rng;
        private final boolean random;
        private int position = 0;
        public Picker(List<List<Integer>> groups, List<Integer> weights, boolean random, Random rng) {
            this.groups = groups; this.weights = weights; this.random = random; this.rng = rng;
            if (groups.size() != weights.size()) throw new IllegalArgumentException("weights");
            for (int i=0;i<groups.size();i++) { bags.add(new ArrayDeque<>()); ordered.addAll(groups.get(i)); }
            if (ordered.isEmpty()) throw new IllegalArgumentException("empty playlist");
        }
        public int next() {
            if (!random) { int n = ordered.get(position); position = (position+1)%ordered.size(); return n; }
            int total=0;
            for(int i=0;i<groups.size();i++) if(!groups.get(i).isEmpty()) total += Math.max(1,weights.get(i));
            int pick=rng.nextInt(total);
            for(int i=0;i<groups.size();i++) {
                if(groups.get(i).isEmpty()) continue;
                pick -= Math.max(1,weights.get(i));
                if(pick < 0) {
                    ArrayDeque<Integer> bag=bags.get(i);
                    if(bag.isEmpty()) { List<Integer> copy=new ArrayList<>(groups.get(i)); Collections.shuffle(copy,rng); bag.addAll(copy); }
                    return bag.removeFirst();
                }
            }
            throw new AssertionError();
        }
    }
}
