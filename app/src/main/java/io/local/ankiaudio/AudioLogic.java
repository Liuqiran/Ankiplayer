package io.local.ankiaudio;
import java.util.*;
import java.util.regex.*;
public final class AudioLogic {
    private static final Pattern SOUND = Pattern.compile("\\[sound:([^\\]\\r\\n]+)\\]", Pattern.CASE_INSENSITIVE);
    private AudioLogic() {}
    public static List<String> sounds(String fields) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        Matcher m = SOUND.matcher(fields == null ? "" : fields);
        while (m.find()) {
            String n = m.group(1);
            if (!n.isEmpty() && !n.equals(".") && !n.equals("..") && !n.contains("/") && !n.contains("\\")) names.add(n);
        }
        return new ArrayList<>(names);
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
