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
    private static final class MediaLookup{
        final Uri tree;final String root;final boolean direct;final Map<String,Uri> files=new HashMap<>();
        MediaLookup(ContentResolver r,Uri tree){
            this.tree=tree;root=mediaRoot(r,tree);direct="com.android.externalstorage.documents".equals(tree.getAuthority());
            if(direct)return; // ExternalStorageProvider has predictable child IDs; don't list a huge directory.
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,root);
            try(Cursor c=r.query(children,new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE},null,null,null)){
                if(c==null)throw new IllegalStateException("无法读取所授权的媒体文件夹");
                while(c.moveToNext())if(!DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2)))files.put(c.getString(1),DocumentsContract.buildDocumentUriUsingTree(tree,c.getString(0)));
            }
        }
        Uri get(String name){
            if(!direct)return files.get(name);
            String sep=root.endsWith(":")||root.endsWith("/")?"":"/";
            return DocumentsContract.buildDocumentUriUsingTree(tree,root+sep+name);
        }
    }
    private static final String[] CARD_COLUMNS={"ord","deck_id","question","answer","answer_simple"};
    private static final class Rendered {
        final int ord; final long deckId; final String front,back,rawBack;
        Rendered(Cursor c){ord=c.getInt(0);deckId=c.getLong(1);front=c.getString(2);back=c.getString(3);rawBack=c.getString(4);}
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
    private static void add(Rendered c,String deck,MediaLookup files,JSONArray tracks,JSONArray group,int[] counts) throws JSONException{
        counts[0]++;
        JSONArray audio=new JSONArray();
        for(String n:AudioLogic.cardSounds(c.front,c.back,c.rawBack)){
            Uri u=files.get(n);if(u==null){counts[1]++;continue;}
            audio.put(new JSONObject().put("name",n).put("uri",u.toString()));
        }
        if(audio.length()>0){group.put(tracks.length());tracks.put(new JSONObject().put("deck",deck).put("audio",audio));}
    }
    static JSONObject playlist(ContentResolver r,Uri tree,List<String> decks,List<Integer> weights,int filter,boolean random,boolean scheduled,int repeat,int gap) throws Exception {
        MediaLookup files=new MediaLookup(r,tree);JSONArray tracks=new JSONArray(),groups=new JSONArray();int[] counts={0,0};
        Uri cardBase=Uri.withAppendedPath(BASE,"cards"),noteBase=Uri.withAppendedPath(BASE,"notes");
        boolean direct=hasCardSearch(r,cardBase);List<Deck> allDecks=direct&&!scheduled?Collections.emptyList():decks(r);
        Set<Long> seenCards=new HashSet<>();
        for(int i=0;i<decks.size();i++){
            String deck=decks.get(i),query=AudioLogic.deckQuery(deck,filter);JSONArray group=new JSONArray();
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
                    String[] columns={"ord","deck_id","question","answer","answer_simple","_id"};
                    try(Cursor c=r.query(cardUri,columns,null,null,null)){
                        if(c!=null&&c.moveToFirst()){
                            long cid=c.getLong(5);
                            if(eligibleCards!=null&&!eligibleCards.contains(cid))continue;
                            if(!seenCards.add(cid))continue;
                            add(new Rendered(c),deck,files,tracks,group,counts);
                        }
                    }
                }
            }else if(direct){
                for(long cid:ids(r,cardBase,query)){
                    if(!seenCards.add(cid))continue;
                    try(Cursor c=r.query(ContentUris.withAppendedId(cardBase,cid),CARD_COLUMNS,null,null,null)){
                        if(c!=null&&c.moveToFirst())add(new Rendered(c),deck,files,tracks,group,counts);
                    }
                }
            }else{
                // Older AnkiDroid: query matching notes, then their individual rendered cards.
                // Cache the matching note IDs per template ordinal to avoid counting siblings
                // that do not match the search filter.
                Set<Long> allowedDecks=new HashSet<>();for(Deck d:allDecks)if(d.name.equals(deck)||d.name.startsWith(deck+"::"))allowedDecks.add(d.id);
                Map<Integer,Set<Long>> matching=new HashMap<>();
                for(long nid:ids(r,noteBase,query)){
                    Uri uri=Uri.withAppendedPath(ContentUris.withAppendedId(noteBase,nid),"cards");
                    List<Rendered> cards=new ArrayList<>();
                    try(Cursor c=r.query(uri,CARD_COLUMNS,null,null,null)){
                        if(c!=null)while(c.moveToNext())cards.add(new Rendered(c));
                    }
                    cards.sort(Comparator.comparingInt(c->c.ord));
                    for(Rendered c:cards){
                        if(!allowedDecks.contains(c.deckId))continue;
                        Set<Long> eligible=matching.get(c.ord);
                        if(eligible==null){eligible=new HashSet<>(ids(r,noteBase,query+" card:"+(c.ord+1)));matching.put(c.ord,eligible);}
                        if(eligible.contains(nid))add(c,deck,files,tracks,group,counts);
                    }
                }
            }
            groups.put(new JSONObject().put("weight",weights.get(i)).put("ids",group));
        }
        return new JSONObject().put("tracks",tracks).put("groups",groups).put("random",random).put("repeat",repeat).put("gap",gap).put("missing",counts[1]).put("mediaLazy",files.direct).put("notes",counts[0]);
    }
}
