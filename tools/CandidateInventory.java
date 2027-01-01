package com.tv.simplelive;
import java.nio.file.*;
import java.util.*;
/** Match only existing station keys. Does not infer channel identity from similar names. */
public final class CandidateInventory {
    static String quote(String s){return "\""+s.replace("\\","\\\\").replace("\"","\\\"").replace("\r","\\r").replace("\n","\\n").replace("\t","\\t")+"\"";}
    static String canonical(String url){int hash=url.indexOf('#');String s=hash<0?url:url.substring(0,hash);return s.endsWith("?")?s.substring(0,s.length()-1):s;}
    public static void main(String[] args)throws Exception{
        Path assets=Paths.get(args[0]),folder=Paths.get(args[1]);Map<String,Playlist.Channel> stations=new LinkedHashMap<>();Set<String> existing=new HashSet<>();
        for(Playlist.Channel c:Playlist.parse(Files.readAllBytes(assets.resolve("public-cn.m3u")),""))stations.put(SourceInspector.key(c.name),c);
        for(Playlist.Channel c:Playlist.parse(Files.readAllBytes(assets.resolve("public-candidates-v3.m3u")),""))existing.add(canonical(c.url));
        List<String> result=new ArrayList<>();Map<String,LinkedHashSet<String>> feeds=new LinkedHashMap<>();Map<String,String> names=new HashMap<>();
        for(String line:Files.readAllLines(folder.resolve("feeds.tsv"),java.nio.charset.StandardCharsets.UTF_8)){
            String[] parts=line.split("\t",2);try{
                for(Playlist.Channel c:Playlist.parse(Files.readAllBytes(folder.resolve(parts[0])),parts[1])){
                    String key=SourceInspector.key(SourceAliases.routeName(c.name,c.url)),url=canonical(c.url);if(!stations.containsKey(key)||SourceAliases.rejected(url)||existing.contains(url))continue;
                    String id=key+"\t"+url;if(!feeds.containsKey(id))feeds.put(id,new LinkedHashSet<String>());feeds.get(id).add(parts[1]);names.put(id,stations.get(key).name);
                }
            }catch(Exception ignored){}
        }
        for(Map.Entry<String,LinkedHashSet<String>> e:feeds.entrySet()){
            String[] id=e.getKey().split("\t",2);List<String> origins=new ArrayList<>();for(String feed:e.getValue())origins.add(quote(feed));
            result.add("{\"key\":"+quote(id[0])+",\"name\":"+quote(names.get(e.getKey()))+",\"url\":"+quote(id[1])+",\"feeds\":["+String.join(",",origins)+"]}");
        }
        Files.write(folder.resolve("unseen.json"),("[\n"+String.join(",\n",result)+"\n]\n").getBytes("UTF-8"));System.out.println("unseen exact-station candidate URLs="+result.size());
    }
}
