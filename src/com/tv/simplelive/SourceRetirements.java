package com.tv.simplelive;
import java.util.*;
/** Exact routes reviewed by local HTTP/media audit; see assets/source-retirements.json. */
final class SourceRetirements {
    private static final Map<String,String> REASONS=new HashMap<String,String>();
    static {
        REASONS.put(key("http://ali-m-l.cztv.com/channels/lantian/channel009/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel012/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://l.cztvcloud.com/channels/lantian/SXlanxi1/720p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://l.cztvcloud.com/channels/lantian/SXkaihua1/720p.m3u8?zzhed"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://l.cztvcloud.com/channels/lantian/SXxinchang2/720p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://file.ysxtv.cn/cms/videos/nmip-media/channellive/channel4/playlist.m3u8?zsicd"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://ali-m-l.cztv.com/channels/lantian/channel006/720p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://ali-m-l.cztv.com/channels/lantian/channel07/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel010/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel10/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel008/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://ali-m-l.cztv.com/channels/lantian/channel004/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://ali-m-l.cztv.com/channels/lantian/channel04/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://ali-m-l.cztv.com/channels/lantian/channel04/720p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://ali-m-l.cztv.com/channels/lantian/channel12/720p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel007/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel006/1080p.m3u8?"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://ali-m-l.cztv.com/channels/lantian/channel003/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://ali-m-l.cztv.com/channels/lantian/channel03/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://ali-m-l.cztv.com/channels/lantian/channel003/720p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://l.cztvcloud.com/channels/lantian/SXsuichang1/720p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel002/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://file.ysxtv.cn/cms/videos/nmip-media/channellive/channel4/playlist.m3u8?zsicd#http://file.ysxtv.cn/cms/videos/nmip-media/channellive/channel4/playlist.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://php.jdshipin.com:8880/TVOD/iptv.php?id=asam"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://l.cztvcloud.com/channels/lantian/SXpinghu1/720p.m3u8?zzhed?"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://php.jdshipin.com:8880/iptv.php"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://txmov2.a.kwimgs.com/bs3/video-hls/5199687338554291078_hlsb.m3u8"),"固定录像冒充直播，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel007/1080p.m3u8?"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel008/1080p.m3u8?"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://ali-m-l.cztv.com/channels/lantian/channel012/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://ali-m-l.cztv.com/channels/lantian/channel010/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("http://file.ysxtv.cn/cms/videos/nmip-media/channellive/channel4/playlist.m3u8?zsicd#rtmp://tv.mcrm.org.cn:1935/channellive/tv01"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel004/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel006/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel003/1080p.m3u8"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://ali-m-l.cztv.com/channels/lantian/channel002/1080p.m3u8?"),"多轮复测清单和末尾分片均停止更新，已剔除");
        REASONS.put(key("https://h5cul1yar48um3t.wcetv.com/hls/gdsatellite.m3u8"),"多轮复测播放入口不存在，已剔除");
        REASONS.put(key("https://video.bread-tv.com:8091/hls-live24/online/index.m3u8"),"多轮复测播放入口不存在，已剔除");
        REASONS.put(key("http://38.64.72.148:80/hls/modn/list/4007/playlist.m3u8"),"多轮复测播放入口不存在，已剔除");
        REASONS.put(key("https://jwliveqxzb.hebyun.com.cn/hdxwzh/hdxwzh.m3u8"),"多轮复测播放入口不存在，已剔除");
        REASONS.put(key("http://38.75.136.137:98/gslb/dsdqpub/gdxwa.m3u8?auth=testpub"),"多轮返回频道未配置服务器，已剔除");
        REASONS.put(key("http://38.75.136.137:98/gslb/dsdqpub/cqxw.m3u8?auth=testpub"),"多轮返回频道未配置服务器，已剔除");
        REASONS.put(key("http://38.75.136.137:98/gslb/dsdqpub/gdzja.m3u8?auth=testpub"),"多轮返回频道未配置服务器，已剔除");
        REASONS.put(key("https://txmov2.a.kwimgs.com/upic/2023/01/26/09/BMjAyMzAxMjYwOTE3NDVfNzM5MzQzNzIyXzk0NjI1OTUwNTA3XzBfMw==_b_B81ddda927d33445d544befd008e60109.mp4"),"固定录像冒充直播，已剔除");
        REASONS.put(key("http://207.56.13.146:81/cdnlive/cctv5.m3u8"),"已确认播放非 CCTV5 的推销节目，已剔除");
        REASONS.put(key("http://107.150.60.122/live/cctv5hd.m3u8"),"现场确认播放非CCTV5推销节目，已剔除");
    }
    private static String key(String url){int hash=url.indexOf("#");String value=hash<0?url:url.substring(0,hash);return value.endsWith("?")?value.substring(0,value.length()-1):value;}
    static String reason(String url){return REASONS.get(key(url));}
}
