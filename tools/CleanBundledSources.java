package com.tv.simplelive;

import java.nio.file.*;
import java.util.*;

/** Apply reviewed SourceRetirements to bootstrap assets, preserving stations with alternatives. */
public final class CleanBundledSources {
    public static void main(String[] args)throws Exception{
        Path assets=Paths.get(args[0]);Set<String> reachable=new HashSet<String>(Files.readAllLines(Paths.get(args[1]),java.nio.charset.StandardCharsets.UTF_8));
        String[] files={"public-cn.m3u","public-candidates-v2.m3u","public-candidates-v3.m3u"};
        Map<String,List<Playlist.Channel>> lists=new LinkedHashMap<>();Map<String,List<Playlist.Channel>> routes=new LinkedHashMap<>();
        for(String file:files){List<Playlist.Channel> rows=Playlist.parse(Files.readAllBytes(assets.resolve(file)),"https://iptv-org.github.io/iptv/countries/cn.m3u");lists.put(file,rows);
            for(Playlist.Channel c:rows)if(!SourceAliases.rejected(c.url)){String key=SourceInspector.key(SourceAliases.routeName(c.name,c.url));if(!routes.containsKey(key))routes.put(key,new ArrayList<Playlist.Channel>());routes.get(key).add(c);}}
        List<Playlist.Channel> catalog=new ArrayList<>();Set<String> retained=new HashSet<>();
        for(Playlist.Channel c:lists.get(files[0])){
            String key=SourceInspector.key(c.name);List<Playlist.Channel> alternatives=routes.get(key);
            if(alternatives==null||alternatives.isEmpty()){System.out.println("REMOVE_STATION "+c.name);continue;}
            Playlist.Channel selected=c;
            if(SourceAliases.rejected(c.url)){
                selected=alternatives.get(0);for(Playlist.Channel candidate:alternatives)if(reachable.contains(candidate.url)){selected=candidate;break;}
                System.out.println("REPLACE_ROUTE "+c.name);
            }
            catalog.add(new Playlist.Channel(c.name,selected.url,c.group));retained.add(key);
        }
        Files.write(assets.resolve(files[0]),SourceInspector.playlist(catalog));
        for(int i=1;i<files.length;i++){
            List<Playlist.Channel> cleaned=new ArrayList<>();
            for(Playlist.Channel c:lists.get(files[i])){String name=SourceAliases.routeName(c.name,c.url);if(!SourceAliases.rejected(c.url)&&retained.contains(SourceInspector.key(name)))cleaned.add(new Playlist.Channel(name,c.url,c.group));}
            Files.write(assets.resolve(files[i]),SourceInspector.playlist(cleaned));System.out.println(files[i]+" routes="+cleaned.size());
        }
        System.out.println("CATALOG "+catalog.size());
    }
}
