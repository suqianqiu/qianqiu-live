package com.tv.simplelive;
import android.app.*;import android.content.*;import android.os.*;
import java.io.*;import java.net.*;import java.lang.reflect.*;import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;

/** Actual VLC callbacks against a silent synthetic TS; only install on an isolated emulator. */
public final class FailoverChecks extends Instrumentation {
    MainActivity activity;ServerSocket server;ExecutorService pool=Executors.newCachedThreadPool();String base;
    AtomicInteger badRequests=new AtomicInteger(),goodRequests=new AtomicInteger();byte[] fixture;
    int checks;StringBuilder log=new StringBuilder();
    public void onCreate(Bundle args){super.onCreate(args);start();}
    void check(boolean yes,String label){if(!yes)throw new AssertionError(label);checks++;log.append("PASS ").append(label).append('\n');Bundle b=new Bundle();b.putString("stream","PASS "+label+"\n");sendStatus(0,b);}
    Object field(String name)throws Exception{Field f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);return f.get(activity);}
    void set(String name,Object value)throws Exception{Field f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);f.set(activity,value);}
    Object raw(String name,Class<?>[] types,Object...args)throws Exception{Method m=MainActivity.class.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(activity,args);}
    interface Work {void run()throws Exception;}
    interface Condition {boolean get()throws Exception;}
    void ui(Work work){runOnMainSync(()->{try{work.run();}catch(Exception e){throw new RuntimeException(e);}});waitForIdleSync();}
    boolean await(Condition check,long ms)throws Exception{long end=SystemClock.elapsedRealtime()+ms;while(SystemClock.elapsedRealtime()<end){final AtomicBoolean ok=new AtomicBoolean();ui(()->ok.set(check.get()));if(ok.get())return true;Thread.sleep(80);}return false;}
    Playlist.Channel c(String name,String path){return new Playlist.Channel(name,base+path,"fixture");}
    @SuppressWarnings("unchecked") List<Playlist.Channel> channels()throws Exception{return(List<Playlist.Channel>)field("channels");}
    void open(){
        getTargetContext().getSharedPreferences("settings",0).edit().putBoolean("autoInspect",false).commit();
        if(!getTargetContext().getSharedPreferences("settings",0).contains("source"))try{
            List<Playlist.Channel> startup=Arrays.asList(c("启动首台","/working-start-a.ts"),c("启动末台","/working-start-b.ts"));
            try(FileOutputStream out=getTargetContext().openFileOutput("playlist.m3u",0)){out.write(SourceInspector.playlist(startup));}
            getTargetContext().getSharedPreferences("settings",0).edit().putString("source","fixture://startup").commit();
        }catch(Exception e){throw new RuntimeException(e);}
        String day=new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date());getTargetContext().getSharedPreferences("appUpdate",0).edit().putInt("sourceRevision",2).putString("attemptDay",day).commit();
        activity=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));waitForIdleSync();
    }
    void setup(String source,Playlist.Channel first,Playlist.Channel alternative)throws Exception{
        List<Playlist.Channel> list=Arrays.asList(first,c("回归频道B","/working-b.ts"));byte[] bytes=SourceInspector.playlist(list);
        ui(()->{int generation=(Integer)field("loadGeneration")+1;set("loadGeneration",generation);raw("loaded",new Class[]{byte[].class,List.class,String.class,int.class},bytes,list,source,generation);});
        waitForIdleSync();ui(()->raw("mergePlaybackCandidates",new Class[]{Collection.class},Arrays.asList(first,alternative)));waitForIdleSync();
    }
    void play(int index){ui(()->raw("play",new Class[]{int.class,boolean.class},index,false));}
    String active()throws Exception{Playlist.Channel c=(Playlist.Channel)field("playingChannel");return c==null?"":c.url;}
    void serve(Socket socket){try(Socket s=socket){s.setSoTimeout(5000);BufferedReader r=new BufferedReader(new InputStreamReader(s.getInputStream(),"UTF-8"));String first=r.readLine();if(first==null)return;String path=first.split(" ")[1];while(true){String line=r.readLine();if(line==null||line.isEmpty())break;}
        OutputStream out=s.getOutputStream();if(path.startsWith("/bad")){badRequests.incrementAndGet();out.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("UTF-8"));}
        else{goodRequests.incrementAndGet();out.write(("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nContent-Length: "+fixture.length+"\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));out.write(fixture);}
    }catch(Exception ignored){}}
    public void onStart(){Bundle result=new Bundle();try{
        try(InputStream in=getContext().getAssets().open("fixture.ts");ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[16384];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);fixture=out.toByteArray();}
        server=new ServerSocket(0,32,InetAddress.getByName("127.0.0.1"));base="http://127.0.0.1:"+server.getLocalPort();pool.execute(()->{while(!server.isClosed())try{Socket s=server.accept();pool.execute(()->serve(s));}catch(Exception e){break;}});
        getTargetContext().getSharedPreferences("settings",0).edit().clear().putBoolean("autoInspect",false).commit();open();
        check(await(()->(Integer)field("index")==0&&active().endsWith("/working-start-a.ts")&&(Boolean)field("rememberedPlayback"),15000),"fresh startup automatically plays the first station");
        check((Boolean)field("drawerOpen")&&((android.view.View)field("panel")).getWidth()<((android.view.View)field("root")).getWidth(),"startup uses a narrow drawer over the full-screen player");
        play(1);check(await(()->getTargetContext().getSharedPreferences("settings",0).getString("lastWatchedChannelKey","").equals(SourceInspector.key("启动末台")),15000),"actual video success records the last watched station");
        ui(()->activity.finish());Thread.sleep(500);open();
        check(await(()->(Integer)field("index")==1&&active().endsWith("/working-start-b.ts")&&(Boolean)field("rememberedPlayback"),15000),"next startup automatically restores the last watched station");
        check((Boolean)field("drawerOpen")&&((android.view.View)field("panel")).getWidth()<((android.view.View)field("root")).getWidth(),"restored playback also starts with the selection overlay visible");
        setup("fixture://failover-A",c("回归频道A","/bad-a.ts"),c("回归频道A","/working-a.ts"));play(0);
        check(await(()->((String)field("state")).contains("1/2"),5000),"initial connection failure schedules first same-source retry");
        check(!(Boolean)field("softwareRetry"),"network-only failure does not switch decoder");
        check(await(()->((String)field("state")).contains("2/2"),5000),"second connection failure uses bounded backoff");
        check(await(()->active().endsWith("/working-a.ts")&&(Boolean)field("rememberedPlayback"),20000),"failed primary automatically reaches alternative and records displayed video");
        check(badRequests.get()>=3&&goodRequests.get()>0,"native HTTP requests exercise failure then recovery");
        check(!(Boolean)field("softwareRetry"),"working alternate remains on hardware-first mode after network failure");
        String memory=getTargetContext().getSharedPreferences("settings",0).getString("playedRoute:v1:fixture://failover-A\n"+SourceInspector.key("回归频道A"),"");
        check(memory.contains("working-a.ts"),"successful URL is persisted in this device's app preferences");
        int generation=(Integer)field("playGeneration");ui(()->raw("failed",new Class[]{int.class},generation-1));Thread.sleep(350);
        check(active().endsWith("/working-a.ts"),"stale native failure cannot replace the newer successful player");
        ui(()->activity.finish());Thread.sleep(500);int badBefore=badRequests.get();open();play(0);
        check(await(()->active().endsWith("/working-a.ts")&&(Boolean)field("rememberedPlayback"),15000),"recreated activity prioritizes device's saved playable URL");
        check(badRequests.get()==badBefore,"saved success avoids opening the failed default again");
        String working=active();ui(()->raw("recoverPlayback",new Class[]{String.class,boolean.class},"fixture: media received without video",true));
        check(await(()->(Boolean)field("softwareRetry")&&active().equals(working)&&(Boolean)field("rememberedPlayback"),15000),"media/decode evidence permits one software attempt on the same URL");
        memory=getTargetContext().getSharedPreferences("settings",0).getString("playedRoute:v1:fixture://failover-A\n"+SourceInspector.key("回归频道A"),"");
        check(memory.contains("\"soft\":true"),"successful software output stores a device-specific decoder hint");
        ui(()->activity.finish());Thread.sleep(500);open();play(0);
        check(await(()->active().equals(working)&&(Boolean)field("softwareRetry")&&(Boolean)field("rememberedPlayback"),15000),"recreated auto mode reuses the confirmed software hint");
        setup("fixture://failover-B",c("回归频道A","/working-other.ts"),c("回归频道A","/working-other.ts"));play(0);
        check(await(()->active().endsWith("/working-other.ts")&&(Boolean)field("rememberedPlayback"),15000),"same display name in another playlist has independent route memory");
        setup("fixture://cancel-recovery",c("回归频道A","/bad-c.ts"),c("回归频道A","/working-a.ts"));play(0);
        check(await(()->((String)field("state")).contains("1/2"),5000),"pending recovery exists before manual channel change");play(1);Thread.sleep(4500);
        check((Integer)field("index")==1&&active().endsWith("/working-b.ts"),"manual channel change cancels old delayed retries");
        setup("fixture://all-fail",c("回归频道A","/bad-one.ts"),c("回归频道A","/bad-two.ts"));play(0);
        check(await(()->((String)field("state")).contains("无法播放"),18000),"exhausted alternatives stop with a usable error state");
        check(field("reconnect")==null,"no endless retry remains after all alternatives fail");
        check(getTargetContext().getSharedPreferences("settings",0).getString("playedRoute:v1:fixture://all-fail\n"+SourceInspector.key("回归频道A"),"").isEmpty(),"failed routes are never saved as device success");
        setup("fixture://failed-checkpoint",c("回归频道A","/working-refresh.ts"),c("回归频道A","/bad-old.ts"));
        final AtomicBoolean keptRefresh=new AtomicBoolean();ui(()->{
            SourceInspector.Health h=new SourceInspector.Health();h.tested=true;h.testedAt=System.currentTimeMillis();h.routes=1;h.state="failed old URL";
            org.json.JSONObject record=(org.json.JSONObject)raw("healthJson",new Class[]{SourceInspector.Health.class},h);record.put("name","回归频道A").put("url",base+"/bad-old.ts").put("group","fixture");
            String key=(String)raw("checkpointKey",new Class[0]);getTargetContext().getSharedPreferences("settings",0).edit().putString(key,new org.json.JSONObject().put(SourceInspector.key("回归频道A"),record).toString()).commit();
            raw("startInspection",new Class[]{boolean.class},false);keptRefresh.set(channels().get(0).url.endsWith("/working-refresh.ts"));raw("cancelInspection",new Class[0]);
        });check(keptRefresh.get(),"fresh failed checkpoint cannot replace a refreshed default address");
        log.append("RESULT PASS checks=").append(checks).append("; native VLC and synthetic silent video on API30 emulator\n");result.putString("result","PASS");
    }catch(Throwable e){result.putString("result","FAIL");log.append(android.util.Log.getStackTraceString(e));}
    finally{if(server!=null)try{server.close();}catch(Exception ignored){}pool.shutdownNow();if(activity!=null&&!activity.isFinishing())ui(()->activity.finish());try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),"failover-results.txt"))){out.write(log.toString().getBytes("UTF-8"));}catch(Exception ignored){}}
    result.putString("stream",log.toString());finish("PASS".equals(result.getString("result"))?-1:1,result);}
}
