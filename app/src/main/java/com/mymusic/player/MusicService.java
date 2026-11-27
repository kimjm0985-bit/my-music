package com.mymusic.player;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import androidx.media3.common.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.*;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.*;
import java.util.*;
public class MusicService extends MediaLibraryService {
 private MediaLibrarySession session;
 private ExoPlayer player;
 private SharedPreferences folderPrefs;
 private final SharedPreferences.OnSharedPreferenceChangeListener folderListener=(prefs,key)->{if(Catalog.SELECTED.equals(key))onFoldersChanged();};
 @Override public void onCreate(){
  super.onCreate();
  player=new ExoPlayer.Builder(this).build();
  player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),true);
  player.setHandleAudioBecomingNoisy(true);
  PendingIntent pi=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  session=new MediaLibrarySession.Builder(this,player,new Callback()).setSessionActivity(pi).build();
  folderPrefs=Catalog.prefs(this);folderPrefs.registerOnSharedPreferenceChangeListener(folderListener);
 }
 @Override public MediaLibrarySession onGetSession(MediaSession.ControllerInfo c){return session;}
 private void onFoldersChanged(){
  if(player==null||session==null)return;
  player.pause();player.clearMediaItems();
  List<MediaItem> songs=Catalog.songs(this);Set<String> albums=new HashSet<>(),artists=new HashSet<>();
  for(MediaItem i:songs){albums.add(String.valueOf(i.mediaMetadata.albumTitle));artists.add(String.valueOf(i.mediaMetadata.artist));}
  session.notifyChildrenChanged("root",3,null);
  session.notifyChildrenChanged("all",songs.size()<=100?songs.size():(songs.size()+99)/100,null);
  session.notifyChildrenChanged("albums",albums.size(),null);
  session.notifyChildrenChanged("artists",artists.size(),null);
 }
 @Override public void onDestroy(){if(folderPrefs!=null)folderPrefs.unregisterOnSharedPreferenceChangeListener(folderListener);if(session!=null)session.release();if(player!=null)player.release();super.onDestroy();}
 private class Callback implements MediaLibrarySession.Callback {
  @Override public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(MediaLibrarySession s,MediaSession.ControllerInfo c,LibraryParams p){
   return Futures.immediateFuture(LibraryResult.ofItem(Catalog.folder("root","My Music"),p));
  }
  @Override public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(MediaLibrarySession s,MediaSession.ControllerInfo c,String id,int page,int size,LibraryParams p){
   List<MediaItem> list=new ArrayList<>();
   if(id.equals("root")){list.add(Catalog.folder("all","전체 음악"));list.add(Catalog.folder("albums","앨범"));list.add(Catalog.folder("artists","아티스트"));}
   else if(id.equals("all")){List<MediaItem> songs=Catalog.songs(MusicService.this);for(int i=0;i<songs.size();i+=100)list.add(Catalog.folder("batch:"+i,(i+1)+" - "+Math.min(i+100,songs.size())));if(songs.size()<=100)list=songs;}
   else if(id.startsWith("batch:")){List<MediaItem> songs=Catalog.songs(MusicService.this);int start=Math.min(Integer.parseInt(id.substring(6)),songs.size());list.addAll(songs.subList(start,Math.min(start+100,songs.size())));}
   else if(id.equals("albums")||id.equals("artists")){Set<String> names=new TreeSet<>();for(MediaItem i:Catalog.songs(MusicService.this))names.add(String.valueOf(id.equals("albums")?i.mediaMetadata.albumTitle:i.mediaMetadata.artist));for(String n:names)list.add(Catalog.folder(id+":"+n,n));}
   else if(id.startsWith("albums:")||id.startsWith("artists:")){boolean album=id.startsWith("albums:");String name=id.substring(id.indexOf(':')+1);for(MediaItem i:Catalog.songs(MusicService.this))if(name.equals(String.valueOf(album?i.mediaMetadata.albumTitle:i.mediaMetadata.artist)))list.add(i);}
   long start=(long)page*size;int a=(int)Math.min(list.size(),Math.max(0,start));int b=(int)Math.min(list.size(),(long)a+size);
   return Futures.immediateFuture(LibraryResult.ofItemList(list.subList(a,b),p));
  }
  @Override public ListenableFuture<LibraryResult<MediaItem>> onGetItem(MediaLibrarySession s,MediaSession.ControllerInfo c,String id){
   for(MediaItem i:Catalog.songs(MusicService.this))if(i.mediaId.equals(id))return Futures.immediateFuture(LibraryResult.ofItem(i,null));
   return Futures.immediateFuture(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE));
  }
  @Override public ListenableFuture<List<MediaItem>> onAddMediaItems(MediaSession s,MediaSession.ControllerInfo c,List<MediaItem> requested){
   List<MediaItem> all=Catalog.songs(MusicService.this),out=new ArrayList<>();
   for(MediaItem r:requested){for(MediaItem i:all)if(i.mediaId.equals(r.mediaId)){out.add(i);break;}if(r.requestMetadata.searchQuery!=null && out.isEmpty())out.addAll(Catalog.search(MusicService.this,r.requestMetadata.searchQuery));}
   return Futures.immediateFuture(out);
  }
  @Override public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onSetMediaItems(MediaSession s,MediaSession.ControllerInfo c,List<MediaItem> requested,int start,long pos){
   if(requested.size()==1){List<MediaItem> all=Catalog.songs(MusicService.this);for(int i=0;i<all.size();i++)if(all.get(i).mediaId.equals(requested.get(0).mediaId))return Futures.immediateFuture(new MediaSession.MediaItemsWithStartPosition(all,i,pos));}
   return Futures.transform(onAddMediaItems(s,c,requested),items->new MediaSession.MediaItemsWithStartPosition(items,start,pos),MoreExecutors.directExecutor());
  }
  @Override public ListenableFuture<LibraryResult<Void>> onSearch(MediaLibrarySession s,MediaSession.ControllerInfo c,String q,LibraryParams p){
   s.notifySearchResultChanged(c,q,Catalog.search(MusicService.this,q).size(),p);
   return Futures.immediateFuture(LibraryResult.ofVoid());
  }
  @Override public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetSearchResult(MediaLibrarySession s,MediaSession.ControllerInfo c,String q,int page,int size,LibraryParams p){
   List<MediaItem> list=Catalog.search(MusicService.this,q);int a=(int)Math.min(list.size(),(long)page*size),b=(int)Math.min(list.size(),(long)a+size);return Futures.immediateFuture(LibraryResult.ofItemList(list.subList(a,b),p));
  }
 }
}
