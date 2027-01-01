package com.tv.simplelive;
import java.nio.file.*;
import java.util.*;
public final class BundledSourcesTest {
    static void check(boolean value,String text){if(!value)throw new AssertionError(text);System.out.println("PASS: "+text);}
    public static void main(String[] args)throws Exception{
        Path assets=Paths.get(args[0]);
        List<Playlist.Channel> catalog=Playlist.parse(Files.readAllBytes(assets.resolve("public-cn.m3u")),"https://example.org/list");
        List<Playlist.Channel> routes=Playlist.parse(Files.readAllBytes(assets.resolve("public-candidates-v3.m3u")),"https://example.org/list");
        check(catalog.size()==228&&routes.size()==487,"228 retained stations and 487 distinct reviewed candidates parse");
        String wrong = "http://207.56.13.146:81/cdnlive/cctv5.m3u8";
        check(SourceAliases.rejected(wrong + "?cache=changed"), "CCTV5 block survives query changes");
        check(!SourceAliases.rejected("http://207.56.13.146:81/cdnlive/cctv5plus.m3u8"), "block is limited to the reviewed path");
        Set<String> keys=new HashSet<String>(),urls=new HashSet<String>();for(Playlist.Channel c:catalog){check(keys.add(SourceInspector.key(c.name)),"unique station: "+c.name);check(!SourceAliases.rejected(c.url),"bootstrap route is not retired: "+c.name);urls.add(c.url);}
        for(Playlist.Channel c:routes){check(keys.contains(SourceInspector.key(c.name)),"candidate belongs to catalogue: "+c.name);check(!SourceAliases.rejected(c.url),"no known placeholder: "+c.name);}
        check(!SourceInspector.key("CCTV4欧洲").equals(SourceInspector.key("CCTV4美洲")),"CCTV4 regional editions stay separate");
        check(!SourceInspector.key("TVBS").equals(SourceInspector.key("TVBS新闻台")),"TVBS main channel is not globally renamed as news");
        check(SourceAliases.routeName("TVBS","https://7612-5516-affc-d88b.kylintv.tv/live/tvbshd_iphone.m3u8").equals("TVBS新闻台"),"reviewed TVBS correction is URL-specific");
        check(SourceInspector.PUBLIC_FEEDS.length==10,"ten HTTP candidate feeds remain after multicast-only removal");
        Set<String> served=new HashSet<String>();for(Playlist.Channel c:routes)served.add(SourceInspector.key(c.name));check(served.containsAll(keys),"each retained station still has a bundled alternative");
        String reviewed=new String(Files.readAllBytes(assets.resolve("source-retirements.json")),java.nio.charset.StandardCharsets.UTF_8);
        java.util.regex.Matcher retired=java.util.regex.Pattern.compile("\"url\"\\s*:\\s*\"([^\"]+)\"").matcher(reviewed);int retiredCount=0;
        while(retired.find()){check(SourceAliases.rejected(retired.group(1)),"reviewed retirement cannot return through saved or remote candidates");retiredCount++;}
        check(retiredCount==46,"all 46 reviewed routes are covered by the shared rejection policy");
        check(SourceAliases.rejected("http://107.150.60.122/live/cctv5hd.m3u8?cache=changed"),"newly observed CCTV5 wrong-content route remains blocked across query changes");
        check(!SourceAliases.rejected("http://107.150.60.122/live/cctv7hd.m3u8"),"reviewed rejection does not remove other stations on the same host");
        check(!SourceAliases.rejected("http://ali-m-l.cztv.com/channels/new/live.m3u8"),"retirement does not ban an entire broadcaster hostname");
        Set<String> candidateUrls=new HashSet<String>();for(Playlist.Channel c:routes)candidateUrls.add(c.url);
        String expanded=new String(Files.readAllBytes(assets.resolve("source-expansion.json")),java.nio.charset.StandardCharsets.UTF_8);
        java.util.regex.Matcher addition=java.util.regex.Pattern.compile("\"url\"\\s*:\\s*\"([^\"]+)\"").matcher(expanded);int added=0;
        while(addition.find()){check(candidateUrls.contains(addition.group(1)),"sampled addition is present in the candidate asset");added++;}
        check(added==48,"all 48 separately sampled alternatives are bundled");
        List<Playlist.Channel> regional=Playlist.parse(("#EXTM3U\n#EXTINF:-1 tvg-id=\"CCTV4Europe.cn\",CCTV4\nhttps://example.org/eu\n#EXTINF:-1 tvg-id=\"CCTV4America.cn\",CCTV4\nhttps://example.org/us\n").getBytes("UTF-8"),"");
        check(!SourceInspector.key(regional.get(0).name).equals(SourceInspector.key(regional.get(1).name)),"explicit regional tvg-id survives playlist parsing");
        System.out.println("Bundled sources checks passed");
    }
}
