package com.tv.simplelive;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.text.InputType;
import org.videolan.libvlc.LibVLC;
import org.videolan.libvlc.Media;
import org.videolan.libvlc.MediaPlayer;
import org.videolan.libvlc.interfaces.IVLCVout;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private UpdatePrompt updatePrompt;
    private static final String PUBLIC_LIST = "https://iptv-org.github.io/iptv/countries/cn.m3u";
    private static final String DEMO = "https://storage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4";
    private static final int FILE_PICKER = 101;
    private static final int BUNDLE_REVISION = 8;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService playerWorker = Executors.newSingleThreadExecutor();
    private int closingPlayers;
    private boolean pendingPlay, destroyed, exiting;
    private final PlaybackRecovery recovery=new PlaybackRecovery();
    private RouteFailover routePlan;
    private final Map<String,Long> routeCooldowns=new HashMap<String,Long>();
    private final Map<String,LinkedHashMap<String,Playlist.Channel>> playbackCandidates=new HashMap<String,LinkedHashMap<String,Playlist.Channel>>();
    private Playlist.Channel playingChannel;
    private String playingSource="";
    private PlaybackEvidence playbackEvidence=new PlaybackEvidence();
    private boolean playbackMediaData,rememberedPlayback,stablePlayback;
    private Runnable reconnect;
    private final Runnable playbackWatch=new Runnable(){public void run(){
        if(!foreground||destroyed)return;
        if(player!=null&&reconnect==null){
            collectPlaybackStats();long now=SystemClock.elapsedRealtime();
            if(!rememberedPlayback&&playbackEvidence.successful(now))rememberPlayback();
            if(!stablePlayback&&playbackEvidence.stable(now)){stablePlayback=true;if(routePlan!=null)routePlan.stable();}
            if(seenVideo&&playbackEvidence.progressed()){
                String reason=recovery.stalled(now);if(reason!=null)scheduleReconnect(reason);
            }
        }
        handler.postDelayed(this,2000);
    }};
    private SourceInspector inspector;
    private volatile int inspectionGeneration;
    private volatile boolean inspectionForeground;
    private boolean inspectionManual;
    private String inspectionSummary = "尚未巡检";
    private final HashMap<String,SourceInspector.Health> channelHealth = new HashMap<String,SourceInspector.Health>();
    private final ArrayList<Playlist.Channel> channels = new ArrayList<Playlist.Channel>();
    private LibVLC vlc;
    private MediaPlayer player;
    private SurfaceView surface;
    private View videoCover;
    private FrameLayout root;
    private LinearLayout panel;
    private TextView status, heading, hint, playbackError, inspectionStatus;
    private ListView list;
    private Button homeButton;
    private boolean drawerOpen=true, categoriesInitialized;
    private final ArrayList<Button> toolbarButtons=new ArrayList<Button>();
    private String expandedCategory, progressSource;
    private ChannelDrawer drawer;
    private final ArrayList<ChannelDrawer.Row> drawerRows=new ArrayList<ChannelDrawer.Row>();
    private final HashSet<String> quickInspectionKeys=new HashSet<String>();
    private final HashSet<String> completedInspectionKeys=new HashSet<String>();
    private ArrayAdapter<String> adapter;
    private final ArrayList<String> names = new ArrayList<String>();
    private android.content.SharedPreferences prefs;
    private int mode, index = -1, playGeneration, loadGeneration;
    private boolean foreground, softwareRetry, seenVideo;
    private String source = "", currentDecode = "", state = "等待选台";
    private static final String[] MODES = {"自动：硬解优先，解码异常尝试软解", "仅硬解", "仅软解"};
    private final Runnable hideHint = new Runnable() {
        public void run() { if (panel.getVisibility() != View.VISIBLE) hint.setVisibility(View.GONE); }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        mode = Math.max(0, Math.min(2, prefs.getInt("mode", 0)));
        source = prefs.getString("source", "");
        buildUi();
        loadInspectionHealth();
        try {
            ArrayList<String> options = new ArrayList<String>();
            options.add("--network-caching=1800");
            options.add("--no-video-title-show");
            options.add("--aout=opensles_android");
            VideoOutputPolicy.configure(options);
            vlc = new LibVLC(this, options);
        } catch (Throwable error) {
            setState("解码库初始化失败：" + error.getClass().getSimpleName());
            return;
        }
        // Updating our public list must not overwrite a user's custom network/local list.
        boolean refreshBundled = PUBLIC_LIST.equals(source)
            && prefs.getInt("bundleRevision", 0) < BUNDLE_REVISION;
        if (!refreshBundled) loadCache();
        if (channels.isEmpty()) {
            try (InputStream input = getAssets().open("public-cn.m3u")) {
                byte[] bundled = Playlist.read(input);
                channels.addAll(Playlist.parse(bundled, PUBLIC_LIST));
                source = PUBLIC_LIST;
                prefs.edit().putString("source", source).putInt("bundleRevision", BUNDLE_REVISION).remove("lastIndex").apply();
                try (FileOutputStream output = openFileOutput("playlist.m3u", MODE_PRIVATE)) { output.write(bundled); }
                catch (IOException cacheError) { android.util.Log.w("SimpleLiveTV", "Could not cache bundled list", cacheError); }
                updateList(); setState("已载入电脑筛选后的公开列表，按确定选台；源站可能变化");
            } catch (Exception error) {
                channels.add(new Playlist.Channel("演示片 · Big Buck Bunny（非直播）", DEMO, "测试"));
                updateList(); setState("选择演示片测试，或在设置中导入公开直播列表");
            }
        } else setState("已读取上次列表，按确定键选台");
        rebuildPlaybackCandidates();
    }
    private int dp(float value) { return (int)(value * getResources().getDisplayMetrics().density + .5f); }
    private TextView label(String text, int size, int color) {
        TextView v = new TextView(this); v.setText(text); v.setTextSize(size); v.setTextColor(color); return v;
    }
    private void buildUi() {
        root = new FrameLayout(this); root.setBackgroundColor(Color.BLACK); setContentView(root);
        surface = new SurfaceView(this);
        root.addView(surface, new FrameLayout.LayoutParams(-1, -1));
        videoCover = new View(this); videoCover.setBackgroundColor(Color.BLACK);
        root.addView(videoCover, new FrameLayout.LayoutParams(-1, -1));
        playbackError = label("", 24, Color.WHITE);
        playbackError.setGravity(Gravity.CENTER);
        playbackError.setPadding(dp(40), dp(32), dp(40), dp(32));
        playbackError.setFocusable(false); playbackError.setClickable(false);
        playbackError.setVisibility(View.GONE);
        root.addView(playbackError, new FrameLayout.LayoutParams(-1, -1));
        surface.setFocusable(false);
        surface.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (player != null) player.getVLCVout().setWindowSize(r - l, b - t);
            }
        });
        hint = label("千秋电视", 20, Color.WHITE); hint.setPadding(dp(20), dp(12), dp(20), dp(12));
        hint.setMaxWidth(dp(600)); hint.setMaxLines(3); hint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        hint.setBackgroundColor(0xDD10202A);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
        hp.setMargins(dp(16), dp(18), dp(18), 0); root.addView(hint, hp);
        panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(18), dp(20), dp(12)); panel.setBackgroundColor(0xF513222D);
        int width = Math.min(dp(430), getResources().getDisplayMetrics().widthPixels * 2 / 3);
        root.addView(panel, new FrameLayout.LayoutParams(width, -1, Gravity.LEFT));
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        heading = label("千秋电视", 21, 0xFF81E2CB); heading.setTypeface(null, Typeface.BOLD);
        heading.setSingleLine(true); heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        homeButton=new Button(this);homeButton.setId(View.generateViewId());homeButton.setText("回到桌面");homeButton.setTextSize(16);homeButton.setAllCaps(false);TvButtonStyle.apply(homeButton);
        homeButton.setOnClickListener(new View.OnClickListener(){public void onClick(View v){returnToDesktop();}});
        top.addView(homeButton,new LinearLayout.LayoutParams(dp(120),dp(48)));panel.addView(top,new LinearLayout.LayoutParams(-1,dp(48)));
        TextView guide = label("确定展开 / 选台 · 左键收起分类\n返回开关侧栏 · 分类后为快检频道数", 14, 0xFFAFBFCD);
        guide.setPadding(0, dp(8), 0, dp(12)); panel.addView(guide);
        LinearLayout buttons = new LinearLayout(this);
        addButton(buttons, "设置", new Runnable() { public void run() { showSettings(); } });
        addButton(buttons, "全屏", new Runnable() { public void run() { showPanel(false); } });
        addButton(buttons, "巡检源", new Runnable() { public void run() { startInspection(true); } });
        panel.addView(buttons, new LinearLayout.LayoutParams(-1, dp(48)));
        list = new ListView(this); list.setDividerHeight(dp(1)); list.setChoiceMode(ListView.CHOICE_MODE_SINGLE);android.graphics.drawable.GradientDrawable focus=new android.graphics.drawable.GradientDrawable();focus.setColor(0xFF254857);focus.setStroke(dp(2),0xFF81E2CB);list.setSelector(focus);
        adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, names) {
            @Override public View getView(int position, View convert, android.view.ViewGroup parent) {
                TextView row = (TextView)super.getView(position, convert, parent);
                boolean category=drawerRows.get(position).header();
                row.setTextColor(category?0xFF81E2CB:Color.WHITE); row.setTextSize(category?19:17); row.setMinHeight(dp(52));
                row.setTypeface(null,category?Typeface.BOLD:Typeface.NORMAL);
                row.setPadding(dp(category?12:28), dp(10), dp(10), dp(10)); return row;
            }
        };
        list.setAdapter(adapter); list.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            public void onItemClick(android.widget.AdapterView<?> parent, View view, int position, long id) {
                ChannelDrawer.Row row=drawerRows.get(position);
                if(row.header())toggleCategory(position,false);else{play(row.channel, false); showPanel(false);}
            }
        });
        panel.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        status = label("正在准备播放器…", 14, 0xFFB9CBD9); status.setMaxLines(4);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END); status.setPadding(0, dp(8), 0, 0); panel.addView(status);
        inspectionStatus = label("尚未巡检", 13, 0xFF81E2CB); inspectionStatus.setMaxLines(3);
        inspectionStatus.setPadding(0, dp(6), 0, 0); panel.addView(inspectionStatus);
        list.setId(View.generateViewId());list.setNextFocusDownId(list.getId());
        homeButton.setNextFocusDownId(list.getId());list.setNextFocusUpId(homeButton.getId());
        for(int i=0;i<toolbarButtons.size();i++){
            Button button=toolbarButtons.get(i);button.setNextFocusUpId(homeButton.getId());button.setNextFocusDownId(list.getId());
            button.setNextFocusLeftId(i==0?button.getId():toolbarButtons.get(i-1).getId());
            button.setNextFocusRightId(i+1==toolbarButtons.size()?homeButton.getId():toolbarButtons.get(i+1).getId());
        }
        homeButton.setNextFocusLeftId(toolbarButtons.get(toolbarButtons.size()-1).getId());homeButton.setNextFocusRightId(homeButton.getId());
        list.setOnKeyListener(new View.OnKeyListener(){public boolean onKey(View v,int key,KeyEvent event){
            if(event.getAction()!=KeyEvent.ACTION_DOWN)return false;
            int position=list.getSelectedItemPosition();if(position<0||position>=drawerRows.size())return false;
            ChannelDrawer.Row row=drawerRows.get(position);
            if(key==KeyEvent.KEYCODE_DPAD_LEFT){if(event.getRepeatCount()==0)collapseCategory(position);return true;}
            if(key==KeyEvent.KEYCODE_DPAD_RIGHT){if(event.getRepeatCount()==0&&row.header())toggleCategory(position,true);return true;}
            if(key==KeyEvent.KEYCODE_DPAD_UP&&position==0){homeButton.requestFocus();return true;}
            if(key==KeyEvent.KEYCODE_DPAD_DOWN&&position==drawerRows.size()-1)return true;
            return false;
        }});
        list.requestFocus();
    }
    private void addButton(LinearLayout row, String text, final Runnable action) {
        Button button = new Button(this);button.setId(View.generateViewId());toolbarButtons.add(button); button.setText(text); button.setTextSize(16);TvButtonStyle.apply(button);
        button.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { action.run(); } });
        row.addView(button, new LinearLayout.LayoutParams(0, -1, 1));
    }
    private void updateList() {
        String selectedKey=selectedDrawerKey();int selectedTop=selectedDrawerTop();
        drawer=new ChannelDrawer(channels);
        if(!categoriesInitialized||!source.equals(progressSource)||(expandedCategory!=null&&drawer.find(expandedCategory)==null))expandedCategory=drawer.groups.isEmpty()?null:drawer.groups.get(0).name;
        categoriesInitialized=true;
        if(!source.equals(progressSource)){restoreInspectionProgress(checkpoints());progressSource=source;}
        renderDrawer();
        int selected=findDrawerKey(selectedKey);if(selected>=0)list.setSelectionFromTop(selected,selectedTop);
        heading.setText("千秋电视 / " + channels.size() + " 台");
    }
    private void restoreInspectionProgress(Map<String,SourceInspector.Entry> saved){
        completedInspectionKeys.clear();quickInspectionKeys.clear();long now=System.currentTimeMillis();
        for(Map.Entry<String,SourceInspector.Entry> item:saved.entrySet())if(SourceInspector.fresh(item.getValue().health,now)){completedInspectionKeys.add(item.getKey());quickInspectionKeys.add(item.getKey());}
        for(Map.Entry<String,SourceInspector.Entry> item:checkpoints(checkpointKey()+":quick").entrySet()){SourceInspector.Health h=item.getValue().health;if(SourceInspector.quickFresh(h.quickAt,h.reachable,now))quickInspectionKeys.add(item.getKey());}
    }
    private String selectedDrawerKey(){int p=list.getSelectedItemPosition();return p>=0&&p<drawerRows.size()?drawerRows.get(p).identity:null;}
    private int selectedDrawerTop(){View row=list.getChildAt(list.getSelectedItemPosition()-list.getFirstVisiblePosition());return row==null?0:row.getTop();}
    private int findDrawerKey(String key){if(key!=null)for(int i=0;i<drawerRows.size();i++)if(key.equals(drawerRows.get(i).identity))return i;return -1;}
    private int drawerPosition(int channel){for(int i=0;i<drawerRows.size();i++)if(drawerRows.get(i).channel==channel)return i;return -1;}
    private int selectedChannel(){int p=list.getSelectedItemPosition();return p>=0&&p<drawerRows.size()?drawerRows.get(p).channel:-1;}
    private String drawerLabel(ChannelDrawer.Row row){return row.header()?(row.group.name.equals(expandedCategory)?"▾  ":"▸  ")+row.group.name+"  "+row.group.progress(quickInspectionKeys):channelLabel(row.channel);}
    private void renderDrawer(){
        drawerRows.clear();names.clear();if(drawer!=null)drawerRows.addAll(drawer.rows(expandedCategory));
        for(ChannelDrawer.Row row:drawerRows)names.add(drawerLabel(row));adapter.notifyDataSetChanged();
        int playing=drawerPosition(index);list.clearChoices();if(playing>=0)list.setItemChecked(playing,true);
    }
    private void refreshDrawerLabels(){
        boolean changed=false;for(int i=0;i<drawerRows.size();i++){String value=drawerLabel(drawerRows.get(i));if(!value.equals(names.get(i))){names.set(i,value);changed=true;}}
        if(changed)adapter.notifyDataSetChanged();
    }
    private void toggleCategory(int position,boolean enter){
        if(position<0||position>=drawerRows.size())return;ChannelDrawer.Row row=drawerRows.get(position);if(!row.header())return;
        expandedCategory=row.group.name.equals(expandedCategory)&&!enter?null:row.group.name;
        String key=row.identity;renderDrawer();int header=findDrawerKey(key);list.setSelection(enter&&expandedCategory!=null?header+1:header);
    }
    private void collapseCategory(int position){
        ChannelDrawer.Row row=drawerRows.get(position);String key="group:"+row.group.name;
        if(!row.group.name.equals(expandedCategory))return;expandedCategory=null;renderDrawer();list.setSelection(findDrawerKey(key));
    }
    private void selectPlayingChannel(){
        if(drawer==null||index<0||index>=channels.size())return;
        String group=drawer.categoryAt(index);if(group!=null&&!group.equals(expandedCategory)){expandedCategory=group;renderDrawer();}
        int position=drawerPosition(index);if(position>=0){list.setItemChecked(position,true);list.setSelection(position);}
    }
    private String channelLabel(int position){
        Playlist.Channel c=channels.get(position);SourceInspector.Health h=channelHealth.get(c.url);
        String badge=h==null?"":"  · "+(h.testedAt>0&&!SourceInspector.fresh(h,System.currentTimeMillis())?"到期待复测":h.state);
        if(SourceAliases.rejected(c.url))badge="  · 已屏蔽";
        return (position==index?"▶  ":"")+String.format(java.util.Locale.US,"%02d  %s%s",position+1,c.name,badge);
    }
    private void returnToDesktop(){
        if(exiting)return;exiting=true;foreground=false;inspectionForeground=false;pendingPlay=false;loadGeneration++;
        handler.removeCallbacks(playbackWatch);handler.removeCallbacks(hideHint);cancelReconnect();cancelInspection();disposePlayer();
        Intent home=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try{startActivity(home);}catch(ActivityNotFoundException unavailable){moveTaskToBack(true);}
        finishAndRemoveTask();
    }
    private void showPanel(boolean visible) {
        FrameLayout.LayoutParams layout = (FrameLayout.LayoutParams)panel.getLayoutParams();
        layout.width = index < 0 && player == null ? -1 : Math.min(dp(430), getResources().getDisplayMetrics().widthPixels * 2 / 3);
        panel.setLayoutParams(layout);
        drawerOpen=visible;
        panel.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible) { selectPlayingChannel();list.requestFocus(); }
        else { root.setFocusableInTouchMode(true); root.requestFocus(); }
        showHint();
    }
    private void setState(String text) { state = text; status.setText(text + "\n" + MODES[mode]); showHint(); }
    private void showHint() {
        if (panel.getVisibility() == View.VISIBLE || playbackError.getVisibility() == View.VISIBLE) {
            handler.removeCallbacks(hideHint); hint.setVisibility(View.GONE); return;
        }
        hint.setText((index >= 0 && index < channels.size() ? channels.get(index).name + "\n" : "")
            + state + (currentDecode.isEmpty() ? "" : " · " + currentDecode));
        hint.setVisibility(View.VISIBLE); handler.removeCallbacks(hideHint); handler.postDelayed(hideHint, 6000);
    }
    private void disposePlayer() {
        playGeneration++;
        videoCover.setVisibility(View.VISIBLE);
        final MediaPlayer old = player;
        player = null; // Invalidate first: stale callbacks can never touch a closing player.
        if (old == null) return;
        closingPlayers++;
        PlayerCleanup.run("listener", new Runnable() { public void run() { old.setEventListener(null); } });
        // nativeStop may wait for network input threads. Never wait for it on the UI thread.
        playerWorker.execute(new Runnable() { public void run() {
            PlayerCleanup.run("stop", new Runnable() { public void run() { old.stop(); } });
            handler.post(new Runnable() { public void run() {
                // AWindow requires view detach on the main thread, after stop has completed.
                PlayerCleanup.run("detach", new Runnable() { public void run() { old.getVLCVout().detachViews(); } });
                playerWorker.execute(new Runnable() { public void run() {
                    PlayerCleanup.run("release", new Runnable() { public void run() { old.release(); } });
                    handler.post(new Runnable() { public void run() {
                        closingPlayers--;
                        if (destroyed) releaseVlcWhenIdle(); else startPendingPlayback();
                    } });
                } });
            } });
        } });
    }
    private void releaseVlcWhenIdle() {
        if (!destroyed || closingPlayers != 0) return;
        final LibVLC old = vlc; vlc = null;
        playerWorker.execute(new Runnable() { public void run() {
            if (old != null) PlayerCleanup.run("core-release", new Runnable() { public void run() { old.release(); } });
        } });
        playerWorker.shutdown();
    }
    private void play(int position, boolean retrySoft) {
        playRequest(position,retrySoft,false);
    }
    private void mergePlaybackCandidates(Collection<Playlist.Channel> rows){
        for(Playlist.Channel c:rows){if(SourceAliases.rejected(c.url))continue;String key=SourceInspector.key(SourceAliases.routeName(c.name,c.url));LinkedHashMap<String,Playlist.Channel> routes=playbackCandidates.get(key);
            if(routes==null){routes=new LinkedHashMap<String,Playlist.Channel>();playbackCandidates.put(key,routes);}if(routes.size()<64||routes.containsKey(c.url))routes.put(c.url,c);}
    }
    private void rebuildPlaybackCandidates(){
        playbackCandidates.clear();mergePlaybackCandidates(channels);
        final String scanSource=source,file=candidateFile();final int generation=loadGeneration;
        worker.execute(new Runnable(){public void run(){
            final ArrayList<Playlist.Channel> rows=new ArrayList<Playlist.Channel>();
            if(PUBLIC_LIST.equals(scanSource))try(InputStream in=getAssets().open("public-candidates-v3.m3u")){rows.addAll(Playlist.parse(Playlist.read(in),PUBLIC_LIST));}catch(Exception ignored){}
            try(InputStream in=openFileInput(file)){rows.addAll(Playlist.parse(Playlist.read(in),scanSource));}catch(Exception ignored){}
            handler.post(new Runnable(){public void run(){if(!destroyed&&!exiting&&generation==loadGeneration&&source.equals(scanSource))mergePlaybackCandidates(rows);}});
        }});
    }
    private String playbackMemoryKey(String station){return "playedRoute:v1:"+source+"\n"+station;}
    private RouteFailover.Success playbackSuccess(String station){
        try{org.json.JSONObject j=new org.json.JSONObject(prefs.getString(playbackMemoryKey(station),"{}"));RouteFailover.Success s=new RouteFailover.Success(j.getString("url"),j.optBoolean("soft"),j.getLong("at"));return s.fresh(System.currentTimeMillis())?s:null;}catch(Exception ignored){return null;}
    }
    private int playbackRank(String url){SourceInspector.Health h=channelHealth.get(url);if(h==null)return 2;long now=System.currentTimeMillis();return h.ok&&SourceInspector.fresh(h,now)?0:h.reachable&&SourceInspector.quickFresh(h.quickAt,true,now)?1:2;}
    private List<String> playbackRoutes(Playlist.Channel channel){
        String key=SourceInspector.key(channel.name);LinkedHashMap<String,Playlist.Channel> saved=playbackCandidates.get(key);ArrayList<String> sorted=new ArrayList<String>();
        if(!SourceAliases.rejected(channel.url))sorted.add(channel.url);if(saved!=null)for(String url:saved.keySet())if(!SourceAliases.rejected(url)&&!sorted.contains(url))sorted.add(url);
        Collections.sort(sorted,new Comparator<String>(){public int compare(String a,String b){return Integer.compare(playbackRank(a),playbackRank(b));}});
        RouteFailover.Success preferred=playbackSuccess(key);ArrayList<String> result=new ArrayList<String>();if(preferred!=null)result.add(preferred.url);
        // Spread alternatives across entry hosts before trying duplicate mirrors on one host.
        Set<String> hosts=new HashSet<String>();for(String url:result)hosts.add(routeHost(url));
        for(String url:sorted)if(hosts.add(routeHost(url))&&!result.contains(url))result.add(url);
        for(String url:sorted)if(!result.contains(url))result.add(url);return result;
    }
    private static String routeHost(String url){try{return new java.net.URI(url).getHost();}catch(Exception ignored){return url;}}
    private static String routeLabel(String url){try{java.net.URI u=new java.net.URI(url);return u.getHost()+u.getPath();}catch(Exception ignored){return "invalid route";}}
    private boolean preferredSoftware(String url){if(index<0)return false;RouteFailover.Success success=playbackSuccess(SourceInspector.key(channels.get(index).name));return success!=null&&success.url.equals(url)&&success.software;}
    private void forgetFailedPlayback(String url){if(index<0)return;String key=SourceInspector.key(channels.get(index).name);RouteFailover.Success s=playbackSuccess(key);if(s!=null&&s.url.equals(url))prefs.edit().remove(playbackMemoryKey(key)).apply();}
    private void collectPlaybackStats(){
        if(player==null)return;
        try{org.videolan.libvlc.interfaces.IMedia current=player.getMedia();if(current!=null)try{
            org.videolan.libvlc.interfaces.IMedia.Stats stats=current.getStats();if(stats!=null){playbackMediaData|=stats.demuxReadBytes>4096||stats.decodedVideo>0;playbackEvidence.frames(stats.displayedPictures);recovery.frames(stats.displayedPictures,SystemClock.elapsedRealtime());}
        }finally{current.release();}}catch(RuntimeException ignored){}
    }
    private void rememberPlayback(){
        if(playingChannel==null||!source.equals(playingSource)||SourceAliases.rejected(playingChannel.url))return;
        try{String key=SourceInspector.key(playingChannel.name);org.json.JSONObject j=new org.json.JSONObject().put("url",playingChannel.url).put("soft",mode==2||softwareRetry).put("at",System.currentTimeMillis());
            prefs.edit().putString(playbackMemoryKey(key),j.toString()).apply();rememberedPlayback=true;
            android.util.Log.i("SimpleLiveTV","device route success channel="+key+" route="+routeLabel(playingChannel.url)+" soft="+(mode==2||softwareRetry));
        }catch(Exception ignored){}
    }
    private void playRequest(int position, boolean retrySoft, boolean automatic) {
        if (!foreground || vlc == null || channels.isEmpty()) return;
        cancelReconnect();if(!automatic)recovery.reset();
        if(inspector!=null&&!inspectionManual){cancelInspection();inspectionStatus.setText("播放时暂停自动深测；下次进入续测，或手动巡检");}
        index = (position + channels.size()) % channels.size();
        if(!automatic||routePlan==null){Playlist.Channel selected=channels.get(index);String key=SourceInspector.key(selected.name);List<String> routes=playbackRoutes(selected);routePlan=new RouteFailover(source+"\n"+key,routes,routeCooldowns,SystemClock.elapsedRealtime());
            // An explicit user retry can re-test the selected URL if every candidate is cooling.
            if(routePlan.current()==null&&!SourceAliases.rejected(selected.url)){routeCooldowns.remove(source+"\n"+key+"\n"+selected.url);routePlan=new RouteFailover(source+"\n"+key,Collections.singletonList(selected.url),routeCooldowns,SystemClock.elapsedRealtime());}
        }
        if(routePlan.current()==null){unavailable("同频道没有可尝试的候选线路，请稍后重试");return;}
        disposePlayer();
        playbackError.setVisibility(View.GONE);
        Playlist.Channel selected=channels.get(index);playingChannel=new Playlist.Channel(selected.name,routePlan.current(),selected.group);playingSource=source;channels.set(index,playingChannel);
        prefs.edit().putInt("lastIndex", index).apply();
        softwareRetry = mode==0&&(retrySoft||preferredSoftware(playingChannel.url)); seenVideo = false;
        currentDecode = (mode == 2 || softwareRetry) ? "软解" : (mode == 1 ? "硬解" : "优先硬解");
        android.util.Log.i("SimpleLiveTV", "play mode=" + mode + " softwareRetry=" + softwareRetry + " generation=" + playGeneration+" channel="+SourceInspector.key(playingChannel.name)+" route="+routeLabel(playingChannel.url)+" candidate="+routePlan.number()+"/"+routePlan.size());
        setState(softwareRetry ? "正在尝试软解" : "正在连接线路 "+routePlan.number()+"/"+routePlan.size());
        int playingRow=drawerPosition(index);if(playingRow>=0)list.setItemChecked(playingRow, true);
        pendingPlay = true;
        if (closingPlayers > 0) {
            setState("正在切换频道；仍可按 ↑/↓ 继续选台");
            final int waitingGeneration = playGeneration;
            handler.postDelayed(new Runnable() { public void run() {
                if (waitingGeneration == playGeneration && foreground && pendingPlay && closingPlayers > 0)
                    showUnavailable("上一频道停止较慢，正在等待；仍可继续选台");
            } }, 5000);
        }
        startPendingPlayback();
    }
    private void startPendingPlayback() {
        if (!pendingPlay || closingPlayers != 0 || !foreground || destroyed || vlc == null) return;
        pendingPlay = false;
        String rejected = SourceAliases.rejectionReason(playingChannel.url);
        if (rejected != null) {
            unavailable(rejected);
            return;
        }
        recovery.start(SystemClock.elapsedRealtime());
        playbackEvidence=new PlaybackEvidence();playbackMediaData=false;rememberedPlayback=false;stablePlayback=false;
        handler.removeCallbacks(playbackWatch);handler.postDelayed(playbackWatch,2000);
        playbackError.setVisibility(View.GONE);
        final int generation = playGeneration;
        try {
            player = new MediaPlayer(vlc);
            IVLCVout out = player.getVLCVout(); out.setVideoView(surface);
            out.setWindowSize(surface.getWidth(), surface.getHeight());
            out.attachViews(new IVLCVout.OnNewVideoLayoutListener() {
                public void onNewVideoLayout(IVLCVout vout, int w, int h, int vw, int vh, int sn, int sd) {
                    if (generation != playGeneration || player == null || w == 0 || h == 0) return;
                    if(!seenVideo)recovery.start(SystemClock.elapsedRealtime());seenVideo = true;playbackEvidence.output();
                    videoCover.setVisibility(View.GONE);
                    android.util.Log.i("SimpleLiveTV", "video-layout " + w + "x" + h + " mode=" + mode + " softRetry=" + softwareRetry);
                    // Preserve display aspect ratio, including non-square sample pixels.
                    double ratio = (double)(vw > 0 ? vw : w) / (vh > 0 ? vh : h);
                    if (sn > 0 && sd > 0) ratio *= (double)sn / sd;
                    int rw = root.getWidth(), rh = root.getHeight();
                    int nw = rw, nh = (int)(rw / ratio);
                    if (nh > rh) { nh = rh; nw = (int)(rh * ratio); }
                    surface.setLayoutParams(new FrameLayout.LayoutParams(nw, nh, Gravity.CENTER));
                }
            });
            player.setEventListener(new MediaPlayer.EventListener() {
                public void onEvent(MediaPlayer.Event event) {
                    if (generation != playGeneration || player == null || !foreground) return;
                    switch (event.type) {
                        case MediaPlayer.Event.Opening: setState("正在打开节目"); break;
                        case MediaPlayer.Event.Buffering:
                            if (event.getBuffering() < 100) setState("正在缓冲 " + (int)event.getBuffering() + "%"); break;
                        case MediaPlayer.Event.Playing: setState("正在播放"); break;
                        case MediaPlayer.Event.TimeChanged: long now=SystemClock.elapsedRealtime();recovery.clock(event.getTimeChanged(),now);playbackEvidence.clock(event.getTimeChanged(),now);break;
                        case MediaPlayer.Event.Vout:
                            if (event.getVoutCount() > 0) {
                                if(!seenVideo)recovery.start(SystemClock.elapsedRealtime());seenVideo = true;playbackEvidence.output(); videoCover.setVisibility(View.GONE);
                                android.util.Log.i("SimpleLiveTV", "video-output ready mode=" + mode + " softRetry=" + softwareRetry);
                            }
                            break;
                        case MediaPlayer.Event.EncounteredError: failed(generation); break;
                        case MediaPlayer.Event.EndReached:
                            if (!seenVideo) failed(generation);
                            else if(!PlaybackRecovery.finite(playingChannel.url,"直接播放".equals(playingChannel.name),player.getLength()))scheduleReconnect("直播连接结束");
                            else {handler.removeCallbacks(playbackWatch);setState("播放结束；按 ↑/↓ 换台，按返回回到列表");} break;
                    }
                }
            });
            Media media = new Media(vlc, Uri.parse(playingChannel.url));
            try {
                media.setHWDecoderEnabled(mode != 2 && !softwareRetry, mode == 1);
                media.addOption(":network-caching=1800");
                player.setMedia(media);
            } finally { media.release(); }
            player.play();
            handler.postDelayed(new Runnable() {
                public void run() {
                    noVideo(generation);
                }
            }, 20000);
        } catch (Throwable error) {
            unavailable("播放组件错误：" + error.getClass().getSimpleName());
        }
    }
    private void noVideo(int generation) {
        if (generation != playGeneration || player == null || !foreground || playbackEvidence.progressed()) return;
        collectPlaybackStats();recoverPlayback("20秒未正常出画面",playbackMediaData);
    }
    private void unavailable(String reason) {
        cancelReconnect();
        pendingPlay = false;
        showUnavailable(reason);
        disposePlayer();
    }
    private void showUnavailable(String reason) {
        playbackError.setText((index >= 0 && index < channels.size() ? channels.get(index).name + "\n\n" : "")
            + "该电视台无法播放\n" + reason + "\n\n请继续按 ↑ 或 ↓ 切换电视台\n按返回（Back）回到电视台列表");
        playbackError.setVisibility(View.VISIBLE);
        setState("该电视台无法播放；按 ↑/↓ 换台，按返回回到列表");
        // Keep the current panel visibility and input focus; only the user changes navigation.
    }
    private void failed(final int generation) {
        // Post to the next UI cycle; never tear down a VLC callback in its own stack.
        handler.post(new Runnable() {
            public void run() {
                if (generation != playGeneration || !foreground) return;
                collectPlaybackStats();recoverPlayback(seenVideo?"播放连接中断":"线路连接失败",!seenVideo&&playbackMediaData);
            }
        });
    }
    private void cancelReconnect(){if(reconnect!=null){handler.removeCallbacks(reconnect);reconnect=null;}}
    private void scheduleReconnect(String reason){
        collectPlaybackStats();recoverPlayback(reason,"视频画面停止更新".equals(reason));
    }
    private void recoverPlayback(String reason,boolean decoderEvidence){
        if(!foreground||destroyed||exiting||index<0||reconnect!=null||routePlan==null||playingChannel==null)return;
        final boolean trySoftware=decoderEvidence&&mode==0&&!softwareRetry;
        final RouteFailover plan=routePlan;String failedUrl=playingChannel.url;long delay;
        boolean soft=softwareRetry;String action;
        if(trySoftware){delay=250;soft=true;action="已收到媒体数据，尝试软解";}
        else{
            plan.append(playbackRoutes(playingChannel),SystemClock.elapsedRealtime());
            RouteFailover.Step step=plan.failed(SystemClock.elapsedRealtime(),decoderEvidence);
            if(step==null||step.changed)forgetFailedPlayback(failedUrl);
            if(step==null){unavailable("同频道候选线路已重试完毕，请稍后重试或换台");return;}
            delay=step.delay;if(step.changed)soft=false;
            action=step.changed?"切换同频道备用线路 "+plan.number()+"/"+plan.size():"自动重连当前线路（"+plan.retries()+"/2）";
        }
        final int channel=index;final boolean nextSoft=soft;final String scanSource=source;
        pendingPlay=false;disposePlayer();final int token=playGeneration;
        setState(reason+"，"+action);
        android.util.Log.i("SimpleLiveTV","playback recovery channel="+SourceInspector.key(playingChannel.name)+" route="+routeLabel(failedUrl)+" action="+action+" decoderEvidence="+decoderEvidence);
        reconnect=new Runnable(){public void run(){reconnect=null;if(token==playGeneration&&foreground&&!destroyed&&!exiting&&channel==index&&source.equals(scanSource)&&routePlan==plan)playRequest(channel,nextSoft,true);}};
        handler.postDelayed(reconnect,delay);
    }
    private void loadInspectionHealth() {
        if(prefs.getInt("inspectionSchema",0)!=SourceInspector.SCHEMA){inspectionStatus.setText("将按新标准深测；旧版小样本记录不作优选依据");return;}
        inspectionSummary=prefs.getString("inspectionSummary","尚未巡检");
        inspectionStatus.setText(inspectionSummary);
        try {
            org.json.JSONObject saved=new org.json.JSONObject(prefs.getString("inspectionHealth","{}"));
            Iterator<String> keys=saved.keys();while(keys.hasNext()){
                String url=keys.next();if(SourceAliases.rejected(url))continue;org.json.JSONObject item=saved.getJSONObject(url);SourceInspector.Health h=new SourceInspector.Health();
                h=readHealth(item);channelHealth.put(url,h);
            }
        }catch(Exception ignored) { }
    }
    private void cancelInspection() {
        inspectionGeneration++;
        if(inspector!=null){inspector.cancel();inspector=null;inspectionStatus.setText("巡检已停止；原列表保留");}
    }
    private String checkpointKey(){return "inspectionCheckpoints:v2:"+source;}
    private String candidateFile(){return "inspection-candidates-"+Integer.toHexString(source.hashCode())+".m3u";}
    private String routeDirectory(){return "inspection-routes-v2-"+Integer.toHexString(source.hashCode());}
    private static SourceInspector.Health readHealth(org.json.JSONObject j){
        SourceInspector.Health h=new SourceInspector.Health();h.tested=j.optBoolean("tested",true);h.testedAt=j.optLong("at");h.responseMs=j.optLong("ms");h.bytesPerSecond=j.optLong("bps");h.headroom=j.optDouble("headroom",0);h.samples=j.optInt("samples");h.frames=j.optInt("frames");h.routes=j.optInt("routes");h.state=j.optString("state","未检测");h.quickAt=j.optLong("quickAt");h.reachable=j.optBoolean("reachable");h.ok=j.optInt("schema")==SourceInspector.SCHEMA&&j.optBoolean("ok")&&h.samples>=8&&h.frames>=30&&h.headroom>=SourceInspector.MIN_HEADROOM;return h;
    }
    private static org.json.JSONObject healthJson(SourceInspector.Health h)throws Exception{
        return new org.json.JSONObject().put("schema",SourceInspector.SCHEMA).put("ok",h.ok).put("tested",h.tested).put("reachable",h.reachable).put("quickAt",h.quickAt).put("at",h.testedAt).put("ms",h.responseMs).put("bps",h.bytesPerSecond).put("headroom",h.headroom).put("samples",h.samples).put("frames",h.frames).put("routes",h.routes).put("state",h.state);
    }
    private HashMap<String,SourceInspector.RouteRecord> routeRecords(String directory,int token){
        HashMap<String,SourceInspector.RouteRecord> records=new HashMap<String,SourceInspector.RouteRecord>();File[] files=new File(getFilesDir(),directory).listFiles();if(files==null)return records;
        for(File file:files){if(token!=inspectionGeneration||!inspectionForeground)break;if(!file.getName().endsWith(".bin")||file.length()>65536)continue;try(ObjectInputStream in=new ObjectInputStream(new BufferedInputStream(new FileInputStream(file)))){String id=in.readUTF();Object value=in.readObject();if(value instanceof SourceInspector.RouteRecord){SourceInspector.RouteRecord r=(SourceInspector.RouteRecord)value;if(SourceInspector.fresh(r.startedAt,System.currentTimeMillis()))records.put(id,r);else file.delete();}}catch(Exception ignored){}if(records.size()>=5000)break;}
        return records;
    }
    private void writeRoute(String directory,String id,SourceInspector.RouteRecord record)throws Exception{
        File folder=new File(getFilesDir(),directory);if(!folder.isDirectory()&&!folder.mkdirs())throw new IOException("无法保存检测断点");byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(id.getBytes("UTF-8"));StringBuilder hex=new StringBuilder();for(byte b:digest)hex.append(String.format(java.util.Locale.US,"%02x",b&255));File dest=new File(folder,hex+".bin"),temp=new File(folder,hex+".tmp");
        try(ObjectOutputStream out=new ObjectOutputStream(new BufferedOutputStream(new FileOutputStream(temp)))){out.writeUTF(id);out.writeObject(record);}if(!temp.renameTo(dest)){temp.delete();throw new IOException("断点保存失败");}
    }
    private HashMap<String,SourceInspector.Entry> checkpoints(){return checkpoints(checkpointKey());}
    private HashMap<String,SourceInspector.Entry> checkpoints(String preferenceKey){
        HashMap<String,SourceInspector.Entry> rows=new HashMap<String,SourceInspector.Entry>();
        try{org.json.JSONObject saved=new org.json.JSONObject(prefs.getString(preferenceKey,"{}"));Iterator<String> keys=saved.keys();while(keys.hasNext()){String key=keys.next();org.json.JSONObject j=saved.getJSONObject(key);if(j.optInt("schema")!=SourceInspector.SCHEMA)continue;rows.put(key,new SourceInspector.Entry(new Playlist.Channel(j.getString("name"),j.getString("url"),j.optString("group")),readHealth(j)));}}catch(Exception ignored){}return rows;
    }
    private void showInspectionEntry(final SourceInspector.Entry entry,final int token,final int generation,final String scanSource,final boolean complete){
        handler.post(new Runnable(){public void run(){
            if(exiting||destroyed||token!=inspectionGeneration||generation!=loadGeneration||!inspectionForeground||!source.equals(scanSource))return;
            String key=SourceInspector.key(entry.channel.name);if(complete){completedInspectionKeys.add(key);quickInspectionKeys.add(key);}
            for(int i=0;i<channels.size();i++){Playlist.Channel c=channels.get(i);if(!SourceInspector.key(c.name).equals(key))continue;
                Playlist.Channel updated=new Playlist.Channel(c.name,entry.channel.url,c.group);channels.set(i,updated);channelHealth.put(updated.url,entry.health);
            }
            // Positions and count are unchanged: let ListView preserve its selected row and viewport.
            refreshDrawerLabels();
        }});
    }
    private void showQuickInspectionEntry(final SourceInspector.Entry entry,final int token,final int generation,final String scanSource){
        handler.post(new Runnable(){public void run(){
            if(exiting||destroyed||token!=inspectionGeneration||generation!=loadGeneration||!inspectionForeground||!source.equals(scanSource))return;
            String key=SourceInspector.key(entry.channel.name);quickInspectionKeys.add(key);
            for(int i=0;i<channels.size();i++){Playlist.Channel current=channels.get(i);if(!SourceInspector.key(current.name).equals(key))continue;
                SourceInspector.Health existing=channelHealth.get(current.url);if(existing!=null&&existing.ok&&SourceInspector.fresh(existing,System.currentTimeMillis()))continue;
                Playlist.Channel updated=new Playlist.Channel(current.name,entry.health.reachable?entry.channel.url:current.url,current.group);channels.set(i,updated);channelHealth.put(updated.url,entry.health);
            }refreshDrawerLabels();
        }});
    }
    private void saveQuickInspectionEntry(SourceInspector.Entry entry,String recordKey,int token){
        synchronized(prefs){if(token!=inspectionGeneration||!inspectionForeground)return;try{
            String key=SourceInspector.key(entry.channel.name);org.json.JSONObject saved=new org.json.JSONObject(prefs.getString(recordKey+":quick","{}"));
            saved.put(key,healthJson(entry.health).put("name",entry.channel.name).put("url",entry.channel.url).put("group",entry.channel.group));prefs.edit().putString(recordKey+":quick",saved.toString()).apply();
        }catch(Exception e){android.util.Log.w("SimpleLiveTV","Could not persist quick inspection",e);}}
    }
    private boolean inspectionEntryFresh(SourceInspector.Health h,long now){return SourceInspector.fresh(h,now)||(h.testedAt==0&&SourceInspector.quickFresh(h.quickAt,h.reachable,now));}
    private void saveInspectionEntry(SourceInspector.Entry entry,String recordKey,boolean complete,int token){
        synchronized(prefs){if(token!=inspectionGeneration||!inspectionForeground)return;try{
            String key=SourceInspector.key(entry.channel.name),visibleKey=recordKey+":visible";
            org.json.JSONObject visible=new org.json.JSONObject(prefs.getString(visibleKey,"{}"));
            org.json.JSONObject value=healthJson(entry.health).put("name",entry.channel.name).put("url",entry.channel.url).put("group",entry.channel.group);
            if(complete){org.json.JSONObject records=new org.json.JSONObject(prefs.getString(recordKey,"{}"));records.put(key,value);visible.remove(key);prefs.edit().putString(recordKey,records.toString()).putString(visibleKey,visible.toString()).commit();}
            else{visible.put(key,value);prefs.edit().putString(visibleKey,visible.toString()).apply();}
        }catch(Exception e){android.util.Log.w("SimpleLiveTV","Could not persist visible inspection result",e);}}
    }
    private void startInspection(boolean manual) {
        if(exiting||destroyed||!inspectionForeground||channels.isEmpty())return;
        if(inspector!=null){
            if(manual)TvButtonStyle.show(new AlertDialog.Builder(this).setTitle("直播源巡检中").setMessage(inspectionStatus.getText()+"\n仅在应用前台检测，不打断当前播放。")
                .setPositiveButton("继续巡检",null).setNegativeButton("停止巡检",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int which){cancelInspection();}}));
            return;
        }
        final ArrayList<Playlist.Channel> original=new ArrayList<Playlist.Channel>(channels),cached=new ArrayList<Playlist.Channel>();
        final String scanSource=source;final int listGeneration=loadGeneration,token=++inspectionGeneration;
        if(PUBLIC_LIST.equals(source))try(InputStream in=getAssets().open("public-candidates-v3.m3u")){cached.addAll(Playlist.parse(Playlist.read(in),PUBLIC_LIST));}catch(Exception ignored){}
        try(FileInputStream in=openFileInput(candidateFile())){cached.addAll(Playlist.parse(Playlist.read(in),PUBLIC_LIST));}catch(Exception ignored){}
        final HashMap<String,SourceInspector.Entry> saved=checkpoints();
        restoreInspectionProgress(saved);refreshDrawerLabels();
        final HashMap<String,SourceInspector.Entry> visible=checkpoints(checkpointKey()+":visible");
        for(Map.Entry<String,SourceInspector.Entry> item:visible.entrySet()){SourceInspector.Entry complete=saved.get(item.getKey()),partial=item.getValue();
            if(complete!=null&&!complete.health.ok&&partial.health.ok&&SourceInspector.fresh(partial.health,System.currentTimeMillis())&&partial.health.testedAt>complete.health.testedAt)saved.remove(item.getKey());
        }
        final HashMap<String,SourceInspector.Entry> quickSaved=checkpoints(checkpointKey()+":quick");
        boolean restored=false;int selected=list.getSelectedItemPosition();
        for (int i = 0; i < original.size(); i++) {
            Playlist.Channel c = original.get(i);
            SourceInspector.Entry e = saved.get(SourceInspector.key(c.name));
            SourceInspector.Entry partial=visible.get(SourceInspector.key(c.name));
            if(partial!=null&&SourceInspector.fresh(partial.health,System.currentTimeMillis())&&(e==null||partial.health.testedAt>e.health.testedAt))e=partial;
            if(e==null||!SourceInspector.fresh(e.health,System.currentTimeMillis())){SourceInspector.Entry quick=quickSaved.get(SourceInspector.key(c.name));if(quick!=null&&inspectionEntryFresh(quick.health,System.currentTimeMillis()))e=quick;}
            if (e == null || SourceAliases.rejected(e.channel.url)||!inspectionEntryFresh(e.health,System.currentTimeMillis())) continue;
            // Keep failed measurements for ranking, not as a replacement for a refreshed default URL.
            if(!e.health.ok&&!e.health.reachable){channelHealth.put(e.channel.url,e.health);continue;}
            Playlist.Channel recovered = new Playlist.Channel(c.name, e.channel.url, c.group);
            original.set(i, recovered);
            channels.set(i, recovered);
            channelHealth.put(recovered.url, e.health);
            restored = true;
        }
        if(restored){updateList();int playing=drawerPosition(index);if(playing>=0)list.setItemChecked(playing,true);}
        boolean due=false;long now=System.currentTimeMillis();for(Playlist.Channel c:original){SourceInspector.Entry e=saved.get(SourceInspector.key(c.name));if(e==null||!SourceInspector.fresh(e.health,now)||(e.health.ok&&SourceAliases.rejected(e.channel.url)))due=true;}
        HashSet<String> knownChannels=new HashSet<String>();for(Playlist.Channel c:original)knownChannels.add(SourceInspector.key(c.name));
        for(Playlist.Channel c:cached){if(!knownChannels.contains(SourceInspector.key(c.name)))continue;SourceInspector.Entry e=saved.get(SourceInspector.key(c.name));if(e==null||!SourceInspector.fresh(e.health,now))due=true;}
        final String feedKey="inspectionFeedAt:"+source,recordKey=checkpointKey(),cacheFile=candidateFile();
        boolean refresh=Playlist.isHttp(source)&&!SourceInspector.fresh(prefs.getLong(feedKey,0),now);
        if(!due&&!refresh){inspectionStatus.setText("12小时内已有检测记录，已跳过；下次进入时检查到期项目");return;}
        final String[] feeds=!refresh?new String[0]:PUBLIC_LIST.equals(source)?SourceInspector.PUBLIC_FEEDS:Playlist.isHttp(source)?new String[]{source}:new String[0];
        final HashSet<String> priority=new HashSet<String>();
        for(Playlist.Channel c:original){SourceInspector.Health h=channelHealth.get(c.url);if(h==null||!h.tested)priority.add(SourceInspector.key(c.name));}
        final SourceInspector running=new SourceInspector(priority,saved,Collections.<String,SourceInspector.RouteRecord>emptyMap(),new MediaSampleDecoder(this),player==null?3:1);inspector=running;inspectionManual=manual;
        final String routeDir=routeDirectory();
        final long budget=TimeUnit.HOURS.toMillis(4);
        inspectionStatus.setText("先快检已有线路，再逐步验证质量；列表刷新不阻塞检测");
        if(manual)Toast.makeText(this,"已开始前台巡检，可继续选台",Toast.LENGTH_SHORT).show();
        final java.util.concurrent.atomic.AtomicLong lastProgress=new java.util.concurrent.atomic.AtomicLong();
        final long scanStarted=SystemClock.elapsedRealtime();
        Thread thread=new Thread(new Runnable(){public void run(){
            try{
                running.restoreRoutes(routeRecords(routeDir,token));
                final SourceInspector.Result result=running.inspect(original,cached,feeds,budget,new SourceInspector.Listener(){
                    public void sampled(String id,SourceInspector.RouteRecord record){if(token!=inspectionGeneration||!inspectionForeground)return;try{writeRoute(routeDir,id,record);}catch(Exception e){android.util.Log.w("SimpleLiveTV","Could not persist route checkpoint",e);}}
                    public void updated(SourceInspector.Entry entry){showInspectionEntry(entry,token,listGeneration,scanSource,false);saveInspectionEntry(entry,recordKey,false,token);}
                    public void completed(SourceInspector.Entry entry){showInspectionEntry(entry,token,listGeneration,scanSource,true);saveInspectionEntry(entry,recordKey,true,token);}
                    public void candidates(final List<Playlist.Channel> rows,int refreshed){if(token!=inspectionGeneration||!inspectionForeground)return;try{writePlaylist(cacheFile,rows);if(refreshed>0)prefs.edit().putLong(feedKey,System.currentTimeMillis()).apply();}catch(Exception ignored){}
                        handler.post(new Runnable(){public void run(){if(!destroyed&&!exiting&&token==inspectionGeneration&&listGeneration==loadGeneration&&source.equals(scanSource))mergePlaybackCandidates(rows);}});
                    }
                    public void quick(SourceInspector.Entry entry){showQuickInspectionEntry(entry,token,listGeneration,scanSource);saveQuickInspectionEntry(entry,recordKey,token);}
                    public void progress(int done,int total,int usable){}
                    public void stage(final String phase,final int done,final int total,final int usable){
                        long now=SystemClock.elapsedRealtime(),previous=lastProgress.get();if(done!=total&&now-previous<500)return;lastProgress.set(now);
                        android.util.Log.i("SimpleLiveTV","inspection stage="+phase+" done="+done+"/"+total+" usable="+usable+" elapsedMs="+(now-scanStarted));
                        handler.post(new Runnable(){public void run(){if(token!=inspectionGeneration||destroyed||exiting||listGeneration!=loadGeneration||!source.equals(scanSource))return;
                            if(phase.equals("快检"))inspectionStatus.setText("快检 "+done+"/"+total+" · 可达 "+usable+" 台\n可达不等于流畅，质量标记将在验证后补充");
                            else if(phase.equals("刷新候选列表"))inspectionStatus.setText("已有结果可继续观看 · 正在刷新候选列表");
                            else inspectionStatus.setText("快检已完成 · "+phase+" "+done+"/"+total+" · 合格 "+usable+" 台");
                        }});
                    }
                });
                handler.post(new Runnable(){public void run(){
                    if(destroyed||token!=inspectionGeneration||listGeneration!=loadGeneration||!source.equals(scanSource))return;
                    inspector=null;applyInspection(result);
                }});
            }catch(Exception error){handler.post(new Runnable(){public void run(){if(token==inspectionGeneration&&!destroyed){inspector=null;inspectionStatus.setText("巡检未完成；原列表保留，可手动重试");}}});}
        }},"live-source-inspection");thread.setDaemon(true);thread.start();
    }
    private void writePlaylist(String filename,List<Playlist.Channel> rows)throws Exception {
        File temp=new File(getFilesDir(),filename+".tmp"),dest=new File(getFilesDir(),filename);
        try(FileOutputStream out=new FileOutputStream(temp)){out.write(SourceInspector.playlist(rows));}
        if(!temp.renameTo(dest)){temp.delete();throw new IOException("cache replacement");}
    }
    private void applyInspection(SourceInspector.Result result) {
        // Original channels keep their identity/order and URL if every candidate fails.
        String playingKey=index>=0&&index<channels.size()?SourceInspector.key(channels.get(index).name):null;ArrayList<Playlist.Channel> revised=new ArrayList<Playlist.Channel>();
        channelHealth.clear();org.json.JSONObject health=new org.json.JSONObject();
        for(SourceInspector.Entry entry:result.entries){
            revised.add(entry.channel);channelHealth.put(entry.channel.url,entry.health);
            try{health.put(entry.channel.url,healthJson(entry.health));}catch(Exception ignored){}
        }
        if(!revised.isEmpty()){
            channels.clear();channels.addAll(revised);for(int i=0;i<channels.size();i++){String k=SourceInspector.key(channels.get(i).name);if(k.equals(playingKey))index=i;}updateList();
            int playing=drawerPosition(index);if(playing>=0)list.setItemChecked(playing,true);
        }
        String time=android.text.format.DateFormat.format("MM-dd HH:mm",new java.util.Date()).toString();
        inspectionSummary=time+" 巡检：合格源 "+result.usable+" / 已验证 "+result.checked+" 台"+(result.partial?"，其余待续测":"")+"\n两轮8样本、最差余量≥1.5倍、解码≥30帧；不是长期流畅保证";
        try{writePlaylist("playlist.m3u",channels);writePlaylist(candidateFile(),result.candidates);}
        catch(Exception e){inspectionSummary+="\n本次结果未能保存，下次启动将重新巡检";}
        prefs.edit().putInt("inspectionSchema",SourceInspector.SCHEMA).putString("inspectionSummary",inspectionSummary).putString("inspectionHealth",health.toString()).apply();
        inspectionStatus.setText(inspectionSummary);
        // Do not restart player, alter index, open the panel, or steal focus here.
    }
    private void showSettings() {
        TvButtonStyle.show(new AlertDialog.Builder(this).setTitle("播放器设置")
            .setItems(new String[]{"导入网络 M3U / TXT 列表", "导入本地播放列表", "直接播放 HTTP/HTTPS 视频地址", "解码方式：" + MODES[mode], "恢复随包频道列表", "重新加载当前列表", "播放演示片", "关于与许可证", "立即巡检并更新直播源", "进入时检查12小时到期项："+(prefs.getBoolean("autoInspect",true)?"开启":"关闭"), "版本更新"}, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int which) {
                    switch (which) {
                        case 0: inputUrl(false); break;
                        case 1:
                            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT); intent.setType("*/*"); intent.addCategory(Intent.CATEGORY_OPENABLE);
                            try { startActivityForResult(intent, FILE_PICKER); } catch (ActivityNotFoundException e) { setState("系统没有文件选择器，请使用网络列表"); }
                            break;
                        case 2: inputUrl(true); break;
                        case 3: chooseMode(); break;
                        case 4: loadBundled(); break;
                        case 5: if (Playlist.isHttp(source)) loadNetwork(source); else setState("请先导入网络列表"); break;
                        case 6:
                            cancelInspection();source="";
                            disposePlayer(); channels.clear(); channels.add(new Playlist.Channel("演示片 · Big Buck Bunny（非直播）", DEMO, "测试"));
                            index = -1; updateList(); play(0, false); showPanel(false); break;
                        case 7:
                            TvButtonStyle.show(new AlertDialog.Builder(MainActivity.this).setTitle("千秋电视 1.3.4")
                                .setMessage("学习用途与免责声明：仅用于技术学习和交流，请仅访问有权使用的内容，遵守法律、源站条款及第三方许可；公开地址和检测通过不代表传播授权。不托管视频，不保证长期可用。\n\n面向 Android 5.0+ 的轻量播放器。\n\n解码内核：VideoLAN LibVLC 3.6.5（LGPL 2.1）。\n源码与许可证随 APK 一同提供。\nhttps://code.videolan.org/videolan/libvlcjni\n\n公开候选：iptv-org及六个公开项目，详情见GitHub仓库。已剔除复核确认的停更和错误线路。频道可用性由源站及网络决定。请仅导入你有权访问的播放地址。\n\n软解可能受电视CPU性能限制，不能保证4K流畅。")
                                .setPositiveButton("知道了", null)); break;
                        case 10: startActivity(new Intent(MainActivity.this,UpdateActivity.class));break;
                        case 8: startInspection(true);break;
                        case 9: boolean enabled=!prefs.getBoolean("autoInspect",true);prefs.edit().putBoolean("autoInspect",enabled).apply();if(enabled)startInspection(false);else cancelInspection();break;
                    }
                }
            }).setNegativeButton("返回", null));
    }
    private void chooseMode() {
        TvButtonStyle.show(new AlertDialog.Builder(this).setTitle("解码方式").setSingleChoiceItems(MODES, mode, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                mode = which; prefs.edit().putInt("mode", mode).apply(); d.dismiss();
                if (index >= 0) play(index, false); else setState("已切换解码方式");
            }
        }).setNegativeButton("取消", null));
    }
    private void inputUrl(final boolean direct) {
        final EditText input = new EditText(this); input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://…"); if (!direct) input.setText(source);
        LinearLayout wrap = new LinearLayout(this); wrap.setPadding(dp(20), dp(8), dp(20), dp(8)); wrap.addView(input, new LinearLayout.LayoutParams(-1, -2));
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle(direct ? "直接播放地址" : "网络播放列表")
            .setView(wrap).setPositiveButton("打开", null).setNegativeButton("取消", null).create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            public void onShow(DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        String url = input.getText().toString().trim();
                        if (!Playlist.isHttp(url)) { input.setError("请输入有效HTTP/HTTPS地址"); return; }
                        dialog.dismiss();
                        if (direct) {
                            cancelInspection();source="";
                            disposePlayer(); channels.clear(); channels.add(new Playlist.Channel("直接播放", url, "")); index = -1;
                            updateList(); play(0, false); showPanel(false);
                        } else loadNetwork(url);
                    }
                });
            }
        }); dialog.show();TvButtonStyle.apply(dialog);
    }
    private void loadNetwork(final String address) {
        cancelInspection();
        if (PUBLIC_LIST.equals(address)) { loadBundled(); return; }
        final int generation = ++loadGeneration; setState("正在下载列表…");
        worker.execute(new Runnable() {
            public void run() {
                try { final byte[] bytes = Playlist.download(address); final List<Playlist.Channel> parsed = Playlist.parse(bytes, address);
                    loaded(bytes, parsed, address, generation);
                } catch (final Exception error) { loadError(error, generation); }
            }
        });
    }
    private void loadBundled() {
        cancelInspection();
        final int generation = ++loadGeneration;
        setState("正在读取电脑筛选后的频道列表…");
        worker.execute(new Runnable() {
            public void run() {
                try (InputStream input = getAssets().open("public-cn.m3u")) {
                    byte[] bytes = Playlist.read(input);
                    loaded(bytes, Playlist.parse(bytes, PUBLIC_LIST), PUBLIC_LIST, generation);
                } catch (Exception error) { loadError(error, generation); }
            }
        });
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != FILE_PICKER || result != RESULT_OK || data == null || data.getData() == null) return;
        cancelInspection();
        final Uri uri = data.getData(); final int generation = ++loadGeneration; setState("正在读取列表…");
        worker.execute(new Runnable() {
            public void run() {
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    if (input == null) throw new IOException("文件无法读取");
                    byte[] bytes = Playlist.read(input); List<Playlist.Channel> parsed = Playlist.parse(bytes, ""); loaded(bytes, parsed, "", generation);
                } catch (Exception error) { loadError(error, generation); }
            }
        });
    }
    private void loaded(final byte[] bytes, final List<Playlist.Channel> parsed, final String address, final int generation) {
        handler.post(new Runnable() {
            public void run() {
                if (isFinishing() || isDestroyed() || generation != loadGeneration) return;
                cancelInspection();cancelReconnect();pendingPlay=false;disposePlayer();routePlan=null; channels.clear();channels.addAll(parsed);channelHealth.clear(); index = -1; source = address;rebuildPlaybackCandidates();
                prefs.edit().putString("source", address).remove("lastIndex").apply();
                if (PUBLIC_LIST.equals(address)) prefs.edit().putInt("bundleRevision", BUNDLE_REVISION).apply();
                try (FileOutputStream output = openFileOutput("playlist.m3u", MODE_PRIVATE)) { output.write(bytes); }
                catch (IOException e) { android.util.Log.w("SimpleLiveTV", "Could not cache playlist", e); }
                updateList(); setState("已导入 " + channels.size() + " 个频道，按确定选台"); showPanel(true); list.setSelection(0);
            }
        });
    }
    private void loadError(final Exception error, final int generation) {
        handler.post(new Runnable() { public void run() {
            if (!isDestroyed() && generation == loadGeneration) setState("导入失败：" + error.getMessage() + "；原列表保留");
        }});
    }
    private void loadCache() {
        try (FileInputStream input = openFileInput("playlist.m3u")) { channels.addAll(Playlist.parse(Playlist.read(input), source)); updateList(); }
        catch (Exception ignored) { }
    }
    @Override protected void onStart() {
        super.onStart(); foreground = true;
        handler.removeCallbacks(playbackWatch);handler.postDelayed(playbackWatch,2000);
        showPanel(true);
        if (index < 0 && !channels.isEmpty()) list.setSelection(0);

    }
    @Override protected void onResume(){super.onResume();if(exiting)return;if(updatePrompt==null)updatePrompt=new UpdatePrompt(this);updatePrompt.resume();inspectionForeground=true;if(prefs.getBoolean("autoInspect",true))startInspection(false);}
    @Override protected void onPause(){if(updatePrompt!=null)updatePrompt.pause();inspectionForeground=false;cancelInspection();super.onPause();}
    @Override protected void onStop() { foreground = false; pendingPlay = false;handler.removeCallbacks(playbackWatch);cancelReconnect();cancelInspection(); disposePlayer(); super.onStop(); }
    @Override protected void onDestroy() {
        destroyed = true; pendingPlay = false; loadGeneration++;
        inspectionForeground=false;cancelInspection();
        handler.removeCallbacks(playbackWatch);cancelReconnect();
        handler.removeCallbacks(hideHint); worker.shutdownNow();
        releaseVlcWhenIdle(); super.onDestroy();
    }
    @Override public boolean onKeyDown(int key, KeyEvent event) {
        if (key == KeyEvent.KEYCODE_MENU) { if (event.getRepeatCount() == 0) showSettings(); return true; }
        if (key == KeyEvent.KEYCODE_BACK) {
            if(event.getRepeatCount()==0)handleBack();
            return true;
        }
        if (panel.getVisibility() != View.VISIBLE) {
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) { showPanel(true); return true; }
            if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.getRepeatCount() == 0) play(index + (key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1), false); return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) { if (event.getRepeatCount() == 0) chooseMode(); return true; }
        }
        return super.onKeyDown(key, event);
    }
    private void handleBack(){if(drawerOpen&&index<0&&player==null)return;showPanel(!drawerOpen);}
    @Override public void onBackPressed(){handleBack();}
}
