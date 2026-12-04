package io.local.ankiaudio;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.text.*;
import android.provider.DocumentsContract;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class MainActivity extends Activity {
    private static final int INK=0xff17332e, MUTED=0xff4b625d;
    private LinearLayout root; private TextView status, folder, now; private Button start, refresh, pickDecks, pickFolder; private TextView selectedSummary;
    private Spinner filter, order, repeats, gap; private Uri tree;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LinkedHashMap<String,Integer> selected=new LinkedHashMap<>();
    private List<AnkiReader.Deck> available=Collections.emptyList();
    private final ExecutorService folderWorker=Executors.newSingleThreadExecutor();
    private boolean loadingDecks=false, restoring=true, resumed=false;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable ticker=new Runnable(){public void run(){now.setText(PlaybackService.status);handler.postDelayed(this,1000);}};
    private int dp(int v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
    private TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(5),0,dp(5));return t;}
    private void heading(String s){TextView t=text(s,18,INK);t.setTypeface(null,1);root.addView(t);}
    private Button button(String name,View.OnClickListener l){Button b=new Button(this);b.setText(name);b.setAllCaps(false);b.setOnClickListener(l);return b;}
    private Spinner spinner(String... items){Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,items);s.setAdapter(a);root.addView(s,new LinearLayout.LayoutParams(-1,dp(48)));return s;}
    @Override public void onCreate(Bundle state){super.onCreate(state);Lang.init(this);
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(20),dp(28),dp(20),dp(30));scroll.addView(root);setContentView(scroll);
        if(Build.VERSION.SDK_INT>=35) scroll.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(i.left,i.top,i.right,i.bottom);return insets;});
        TextView title=text("Anki Audio Player",30,INK);title.setTypeface(null,1);root.addView(title);root.addView(button("Language / 言語 / Sprache / 语言",v->new AlertDialog.Builder(this).setTitle("Language").setSingleChoiceItems(new String[]{"English","日本語","Deutsch","中文"},Lang.index,(d,n)->{saveSettings();Lang.select(this,n);d.dismiss();recreate();}).setNegativeButton(Lang.tr("取消"),null).show()));root.addView(text(Lang.tr("本地牌组 · 正面→背面 · 锁屏循环"),15,MUTED));
        heading(Lang.tr("1  连接 AnkiDroid"));refresh=button(Lang.tr("读取 / 刷新牌组"),v->connect());root.addView(refresh);status=text(Lang.tr("请先连接 AnkiDroid"),14,MUTED);root.addView(status);
        heading(Lang.tr("2  授权音频文件夹"));pickFolder=button(Lang.tr("选择 AnkiDroid 或 collection.media 文件夹"),v->chooseFolder());root.addView(pickFolder);root.addView(text(Lang.tr("文件很多时，直接选择上一级 AnkiDroid 文件夹，不必进入 collection.media。"),13,MUTED));folder=text(Lang.tr("尚未授权"),14,MUTED);root.addView(folder);
        String saved=getPreferences(0).getString("media",null);if(saved!=null){tree=Uri.parse(saved);folder.setText(tree.getLastPathSegment());}
        heading(Lang.tr("3  选择牌组与随机权重"));pickDecks=button(Lang.tr("搜索 / 选择牌组"),v->openDecks());root.addView(pickDecks);selectedSummary=text("",14,MUTED);root.addView(selectedSummary);
        heading(Lang.tr("4  播放设置"));filter=spinner(Lang.tr("全部未暂停卡片"),Lang.tr("仅到期卡片"),Lang.tr("非新卡片（含学习中）"));order=spinner(Lang.tr("按权重随机循环"),Lang.tr("按卡片创建顺序循环"),Lang.tr("按 Anki 当前复习队列顺序"));root.addView(text(Lang.tr("复习队列模式只播放 Anki 当前排出的卡片（每牌组最多 1000 张），受每日限额及复习设置影响。多牌组依次播放。"),13,MUTED));repeats=spinner(Lang.tr("整张卡播放 1 次"),Lang.tr("整张卡播放 2 次"),Lang.tr("整张卡播放 3 次"),Lang.tr("整张卡播放 5 次"));gap=spinner(Lang.tr("间隔 0 秒"),Lang.tr("间隔 1 秒"),Lang.tr("间隔 2 秒"),Lang.tr("间隔 3 秒"),Lang.tr("间隔 5 秒"));
        start=button(Lang.tr("生成播放队列并开始"),v->prepare());root.addView(start);root.addView(button(Lang.tr("Refresh card cache"),v->{new AlertDialog.Builder(this).setMessage(Lang.tr("Refresh saved card audio instructions? Start playback again afterward.")).setPositiveButton(Lang.tr("完成"),(d,w)->{stopService(new Intent(this,PlaybackService.class));getSharedPreferences("cache",0).edit().putString("epoch",UUID.randomUUID().toString()).apply();status.setText(Lang.tr("Card cache refreshed"));}).setNegativeButton(Lang.tr("取消"),null).show();}));heading(Lang.tr("正在播放"));now=text(PlaybackService.status,15,INK);root.addView(now);
        LinearLayout controls=new LinearLayout(this);controls.addView(button(Lang.tr("上一张"),v->command("prev")),new LinearLayout.LayoutParams(0,-2,1));controls.addView(button(Lang.tr("播放 / 暂停"),v->command("toggle")),new LinearLayout.LayoutParams(0,-2,1));controls.addView(button(Lang.tr("下一张"),v->command("next")),new LinearLayout.LayoutParams(0,-2,1));root.addView(controls);root.addView(button(Lang.tr("停止播放"),v->stopService(new Intent(this,PlaybackService.class))));
        root.addView(text(Lang.tr("完全离线。只查询 AnkiDroid，不修改卡片、复习记录或 FSRS。每次开始会重新读取所选牌组。"),13,MUTED));
        restoreSettings();
        if(checkSelfPermission(AnkiReader.PERMISSION)==PackageManager.PERMISSION_GRANTED) status.setText(Lang.tr("已授权；需要时再读取牌组"));
    }
    @Override protected void onResume(){super.onResume();resumed=true;handler.post(ticker);}
    @Override protected void onPause(){resumed=false;saveSettings();handler.removeCallbacks(ticker);super.onPause();}
    @Override protected void onDestroy(){worker.shutdownNow();folderWorker.shutdownNow();handler.removeCallbacks(ticker);super.onDestroy();}
    private void connect(){if(getPackageManager().resolveContentProvider("com.ichi2.anki.flashcards",0)==null){status.setText(Lang.tr("找不到标准版 AnkiDroid，请先安装并打开它。"));return;}if(checkSelfPermission(AnkiReader.PERMISSION)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{AnkiReader.PERMISSION},10);return;}loadDecks(true);}
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){super.onRequestPermissionsResult(request,permissions,grants);if(request==10){if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)loadDecks(true);else status.setText(Lang.tr("未获得 AnkiDroid 数据权限，请在应用权限设置中授权。"));}}
    private void restoreSettings(){
        SharedPreferences prefs=getPreferences(0);
        try{JSONArray a=new JSONArray(prefs.getString("selectedDecks","[]"));for(int i=0;i<a.length();i++){JSONObject d=a.getJSONObject(i);selected.put(d.getString("name"),Math.max(1,Math.min(1000,d.getInt("weight"))));}}catch(JSONException ignored){}
        filter.setSelection(Math.min(2,Math.max(0,prefs.getInt("filter",0))));
        order.setSelection(Math.min(2,Math.max(0,prefs.getInt("order",0))));
        repeats.setSelection(Math.min(3,Math.max(0,prefs.getInt("repeats",0))));
        gap.setSelection(Math.min(4,Math.max(0,prefs.getInt("gap",0))));
        restoring=false;summary();
        AdapterView.OnItemSelectedListener listener=new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int pos,long id){saveSettings();}public void onNothingSelected(AdapterView<?> p){}};
        for(Spinner s:new Spinner[]{filter,order,repeats,gap})s.setOnItemSelectedListener(listener);
    }
    private void saveSettings(){
        if(restoring||filter==null)return;
        JSONArray a=new JSONArray();for(Map.Entry<String,Integer> e:selected.entrySet())try{a.put(new JSONObject().put("name",e.getKey()).put("weight",e.getValue()));}catch(JSONException ignored){}
        getPreferences(0).edit().putString("selectedDecks",a.toString()).putInt("filter",filter.getSelectedItemPosition()).putInt("order",order.getSelectedItemPosition()).putInt("repeats",repeats.getSelectedItemPosition()).putInt("gap",gap.getSelectedItemPosition()).apply();
    }
    private void summary(){
        StringBuilder b=new StringBuilder(Lang.tr("已选 ")+selected.size()+Lang.tr(" 个牌组"));int n=0;
        for(Map.Entry<String,Integer> e:selected.entrySet()){if(n++==8){b.append("\n…");break;}b.append("\n").append(e.getKey()).append(" · ").append(e.getValue());}
        selectedSummary.setText(b.toString());
    }
    private void openDecks(){
        if(available.isEmpty()){connect();return;}showDeckDialog();
    }
    private void loadDecks(boolean show){
        if(loadingDecks)return;loadingDecks=true;refresh.setEnabled(false);pickDecks.setEnabled(false);status.setText(Lang.tr("正在后台读取牌组名称…"));
        folderWorker.submit(()->{try{List<AnkiReader.Deck> list=AnkiReader.decks(getContentResolver());runOnUiThread(()->{
            if(isDestroyed())return;available=list;loadingDecks=false;refresh.setEnabled(true);pickDecks.setEnabled(true);status.setText(Lang.tr("已读取 ")+list.size()+Lang.tr(" 个牌组名称"));
            if(show&&resumed)showDeckDialog();
        });}catch(Exception e){runOnUiThread(()->{if(isDestroyed())return;loadingDecks=false;refresh.setEnabled(true);pickDecks.setEnabled(true);status.setText(Lang.tr("读取失败：")+e.getMessage());});}});
    }
    private void showDeckDialog(){
        LinearLayout pane=new LinearLayout(this);pane.setOrientation(1);pane.setPadding(dp(16),dp(6),dp(16),0);
        EditText search=new EditText(this);search.setSingleLine(true);search.setHint(Lang.tr("搜索牌组名称"));pane.addView(search);
        CheckBox chosen=new CheckBox(this);chosen.setText(Lang.tr("仅显示已选牌组"));chosen.setChecked(!selected.isEmpty());pane.addView(chosen);
        TextView count=text("",13,MUTED);pane.addView(count);
        ListView list=new ListView(this);pane.addView(list,new LinearLayout.LayoutParams(-1,dp(300)));
        List<String> names=new ArrayList<>(),labels=new ArrayList<>();
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,labels);list.setAdapter(adapter);
        Runnable update=()->{names.clear();labels.clear();String q=search.getText().toString().toLowerCase(Locale.ROOT).trim();int total=0;
            Iterable<String> source;
            if(chosen.isChecked())source=new ArrayList<>(selected.keySet());else{ArrayList<String> all=new ArrayList<>();for(AnkiReader.Deck d:available)all.add(d.name);source=all;}
            for(String name:source){if(!name.toLowerCase(Locale.ROOT).contains(q))continue;total++;if(names.size()>=50)continue;names.add(name);labels.add((selected.containsKey(name)?"✓ "+selected.get(name)+" · ":"＋ ")+name);}
            adapter.notifyDataSetChanged();count.setText(Lang.tr("显示 ")+names.size()+" / "+total+Lang.tr(" 个匹配结果")+(total>50?Lang.tr("，输入关键词缩小范围"):""));
        };
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int b,int c){if(chosen.isChecked()&&s.length()>0)chosen.setChecked(false);update.run();}public void afterTextChanged(Editable e){}});
        chosen.setOnCheckedChangeListener((b,c)->update.run());
        list.setOnItemClickListener((parent,v,pos,id)->{
            String name=names.get(pos);EditText weight=new EditText(this);weight.setInputType(2);weight.setText(String.valueOf(selected.getOrDefault(name,100)));weight.setSelectAllOnFocus(true);
            AlertDialog d=new AlertDialog.Builder(this).setTitle(name).setMessage(Lang.tr("随机播放权重（1–1000）")).setView(weight).setPositiveButton(Lang.tr("保存"),null).setNeutralButton(Lang.tr("移除"),(dlg,w)->{selected.remove(name);saveSettings();summary();update.run();}).setNegativeButton(Lang.tr("取消"),null).create();
            d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{try{int w=Integer.parseInt(weight.getText().toString());if(w<1||w>1000)throw new NumberFormatException();selected.put(name,w);saveSettings();summary();update.run();d.dismiss();}catch(NumberFormatException e){weight.setError(Lang.tr("请输入 1–1000"));}}));d.show();
        });
        update.run();new AlertDialog.Builder(this).setTitle(Lang.tr("选择牌组")).setView(pane).setPositiveButton(Lang.tr("完成"),null).show();
    }
    private void chooseFolder(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        i.putExtra(DocumentsContract.EXTRA_INITIAL_URI,DocumentsContract.buildDocumentUri("com.android.externalstorage.documents","primary:"));
        startActivityForResult(i,20);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==20&&result==RESULT_OK&&data!=null&&data.getData()!=null){
            Uri u=data.getData();int flags=data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION;
            folder.setText(Lang.tr("正在后台保存文件夹授权…"));pickFolder.setEnabled(false);start.setEnabled(false);
            folderWorker.submit(()->{try{
                getContentResolver().takePersistableUriPermission(u,flags);
                // Validate only the chosen folder or its immediate media child, not all files.
                String mediaId=AnkiReader.mediaRoot(getContentResolver(),u);
                getPreferences(0).edit().putString("media",u.toString()).apply();
                runOnUiThread(()->{if(isDestroyed())return;tree=u;folder.setText(Lang.tr("已授权：")+mediaId);pickFolder.setEnabled(true);start.setEnabled(true);});
            }catch(Exception e){runOnUiThread(()->{if(isDestroyed())return;folder.setText(Lang.tr("授权失败：")+e.getMessage());pickFolder.setEnabled(true);start.setEnabled(true);});}});
        }
    }
    private void prepare(){saveSettings();List<String> decks=new ArrayList<>(selected.keySet());List<Integer> weights=new ArrayList<>(selected.values());
        if(decks.isEmpty()){status.setText(Lang.tr("请至少选择一个牌组"));return;}for(String a:decks)for(String b:decks)if(!a.equals(b)&&b.startsWith(a+"::")){status.setText(Lang.tr("请勿同时选择父牌组和子牌组"));return;}
        final Uri media=tree;final int f=filter.getSelectedItemPosition(),rep=new int[]{1,2,3,5}[repeats.getSelectedItemPosition()],delay=new int[]{0,1,2,3,5}[gap.getSelectedItemPosition()];final boolean random=order.getSelectedItemPosition()==0,scheduled=order.getSelectedItemPosition()==2;
        start.setEnabled(false);pickFolder.setEnabled(false);status.setText(Lang.tr("正在索引卡片 ID（播放时读取音频）…"));
        worker.submit(()->{try{JSONObject queue=AnkiReader.playlist(getContentResolver(),media,decks,weights,f,random,scheduled,rep,delay);int n=queue.getJSONArray("tracks").length();if(n==0)throw new IllegalStateException(scheduled?Lang.tr("当前复习队列没有符合筛选的可播放卡片；可改用全部非新卡片＋随机模式。"):Lang.tr("没有符合条件的卡片：")+queue.getInt("missing"));
            File temp=new File(getFilesDir(),"queue.tmp"),dest=new File(getFilesDir(),"queue.json");try(FileOutputStream s=new FileOutputStream(temp)){s.write(queue.toString().getBytes(StandardCharsets.UTF_8));}if(!temp.renameTo(dest))throw new IOException(Lang.tr("无法保存队列"));
            runOnUiThread(()->{if(isDestroyed())return;start.setEnabled(true);pickFolder.setEnabled(true);status.setText(Lang.tr("已索引卡片 ")+n+Lang.tr(" / 扫描 ")+queue.optInt("notes")+(queue.optBoolean("mediaLazy")?Lang.tr("；播放时读取音频或 TTS"):Lang.tr("；缺失音频引用 ")+queue.optInt("missing")));if(!resumed){status.append(Lang.tr("。请回到界面后重新按开始。"));return;}startForegroundService(new Intent(this,PlaybackService.class).setAction("load"));if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},30);});
        }catch(Exception e){runOnUiThread(()->{start.setEnabled(true);pickFolder.setEnabled(true);status.setText(Lang.tr("无法生成队列：")+e.getMessage());});}});
    }
    private void command(String action){if(PlaybackService.running)startService(new Intent(this,PlaybackService.class).setAction(action));else now.setText(Lang.tr("请先生成播放队列"));}
}
