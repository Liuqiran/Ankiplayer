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
    static Map<String,Uri> media(ContentResolver r, Uri tree) {
        String root=DocumentsContract.getTreeDocumentId(tree);
        Map<String,Uri> out=new HashMap<>();
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,root);
        try(Cursor c=r.query(children,new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE},null,null,null)) {
            if(c==null) throw new IllegalStateException("无法读取所授权的媒体文件夹");
            while(c.moveToNext()) if(!DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2))) out.put(c.getString(1),DocumentsContract.buildDocumentUriUsingTree(tree,c.getString(0)));
        }
        return out;
    }
    static JSONObject playlist(ContentResolver r,Uri tree,List<String> decks,List<Integer> weights,int filter,boolean random,int repeat,int gap) throws Exception {
        Map<String,Uri> files=media(r,tree); JSONArray tracks=new JSONArray(), groups=new JSONArray(); int missing=0, notes=0;
        if(files.isEmpty()) throw new IllegalStateException("媒体文件夹为空，请选择 collection.media 本身，而不是上一级目录。");
        Set<Long> seenNotes=new HashSet<>();
        for(int i=0;i<decks.size();i++) {
            String deck=decks.get(i); JSONArray ids=new JSONArray();
            try(Cursor c=r.query(Uri.withAppendedPath(BASE,"notes"),new String[]{"_id","flds"},AudioLogic.deckQuery(deck,filter),null,"_id ASC")) {
                if(c!=null) while(c.moveToNext()) {
                    long nid=c.getLong(0); if(!seenNotes.add(nid)) continue; notes++;
                    List<String> names=AudioLogic.sounds(c.getString(1)); JSONArray audio=new JSONArray();
                    for(String n:names) {
                        Uri u=files.get(n);
                        if(u==null) { missing++; continue; }
                        audio.put(new JSONObject().put("name",n).put("uri",u.toString()));
                    }
                    if(audio.length()>0) { ids.put(tracks.length()); tracks.put(new JSONObject().put("deck",deck).put("audio",audio)); }
                }
            }
            groups.put(new JSONObject().put("weight",weights.get(i)).put("ids",ids));
        }
        return new JSONObject().put("tracks",tracks).put("groups",groups).put("random",random).put("repeat",repeat).put("gap",gap).put("missing",missing).put("notes",notes);
    }
}
