package com.tv.simplelive;
import java.util.*;

public final class RouteFailoverTest {
    static int checks;
    static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);checks++;System.out.println("PASS "+label);}
    public static void main(String[] args){
        Map<String,Long> cooling=new HashMap<>();String a="http://fixture/a",b="http://other/b";
        RouteFailover p=new RouteFailover("source-A\nCCTV7",Arrays.asList(a,a,b),cooling,0);
        check(p.size()==2&&p.current().equals(a),"duplicate routes do not consume the recovery budget");
        RouteFailover.Step s=p.failed(10,false);check(!s.changed&&s.url.equals(a)&&s.delay==1000,"first connection failure retries same URL after one second");
        s=p.failed(20,false);check(!s.changed&&s.delay==3000,"second connection failure backs off three seconds");
        s=p.failed(30,false);check(s.changed&&s.url.equals(b)&&s.delay==250,"third failed attempt switches to same-channel alternative");
        check(cooling.containsKey("source-A\nCCTV7\n"+a),"exhausted URL enters local cooldown");
        RouteFailover again=new RouteFailover("source-A\nCCTV7",Arrays.asList(a,b),cooling,100);
        check(again.current().equals(b),"another selection skips a recently exhausted route");
        RouteFailover other=new RouteFailover("source-B\nCCTV7",Arrays.asList(a,b),cooling,100);
        check(other.current().equals(a),"cooldown is isolated by source and station");
        RouteFailover later=new RouteFailover("source-A\nCCTV7",Arrays.asList(a,b),cooling,RouteFailover.COOLDOWN_MS+100);
        check(later.current().equals(a),"temporary failure is retried after cooldown expires");
        check(p.failed(40,true)==null&&p.current()==null,"exhausted candidates stop instead of cycling forever");
        ArrayList<String> many=new ArrayList<>();for(int i=0;i<100;i++)many.add("http://fixture/"+i);
        p=new RouteFailover("bounded",many,cooling,0);check(p.size()==8,"an episode is bounded to eight distinct candidate URLs");
        for(int i=0;i<8;i++){p.failed(i*10,false);p.failed(i*10+1,false);s=p.failed(i*10+2,false);}check(s==null,"eight failing routes stop after exactly three connection attempts each");
        p=new RouteFailover("decoder",Arrays.asList(a,b),cooling,0);s=p.failed(0,true);check(s.changed&&s.url.equals(b),"an exhausted decode fallback can skip pointless connection retries");
        p.failed(1,false);p.stable();check(p.retries()==0,"stable playback replenishes current route retry allowance");
        String retired="http://207.56.13.146:81/cdnlive/cctv5.m3u8";
        p=new RouteFailover("block",Arrays.asList(retired,b),cooling,0);check(p.current().equals(b),"reviewed wrong-content URL is never a fallback");
        check(!new RouteFailover.Success(retired,false,1).fresh(2),"a saved success cannot resurrect a retired URL");
        check(new RouteFailover.Success(a,true,1000).fresh(2000),"recent device success retains its decoder hint");
        check(!new RouteFailover.Success(a,false,1000).fresh(999),"wall clock rollback does not make old memory fresh");
        check(!new RouteFailover.Success(a,false,1000).fresh(1000+RouteFailover.REMEMBER_MS),"device preference expires after seven days");
        PlaybackEvidence e=new PlaybackEvidence();e.output();check(!e.successful(10000),"Vout creation alone is not remembered as playing video");
        e.clock(0,0);e.clock(1000,1000);e.clock(2000,2000);e.clock(3000,3000);check(!e.successful(3000),"advancing audio clock without displayed frames is not success");
        e.frames(30);check(e.successful(3000),"thirty displayed frames and sustained clock progress can be remembered");
        check(!e.successful(9000),"a stopped clock cannot produce a new remembered success");
        PlaybackEvidence next=new PlaybackEvidence();next.output();next.frames(30);check(!next.successful(10000),"frame evidence cannot leak from another playback attempt");
        System.out.println("RESULT PASS checks="+checks+"; pure recovery and evidence policies");
    }
}
