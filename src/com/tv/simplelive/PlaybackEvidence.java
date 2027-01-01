package com.tv.simplelive;

/** Renderer creation is not a displayed frame. Evidence is separate from source-quality labels. */
final class PlaybackEvidence {
    private long firstClock=-1,lastClock=-1,firstProgressAt=-1,lastProgressAt=-1;
    private int clockChanges,maxFrames;private boolean output;
    void output(){output=true;}
    void clock(long value,long now){if(value<0)return;if(lastClock>=0&&value!=lastClock){clockChanges++;if(firstProgressAt<0)firstProgressAt=now;lastProgressAt=now;}if(firstClock<0)firstClock=value;lastClock=value;}
    void frames(int displayed){if(displayed>maxFrames)maxFrames=displayed;}
    boolean progressed(){return output&&clockChanges>0;}
    boolean successful(long now){return output&&maxFrames>=30&&clockChanges>=2&&firstProgressAt>=0&&now-firstProgressAt>=2000&&now-lastProgressAt<5000;}
    boolean stable(long now){return successful(now)&&now-firstProgressAt>=60000;}
}
