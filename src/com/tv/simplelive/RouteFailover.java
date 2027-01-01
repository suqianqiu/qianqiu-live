package com.tv.simplelive;

import java.util.*;

/** One bounded recovery episode; monotonic cooldowns belong to this device/process. */
final class RouteFailover {
    static final int MAX_ROUTES=8;
    static final long COOLDOWN_MS=5*60*1000L,REMEMBER_MS=7*24*60*60*1000L;
    static final class Step {
        final String url;final long delay;final boolean changed;
        Step(String u,long d,boolean c){url=u;delay=d;changed=c;}
    }
    static final class Success {
        final String url;final boolean software;final long at;
        Success(String u,boolean s,long t){url=u;software=s;at=t;}
        boolean fresh(long now){return at>0&&now>=at&&now-at<REMEMBER_MS&&!SourceAliases.rejected(url);}
    }
    private final Map<String,Long> cooling;
    private final String station;
    private final ArrayList<String> routes=new ArrayList<>();
    private int position,retries;
    RouteFailover(String key,List<String> candidates,Map<String,Long> cooldowns,long now){station=key;cooling=cooldowns;append(candidates,now);}
    private String id(String url){return station+"\n"+url;}
    void append(List<String> candidates,long now){for(String url:candidates){if(routes.size()>=MAX_ROUTES)break;Long until=cooling.get(id(url));if(!SourceAliases.rejected(url)&&(until==null||until<=now)&&!routes.contains(url))routes.add(url);}}
    String current(){return position<routes.size()?routes.get(position):null;}
    int number(){return position+1;}
    int size(){return routes.size();}
    int retries(){return retries;}
    Step failed(long now,boolean skipRetries){
        String url=current();if(url==null)return null;
        if(!skipRetries&&retries<2){long delay=retries++==0?1000:3000;return new Step(url,delay,false);}
        cooling.put(id(url),now+COOLDOWN_MS);position++;retries=0;
        return current()==null?null:new Step(current(),250,true);
    }
    void stable(){retries=0;}
}
