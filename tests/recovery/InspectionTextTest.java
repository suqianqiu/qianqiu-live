package com.tv.simplelive;
import java.util.*;
public final class InspectionTextTest {
    static int checks;static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;System.out.println("PASS "+label);}
    public static void main(String[] args){
        long now=123456789000L;SourceInspector.Health h=new SourceInspector.Health();h.testedAt=now;h.state="failed to connect to /63.141.230.178 (port 40321) from /192.168.3.4 after 69ms · 已测1/6";String original=h.state;
        check(InspectionText.result(h,now,true).equals("连接失败 1/6"),"long connection exceptions become a compact Chinese label");
        check(h.state.equals(original),"presentation never modifies the detailed measurement record");
        check(InspectionText.reason("HTTP 403").equals("访问受限"),"actual HTTP denial is distinct from a port number");
        check(InspectionText.reason("HTTP 404").equals("源已失效"),"missing endpoint has a short label");
        check(InspectionText.reason("Connection reset").equals("连接失败"),"reset is translated");
        check(InspectionText.reason("timeout").equals("超时"),"timeout is translated");
        check(InspectionText.reason("SSLHandshakeException certificate error").equals("证书异常"),"certificate failure is translated");
        check(InspectionText.reason("速度余量不足1.5倍").equals("加载较慢"),"speed detail stays outside the list");
        check(InspectionText.reason("解码未达到30帧").equals("画面异常"),"frame diagnostic has a nontechnical label");
        check(InspectionText.reason("不是可深测的HLS清单").equals("格式异常"),"manifest error has a nontechnical label");
        h.ok=true;h.state="优选 2.50倍 · 30帧 · 已测2/4";check(InspectionText.result(h,now,false).equals("优选 2/4"),"qualified state retains only status and progress");
        check(InspectionText.result(h,now+SourceInspector.INTERVAL_MS,false).equals("待复测"),"expired quality is not shown as current preferred");
        h.ok=false;h.testedAt=0;h.quickAt=now;h.reachable=true;h.state="快检可达 · 待深测";
        check(InspectionText.result(h,now,true).equals("可连接"),"quick connectivity is never labelled preferred quality");
        check(InspectionText.result(null,now,false).equals("未检测"),"unmeasured channel has a neutral label");
        List<Playlist.Channel> rows=Arrays.asList(new Playlist.Channel("CCTV1","http://fixture/1",""),new Playlist.Channel("CCTV7","http://fixture/7",""));
        check(StartupChannel.choose(rows,"",-1)==0,"without a record startup selects first channel");
        check(StartupChannel.choose(rows,"",1)==1,"legacy selected index migrates without losing the last station");
        check(StartupChannel.choose(rows,"CCTV7",0)==1,"watched channel identity takes priority over changed row position");
        check(StartupChannel.choose(rows,"CCTV9",1)==0,"removed watched station falls back to first instead of another index");
        check(StartupChannel.choose(Collections.<Playlist.Channel>emptyList(),"",0)==-1,"empty playlist cannot autoplay");
        System.out.println("RESULT PASS checks="+checks+"; inspection presentation and startup selection");
    }
}
