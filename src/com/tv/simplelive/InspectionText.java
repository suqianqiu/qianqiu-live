package com.tv.simplelive;
import java.util.Locale;
import java.util.regex.*;

/** Short presentation labels only; original inspection reasons stay in the measurement record. */
final class InspectionText {
    private static final Pattern PROGRESS=Pattern.compile("已测\\s*(\\d+)\\s*/\\s*(\\d+)");
    private static final Pattern DENIED=Pattern.compile("http(?:\\s+response\\s+code)?\\s*[:_]?\\s*(?:401|403)\\b");
    private static final Pattern GONE=Pattern.compile("http(?:\\s+response\\s+code)?\\s*[:_]?\\s*(?:404|410)\\b");
    static String reason(String raw){
        String s=raw==null?"":raw.toLowerCase(Locale.US);
        if(s.contains("屏蔽")||s.contains("剔除")||s.contains("推销节目"))return "已屏蔽";
        if(s.contains("timeout")||s.contains("timed out")||s.contains("超时"))return "超时";
        if(DENIED.matcher(s).find()||s.contains("forbidden"))return "访问受限";
        if(GONE.matcher(s).find())return "源已失效";
        if(s.contains("ssl")||s.contains("certificate")||s.contains("证书"))return "证书异常";
        if(s.contains("余量不足")||s.contains("速度")||s.contains("过慢"))return "加载较慢";
        if(s.contains("解码")||s.contains("30帧")||s.contains("没有视频"))return "画面异常";
        if(s.contains("格式")||s.contains("清单")||s.contains("不是视频")||s.contains("没有完整分片"))return "格式异常";
        if(s.contains("connect")||s.contains("reset")||s.contains("resolve")||s.contains("主机")||s.contains("连接")||s.contains("network"))return "连接失败";
        return "暂不可用";
    }
    static String result(SourceInspector.Health h,long now,boolean inspecting){
        if(h==null)return "未检测";
        String label;
        if(h.testedAt>0&&!SourceInspector.fresh(h,now)||h.testedAt==0&&h.quickAt>0&&!SourceInspector.quickFresh(h.quickAt,h.reachable,now))label="待复测";
        else if(h.ok)label="优选";
        else if(h.testedAt==0&&h.reachable)label="可连接";
        else if(h.testedAt>0||h.quickAt>0)label=reason(h.state);
        else label=inspecting?"检测中":"待检测";
        Matcher m=PROGRESS.matcher(h.state==null?"":h.state);
        return m.find()&&!label.equals("待复测")?label+" "+m.group(1)+"/"+m.group(2):label;
    }
    static int color(String label){
        if(label.startsWith("优选"))return 0xFF81E2CB;
        if(label.startsWith("可连接"))return 0xFFA6CFF1;
        if(label.startsWith("未检测")||label.startsWith("待")||label.startsWith("检测中"))return 0xFF9CAEBB;
        return 0xFFE4BC8A;
    }
}
