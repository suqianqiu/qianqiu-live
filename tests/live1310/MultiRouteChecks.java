package com.tv.simplelive;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Scheduling and protocol regressions; local HTTP fixtures, no real video-quality claim. */
public final class MultiRouteChecks {
    static int checks;
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;System.out.println("PASS "+label);}
    static Playlist.Channel c(String name,String url){return PipelineChecks.channel(name,url);}
    public static void main(String[] args)throws Exception{
        String list="#EXTM3U\n#EXTINF:-1,RTP\nrtp://239.3.1.129:8008\n#EXTINF:-1,RTSP\nrtsp://example.org/live\n#EXTINF:-1,UDP\nudp://239.1.1.1:1234\n#EXTINF:-1,Relative\nrelative.m3u8\n#EXTINF:-1,HTTP\nhttps://example.org/live\n";
        List<Playlist.Channel> parsed=Playlist.parse(list.getBytes("UTF-8"),"https://example.org/lists/main.m3u");
        check(parsed.size()==2,"unsupported absolute protocols never become fabricated HTTP candidates");
        check(parsed.get(0).url.equals("https://example.org/lists/relative.m3u8")&&parsed.get(0).name.equals("Relative"),"valid relative routes and labels are preserved");
        boolean rejected=false;try{Playlist.parse("#EXTM3U\n#EXTINF:-1,RTP\nrtp://239.3.1.129:8008\n".getBytes("UTF-8"),"https://example.org/list");}catch(IOException expected){rejected=true;}
        check(rejected,"an entirely unsupported multicast feed is rejected as empty");
        check(!Arrays.asList(SourceInspector.PUBLIC_FEEDS).contains("https://raw.githubusercontent.com/YueChan/Live/main/IPTV.m3u"),"multicast-only subscription is removed from automatic refresh");
        ExecutorService run=Executors.newSingleThreadExecutor();
        try{
            List<PipelineChecks.Fixture> fixtures=new ArrayList<>();
            try{
                List<Playlist.Channel> channels=new ArrayList<>();
                for(int i=1;i<=12;i++){PipelineChecks.Fixture f=new PipelineChecks.Fixture("127.0.0."+i);fixtures.add(f);channels.add(c("Host"+i,f.base+"/slowbad/index.m3u8"));}
                SourceInspector engine=PipelineChecks.engine(Collections.<String,SourceInspector.RouteRecord>emptyMap(),3,30);
                Future<SourceInspector.Result> task=run.submit(()->engine.inspect(channels,Collections.<Playlist.Channel>emptyList(),new String[0],15000,PipelineChecks.silent()));
                long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);int started;
                do{started=0;for(PipelineChecks.Fixture f:fixtures)if(!f.requests.isEmpty())started++;if(started==12)break;Thread.sleep(10);}while(System.nanoTime()<until);
                check(started==12,"twelve independent hosts can be quick-checked concurrently");
                engine.cancel();for(PipelineChecks.Fixture f:fixtures)f.badGate.countDown();task.get(10,TimeUnit.SECONDS);
            }finally{for(PipelineChecks.Fixture f:fixtures)f.close();}
            try(PipelineChecks.Fixture f=new PipelineChecks.Fixture()){
                Map<String,SourceInspector.RouteRecord> records=new ConcurrentHashMap<>();AtomicBoolean reachable=new AtomicBoolean();
                SourceInspector engine=PipelineChecks.engine(Collections.<String,SourceInspector.RouteRecord>emptyMap(),3,30);
                SourceInspector.Result partial=engine.inspect(Arrays.asList(c("Opaque",f.base+"/opaque")),Collections.<Playlist.Channel>emptyList(),new String[0],10000,new SourceInspector.Listener(){public void progress(int d,int t,int u){}public void quick(SourceInspector.Entry entry){reachable.set(entry.health.reachable);engine.cancel();}public void sampled(String id,SourceInspector.RouteRecord record){records.put(id,record);}});
                check(reachable.get()&&partial.partial&&!partial.entries.get(0).health.ok,"extensionless continuous media is reachable without claiming strict quality");
                check(records.values().iterator().next().kind.equals("direct"),"opaque stream format is cached for strict continuous-stream sampling");
            }
            try(PipelineChecks.Fixture f=new PipelineChecks.Fixture()){
                SourceInspector engine=PipelineChecks.engine(Collections.<String,SourceInspector.RouteRecord>emptyMap(),3,30);
                CountDownLatch repaired=new CountDownLatch(1);String other=f.base.replace("127.0.0.1","localhost");
                Future<SourceInspector.Result> task=run.submit(()->engine.inspect(Arrays.asList(c("Repair",f.base+"/bad/original.m3u8"),c("Slow",other+"/slowbad/index.m3u8")),Arrays.asList(c("Repair",f.base+"/good/index.m3u8")),new String[0],15000,new SourceInspector.Listener(){public void progress(int d,int t,int u){}public void quick(SourceInspector.Entry entry){if(entry.channel.name.equals("Repair")&&entry.health.reachable)repaired.countDown();}}));
                check(repaired.await(2,TimeUnit.SECONDS),"a free worker repairs a failed route before another channel times out");
                check(f.badGate.getCount()==1,"backup quick result no longer waits for the end of a wave");
                f.badGate.countDown();check(task.get(10,TimeUnit.SECONDS).usable==1,"rolling scheduling preserves strict verification of repaired route");
            }
            try(PipelineChecks.Fixture f=new PipelineChecks.Fixture()){
                SourceInspector engine=PipelineChecks.engine(Collections.<String,SourceInspector.RouteRecord>emptyMap(),3,30);
                List<Playlist.Channel> channels=new ArrayList<>();for(int i=0;i<6;i++)channels.add(c("Slow"+i,f.base+"/slowbad/"+i+".m3u8"));
                channels.add(c("OtherHost",f.base.replace("127.0.0.1","localhost")+"/good/index.m3u8"));CountDownLatch other=new CountDownLatch(1);
                Future<SourceInspector.Result> task=run.submit(()->engine.inspect(channels,Collections.<Playlist.Channel>emptyList(),new String[0],15000,new SourceInspector.Listener(){public void progress(int d,int t,int u){}public void quick(SourceInspector.Entry entry){if(entry.channel.name.equals("OtherHost")&&entry.health.reachable)other.countDown();}}));
                check(other.await(2,TimeUnit.SECONDS),"a saturated host cannot block another host's quick check");
                long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);int blocked;
                do{synchronized(f.requests){blocked=(int)f.requests.stream().filter(x->x.startsWith("/slowbad/")).count();}if(blocked>=2)break;Thread.sleep(10);}while(System.nanoTime()<until);
                check(blocked==2,"quick scheduling admits at most two routes per hostname");
                engine.cancel();f.badGate.countDown();check(task.get(10,TimeUnit.SECONDS).partial,"cancellation leaves queued routes resumable");
            }
        }finally{run.shutdownNow();}
        System.out.println("RESULT PASS checks="+checks+"; loopback fixtures only");
    }
}
