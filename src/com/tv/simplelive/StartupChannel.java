package com.tv.simplelive;
import java.util.List;
/** Channel identity survives catalogue reordering; the old index is a migration fallback. */
final class StartupChannel {
    static int choose(List<Playlist.Channel> channels,String watchedKey,int oldIndex){
        if(channels.isEmpty())return -1;
        if(watchedKey!=null&&!watchedKey.isEmpty()){
            for(int i=0;i<channels.size();i++)if(SourceInspector.key(channels.get(i).name).equals(watchedKey))return i;
            return 0;
        }
        return oldIndex>=0&&oldIndex<channels.size()?oldIndex:0;
    }
}
