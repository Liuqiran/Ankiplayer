package io.local.ankiaudio;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class MainActivity extends Activity {
    private static final int INK=0xff17332e, MUTED=0xff4b625d;
    private LinearLayout root, deckRows; private TextView status, folder, now; private Button start, refresh;
    private Spinner filter, order, repeats, gap; private Uri tree;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final List<CheckBox> checks=new ArrayList<>(); private final List<EditText> weightInputs=new ArrayList<>();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable ticker=new Runnable(){public void run(){now.setText(PlaybackService.status);handler.postDelayed(this,1000);}};
    private int dp(int v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
    private TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(5),0,dp(5));return t;}
    private void heading(String s){TextView t=text(s,18,INK);t.setTypeface(null,1);root.addView(t);}
    private Button button(String name,View.OnClickListener l){Button b=new Button(this);b.setText(name);b.setAllCaps(false);b.setOnClickListener(l);return b;}
    private Spinner spinner(String... items){Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,items);s.setAdapter(a);root.addView(s,new LinearLayout.LayoutParams(-1,dp(48)));return s;}
    @Override public void onCreate(Bundle state){super.onCreate(state);
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(20),dp(28),dp(20),dp(30));scroll.addView(root);setContentView(scroll);
        if(Build.VERSION.SDK_INT>=35) scroll.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(i.left,i.top,i.right,i.bottom);return insets;});
        TextView title=text("Anki Audio Player",30,INK);title.setTypeface(null,1);root.addView(title);root.addView(text("本地牌组 · 正面→背面 · 锁屏循环",15,MUTED));
        heading("1  连接 AnkiDroid");refresh=button("读取 / 刷新牌组",v->connect());root.addView(refresh);status=text("请先连接 AnkiDroid",14,MUTED);root.addView(status);
        heading("2  授权音频文件夹");root.addView(button("选择 collection.media 文件夹",v->chooseFolder()));folder=text("尚未授权",14,MUTED);root.addView(folder);
        String saved=getPreferences(0).getString("media",null);if(saved!=null){tree=Uri.parse(saved);folder.setText(tree.getLastPathSegment());}
        heading("3  选择牌组与随机权重");root.addView(text("可多选，权重只影响随机模式，例如 70 / 20 / 10。父牌组包括子牌组，请不要重复选择。",14,MUTED));deckRows=new LinearLayout(this);deckRows.setOrientation(1);root.addView(deckRows);
        heading("4  播放设置");filter=spinner("全部未暂停卡片","仅到期卡片","非新卡片（含学习中）");order=spinner("按权重随机循环","按卡片创建顺序循环");repeats=spinner("整张卡播放 1 次","整张卡播放 2 次","整张卡播放 3 次","整张卡播放 5 次");gap=spinner("间隔 0 秒","间隔 1 秒","间隔 2 秒","间隔 3 秒","间隔 5 秒");
        start=button("生成播放队列并开始",v->prepare());root.addView(start);heading("正在播放");now=text(PlaybackService.status,15,INK);root.addView(now);
        LinearLayout controls=new LinearLayout(this);controls.addView(button("上一张",v->command("prev")),new LinearLayout.LayoutParams(0,-2,1));controls.addView(button("播放 / 暂停",v->command("toggle")),new LinearLayout.LayoutParams(0,-2,1));controls.addView(button("下一张",v->command("next")),new LinearLayout.LayoutParams(0,-2,1));root.addView(controls);root.addView(button("停止播放",v->stopService(new Intent(this,PlaybackService.class))));
        root.addView(text("完全离线。只查询 AnkiDroid，不修改卡片、复习记录或 FSRS。每次开始会重新读取所选牌组。",13,MUTED));
        if(checkSelfPermission(AnkiReader.PERMISSION)==PackageManager.PERMISSION_GRANTED) loadDecks();
    }
    @Override protected void onResume(){super.onResume();handler.post(ticker);}
    @Override protected void onPause(){handler.removeCallbacks(ticker);super.onPause();}
    @Override protected void onDestroy(){worker.shutdownNow();handler.removeCallbacks(ticker);super.onDestroy();}
    private void connect(){if(getPackageManager().resolveContentProvider("com.ichi2.anki.flashcards",0)==null){status.setText("找不到标准版 AnkiDroid，请先安装并打开它。");return;}if(checkSelfPermission(AnkiReader.PERMISSION)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{AnkiReader.PERMISSION},10);return;}loadDecks();}
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){super.onRequestPermissionsResult(request,permissions,grants);if(request==10){if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)loadDecks();else status.setText("未获得 AnkiDroid 数据权限，请在应用权限设置中授权。");}}
    private void loadDecks(){refresh.setEnabled(false);status.setText("正在读取牌组…");worker.submit(()->{try{List<AnkiReader.Deck> list=AnkiReader.decks(getContentResolver());runOnUiThread(()->{if(isDestroyed())return;checks.clear();weightInputs.clear();deckRows.removeAllViews();for(AnkiReader.Deck d:list){LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);CheckBox c=new CheckBox(this);c.setText(d.name);c.setTextColor(INK);row.addView(c,new LinearLayout.LayoutParams(0,-2,1));EditText w=new EditText(this);w.setInputType(2);w.setText("100");w.setSingleLine(true);w.setContentDescription("权重 "+d.name);row.addView(w,new LinearLayout.LayoutParams(dp(72),-2));deckRows.addView(row);checks.add(c);weightInputs.add(w);}status.setText("已读取 "+list.size()+" 个牌组");refresh.setEnabled(true);});}catch(Exception e){runOnUiThread(()->{status.setText("读取失败："+e.getMessage());refresh.setEnabled(true);});}});}
    private void chooseFolder(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,20);}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==20&&result==RESULT_OK&&data!=null&&data.getData()!=null){try{Uri u=data.getData();getContentResolver().takePersistableUriPermission(u,data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION);tree=u;getPreferences(0).edit().putString("media",u.toString()).apply();folder.setText(u.getLastPathSegment());}catch(Exception e){folder.setText("授权失败："+e.getMessage());}}}
    private void prepare(){if(tree==null){status.setText("请先授权 collection.media 文件夹。");return;}List<String> decks=new ArrayList<>();List<Integer> weights=new ArrayList<>();for(int i=0;i<checks.size();i++)if(checks.get(i).isChecked()){decks.add(checks.get(i).getText().toString());try{int w=Integer.parseInt(weightInputs.get(i).getText().toString());if(w<1||w>1000)throw new NumberFormatException();weights.add(w);}catch(NumberFormatException e){status.setText("权重须为 1–1000 的整数");return;}}
        if(decks.isEmpty()){status.setText("请至少选择一个牌组");return;}for(String a:decks)for(String b:decks)if(!a.equals(b)&&b.startsWith(a+"::")){status.setText("请勿同时选择父牌组和子牌组");return;}
        final Uri media=tree;final int f=filter.getSelectedItemPosition(),rep=new int[]{1,2,3,5}[repeats.getSelectedItemPosition()],delay=new int[]{0,1,2,3,5}[gap.getSelectedItemPosition()];final boolean random=order.getSelectedItemPosition()==0;
        start.setEnabled(false);status.setText("正在读取卡片正反面与匹配音频文件…");
        worker.submit(()->{try{JSONObject queue=AnkiReader.playlist(getContentResolver(),media,decks,weights,f,random,rep,delay);int n=queue.getJSONArray("tracks").length();if(n==0)throw new IllegalStateException("没有匹配到可播放音频；缺失引用："+queue.getInt("missing"));
            File temp=new File(getFilesDir(),"queue.tmp"),dest=new File(getFilesDir(),"queue.json");try(FileOutputStream s=new FileOutputStream(temp)){s.write(queue.toString().getBytes(StandardCharsets.UTF_8));}if(!temp.renameTo(dest))throw new IOException("无法保存队列");
            runOnUiThread(()->{if(isDestroyed())return;start.setEnabled(true);status.setText("可播卡片 "+n+" / 扫描 "+queue.optInt("notes")+"；缺失音频引用 "+queue.optInt("missing"));if(!hasWindowFocus()){status.append("。请回到界面后重新按开始。");return;}startForegroundService(new Intent(this,PlaybackService.class).setAction("load"));if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},30);});
        }catch(Exception e){runOnUiThread(()->{start.setEnabled(true);status.setText("无法生成队列："+e.getMessage());});}});
    }
    private void command(String action){if(PlaybackService.running)startService(new Intent(this,PlaybackService.class).setAction(action));else now.setText("请先生成播放队列");}
}
