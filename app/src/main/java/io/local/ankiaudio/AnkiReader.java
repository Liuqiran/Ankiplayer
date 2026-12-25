package io.local.ankiaudio;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.util.*;
import org.json.*;

final class AnkiReader {
    static final String PERMISSION="com.ichi2.anki.permission.READ_WRITE_DATABASE";
    static final Uri BASE=Uri.parse("content://com.ichi2.anki.flashcards");
    static final class Deck { final String name; final long id; Deck(String n,long i){name=n;id=i;} }
    static List<Deck> decks(ContentResolver r) {
        List<Deck> out=new ArrayList<>();
        try(Cursor c=r.query(Uri.withAppendedPath(BASE,"decks"),new String[]{"deck_name","deck_id"},null,null,null)) {
            if(c!=null) while(c.moveToNext()) out.add(new Deck(c.getString(0),c.getLong(1)));
        }
        out.sort(Comparator.comparing(d->d.name)); return out;
    }
    static String mediaRoot(ContentResolver r,Uri tree){
        String root=DocumentsContract.getTreeDocumentId(tree);
        if(root.equals("collection.media")||root.endsWith("/collection.media")||root.endsWith(":collection.media"))return root;
        Uri current=DocumentsContract.buildDocumentUriUsingTree(tree,root);
        try(Cursor c=r.query(current,new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()&&"collection.media".equals(c.getString(0)))return root;
        }
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,root);
        try(Cursor c=r.query(children,new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE},null,null,null)){
            if(c!=null)while(c.moveToNext())if("collection.media".equals(c.getString(1))&&DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2)))return c.getString(0);
        }
        throw new IllegalStateException("请选择 AnkiDroid 上级目录或 collection.media 本身");
    }
    static final class MediaLookup{
        final Uri tree;final String root;final boolean direct;final ContentResolver resolver;final Map<String,Uri> files=new HashMap<>();long lastScan=0;
        MediaLookup(ContentResolver r,Uri tree){
            this.tree=tree;this.resolver=r;root=tree==null?null:mediaRoot(r,tree);direct=tree!=null&&"com.android.externalstorage.documents".equals(tree.getAuthority());
            if(tree==null||direct)return;
            scan();
        }
        void scan(){lastScan=android.os.SystemClock.elapsedRealtime();files.clear();
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,root);
            try(Cursor c=resolver.query(children,new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE},null,null,null)){
                if(c==null)throw new IllegalStateException("无法读取所授权的媒体文件夹");
                while(c.moveToNext())if(!DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2)))files.put(c.getString(1),DocumentsContract.buildDocumentUriUsingTree(tree,c.getString(0)));
            }
        }
        Uri get(String name){
            if(tree==null)return null;
            if(!direct){if(!files.containsKey(name)&&android.os.SystemClock.elapsedRealtime()-lastScan>60000)scan();return files.get(name);}
            String sep=root.endsWith(":")||root.endsWith("/")?"":"/";
            return DocumentsContract.buildDocumentUriUsingTree(tree,root+sep+name);
        }
    }
    private static final String[] CARD_COLUMNS={"ord","deck_id","question","answer","answer_simple","note_id","question_simple"};
    private static final class Rendered {
        final int ord; final long deckId,nid; final String front,back,rawBack,rawFront;
        Rendered(Cursor c){ord=c.getInt(0);deckId=c.getLong(1);front=c.getString(2);back=c.getString(3);rawBack=c.getString(4);nid=c.getLong(5);rawFront=c.getString(6);}
    }
    private static List<Long> ids(ContentResolver r,Uri uri,String query) {
        List<Long> out=new ArrayList<>();
        try(Cursor c=r.query(uri,new String[]{"_id"},query,null,null)){
            if(c!=null) while(c.moveToNext()) out.add(c.getLong(0));
        }
        Collections.sort(out);return out;
    }
    private static boolean hasCardSearch(ContentResolver r,Uri uri){
        try{return r.getType(uri)!=null;}catch(IllegalArgumentException|UnsupportedOperationException e){return false;}
    }
    private static void reference(String deck,Uri uri,JSONArray tracks,JSONArray group) throws JSONException {
        group.put(tracks.length());tracks.put(new JSONObject().put("deck",deck).put("ref",uri.toString()));
    }
    static final class Resolver {
        final ContentResolver r; final MediaLookup media; final Map<Long,String[]> fields=new HashMap<>(); final Map<String,String[]> templates=new HashMap<>();
        final CardCache cache;
        Resolver(Context c,Uri tree,String epoch,JSONObject mods){this.r=c.getContentResolver();media=new MediaLookup(r,tree);cache=new CardCache(c,epoch,mods);}
        void close(){cache.close();}
        private String[] template(long mid,int ord){
            String key=mid+":"+ord;if(templates.containsKey(key))return templates.get(key);
            Uri model=ContentUris.withAppendedId(Uri.withAppendedPath(BASE,"models"),mid);
            String[] result=null;
            try(Cursor c=r.query(Uri.withAppendedPath(model,"templates"),new String[]{"ord","question_format","answer_format"},null,null,null)){
                if(c!=null)while(c.moveToNext())if(c.getInt(0)==ord){result=new String[]{c.getString(1),c.getString(2)};break;}
            }
            templates.put(key,result);return result;
        }
        private List<TtsLogic.Speech> speech(Rendered c,boolean back){
            List<TtsLogic.Speech> empty=Collections.emptyList();
            Uri note=ContentUris.withAppendedId(Uri.withAppendedPath(BASE,"notes"),c.nid);
            try(Cursor n=r.query(note,new String[]{"mid","flds"},null,null,null)){
                if(n==null||!n.moveToFirst())return empty;
                long mid=n.getLong(0);String[] values=n.getString(1).split("\u001f",-1);
                String[] names=fields.get(mid);
                if(names==null){try(Cursor f=r.query(ContentUris.withAppendedId(Uri.withAppendedPath(BASE,"models"),mid),new String[]{"field_names"},null,null,null)){
                    if(f==null||!f.moveToFirst())return empty;names=f.getString(0).split("\u001f",-1);fields.put(mid,names);
                }}
                Map<String,String> map=new HashMap<>();for(int k=0;k<Math.min(names.length,values.length);k++)map.put(names[k],values[k]);
                String[] t=template(mid,c.ord);if(t==null)t=template(mid,0);if(t==null)return empty;
                return TtsLogic.fromTemplate(t[back?1:0],map);
            }
        }
        JSONObject resolve(JSONObject track) throws Exception {
            String ref=track.getString("ref");JSONObject raw=cache.get(ref);
            if(raw==null){raw=render(track);cache.put(ref,raw);}
            JSONArray audio=new JSONArray(),items=raw.getJSONArray("audio");for(int i=0;i<items.length();i++){JSONObject item=items.getJSONObject(i);if(item.has("tts"))audio.put(item);else{Uri u=media.get(item.getString("file"));if(u!=null)audio.put(new JSONObject().put("name",item.getString("name")).put("uri",u.toString()));}}
            return new JSONObject().put("deck",track.getString("deck")).put("audio",audio);
        }
        private JSONObject render(JSONObject track) throws Exception {
            Uri uri=Uri.parse(track.getString("ref"));JSONArray clips=new JSONArray();long nid=0;boolean partial=false;
            try(Cursor c=r.query(uri,CARD_COLUMNS,null,null,null)){
                if(c==null||!c.moveToFirst())return new JSONObject().put("deck",track.getString("deck")).put("audio",clips);
                Rendered card=new Rendered(c);nid=card.nid;
                List<TtsLogic.Speech> q=Collections.emptyList(),a=Collections.emptyList();
                if(TtsLogic.hasRefs(card.front)||TtsLogic.hasRefs(card.back)){
                    try{q=speech(card,false);a=speech(card,true);}catch(Exception ignored){partial=true;}
                }
                for(TtsLogic.Item item:TtsLogic.items(card.front,card.back,card.rawFront,card.rawBack,q,a)){
                    if(item.speech!=null){
                        String spoken=android.text.Html.fromHtml(item.speech.text,android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim();
                        if(!spoken.isEmpty())clips.put(new JSONObject().put("name",spoken).put("tts",spoken).put("lang",item.speech.lang).put("rate",item.speech.rate).put("voices",item.speech.voices));
                    }else{clips.put(new JSONObject().put("name",item.file).put("file",item.file));}
                }
            }
            return new JSONObject().put("nid",Long.toString(nid)).put("partial",partial).put("audio",clips);
        }
    }
    static JSONObject playlist(ContentResolver r,Uri tree,List<String> decks,List<Integer> weights,int filter,boolean random,boolean scheduled,int repeat,int gap) throws Exception {
        JSONArray tracks=new JSONArray(),groups=new JSONArray();JSONObject mods=new JSONObject();
        Uri cardBase=Uri.withAppendedPath(BASE,"cards"),noteBase=Uri.withAppendedPath(BASE,"notes");
        boolean direct=hasCardSearch(r,cardBase);List<Deck> allDecks=direct&&!scheduled?Collections.emptyList():decks(r);
        Set<Long> seenCards=new HashSet<>();
        for(int i=0;i<decks.size();i++){
            String deck=decks.get(i),query=AudioLogic.deckQuery(deck,filter);JSONArray group=new JSONArray();
            try(Cursor notes=r.query(noteBase,new String[]{"_id","mod"},query,null,null)){if(notes!=null)while(notes.moveToNext())mods.put(Long.toString(notes.getLong(0)),notes.getLong(1));}catch(Exception ignored){}
            if(scheduled){
                Deck chosen=null;for(Deck d:allDecks)if(d.name.equals(deck)){chosen=d;break;}
                if(chosen==null)throw new IllegalStateException("牌组不存在："+deck);
                Set<Long> eligibleCards=direct&&filter!=0?new HashSet<>(ids(r,cardBase,query)):null;
                Map<Integer,Set<Long>> matching=new HashMap<>();
                List<long[]> scheduledCards=new ArrayList<>();
                Uri schedule=Uri.withAppendedPath(BASE,"schedule");
                try(Cursor c=r.query(schedule,new String[]{"note_id","ord"},"limit=?,deckID=?",new String[]{"1000",Long.toString(chosen.id)},null)){
                    if(c!=null)while(c.moveToNext())scheduledCards.add(new long[]{c.getLong(0),c.getInt(1)});
                }
                Set<String> seen=new HashSet<>();
                for(long[] key:scheduledCards){
                    long nid=key[0];int ord=(int)key[1];
                    if(!seen.add(nid+":"+ord))continue;
                    if(!direct&&filter!=0){
                        Set<Long> allowed=matching.get(ord);
                        if(allowed==null){allowed=new HashSet<>(ids(r,noteBase,query+" card:"+(ord+1)));matching.put(ord,allowed);}
                        if(!allowed.contains(nid))continue;
                    }
                    Uri cardUri=ContentUris.withAppendedId(Uri.withAppendedPath(ContentUris.withAppendedId(noteBase,nid),"cards"),ord);
                    String[] columns={"_id"};
                    try(Cursor c=r.query(cardUri,columns,null,null,null)){
                        if(c!=null&&c.moveToFirst()){
                            long cid=c.getLong(0);
                            if(eligibleCards!=null&&!eligibleCards.contains(cid))continue;
                            if(!seenCards.add(cid))continue;
                            reference(deck,cardUri,tracks,group);
                        }
                    }
                }
            }else if(direct){
                for(long cid:ids(r,cardBase,query)){
                    if(!seenCards.add(cid))continue;
                    reference(deck,ContentUris.withAppendedId(cardBase,cid),tracks,group);
                }
            }else{
                // Older AnkiDroid: query matching notes, then their individual rendered cards.
                // Cache the matching note IDs per template ordinal to avoid counting siblings
                // that do not match the search filter.
                Set<Long> allowedDecks=new HashSet<>();for(Deck d:allDecks)if(d.name.equals(deck)||d.name.startsWith(deck+"::"))allowedDecks.add(d.id);
                Map<Integer,Set<Long>> matching=new HashMap<>();
                for(long nid:ids(r,noteBase,query)){
                    Uri uri=Uri.withAppendedPath(ContentUris.withAppendedId(noteBase,nid),"cards");
                    List<int[]> ords=new ArrayList<>();
                    try(Cursor c=r.query(uri,new String[]{"ord","deck_id"},null,null,null)){
                        if(c!=null)while(c.moveToNext())if(allowedDecks.contains(c.getLong(1)))ords.add(new int[]{c.getInt(0)});
                    }
                    ords.sort(Comparator.comparingInt(x->x[0]));
                    for(int[] entry:ords){int ord=entry[0];Set<Long> eligible=matching.get(ord);
                        if(eligible==null){eligible=new HashSet<>(ids(r,noteBase,query+" card:"+(ord+1)));matching.put(ord,eligible);}
                        if(eligible.contains(nid))reference(deck,ContentUris.withAppendedId(uri,ord),tracks,group);
                    }
                }
            }
            groups.put(new JSONObject().put("weight",weights.get(i)).put("ids",group));
        }
        return new JSONObject().put("tracks",tracks).put("groups",groups).put("random",random).put("repeat",repeat).put("gap",gap).put("missing",0).put("mediaLazy",true).put("notes",tracks.length()).put("mediaTree",tree==null?"":tree.toString()).put("noteMods",mods);
    }
}
