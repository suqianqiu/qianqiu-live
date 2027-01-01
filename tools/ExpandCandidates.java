package com.tv.simplelive;
import java.nio.file.*;import java.util.*;
/** Add only separately sampled and reviewed exact-station candidates; does not create channels. */
public final class ExpandCandidates {
    public static void main(String[] args)throws Exception{
        Path assets=Paths.get(args[0]);List<Playlist.Channel> catalog=Playlist.parse(Files.readAllBytes(assets.resolve("public-cn.m3u")),"");
        Map<String,Playlist.Channel> stations=new HashMap<>();for(Playlist.Channel c:catalog)stations.put(SourceInspector.key(c.name),c);
        List<Playlist.Channel> additions=new ArrayList<>();for(Playlist.Channel c:Playlist.parse(Files.readAllBytes(Paths.get(args[1])),"")){
            Playlist.Channel station=stations.get(SourceInspector.key(c.name));if(station==null||SourceAliases.rejected(c.url))throw new IllegalArgumentException(c.name);additions.add(new Playlist.Channel(station.name,c.url,station.group));
        }
        for(int i=0;i<catalog.size();i++){Playlist.Channel old=catalog.get(i);String key=SourceInspector.key(old.name);if(!key.equals("CCTV6")&&!key.equals("CCTV7"))continue;
            for(Playlist.Channel c:additions)if(SourceInspector.key(c.name).equals(key)&&c.url.startsWith("http://107.150.60.122/")){catalog.set(i,c);break;}}
        Files.write(assets.resolve("public-cn.m3u"),SourceInspector.playlist(catalog));
        for(String file:new String[]{"public-candidates-v2.m3u","public-candidates-v3.m3u"}){
            LinkedHashMap<String,Playlist.Channel> unique=new LinkedHashMap<>();for(Playlist.Channel c:additions)unique.put(c.url,c);
            for(Playlist.Channel c:Playlist.parse(Files.readAllBytes(assets.resolve(file)),""))if(!SourceAliases.rejected(c.url)&&!unique.containsKey(c.url))unique.put(c.url,c);
            Files.write(assets.resolve(file),SourceInspector.playlist(new ArrayList<Playlist.Channel>(unique.values())));System.out.println(file+" routes="+unique.size());
        }
        System.out.println("channels="+catalog.size()+" additions="+additions.size());
    }
}
