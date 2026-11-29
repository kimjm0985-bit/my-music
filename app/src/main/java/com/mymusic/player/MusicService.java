package com.mymusic.player;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.Context;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONException;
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
 static final String RESUME_PREFS="playback_resume", AUTO_RESUME="auto_resume";
 private SharedPreferences resumePrefs;
 static final String NORMALIZE="normalize_volume";
 private final TrackNormalizer.Processor gainProcessor=new TrackNormalizer.Processor();
 private final ExecutorService analyzer=Executors.newSingleThreadExecutor();
 private Future<?> analysis;
 private int analysisGeneration;
 private String gainTrack="";
 private final SharedPreferences.OnSharedPreferenceChangeListener normalizeListener=(prefs,key)->{if(NORMALIZE.equals(key))updateNormalization(true);};
 private void updateNormalization(boolean force){
  if(player==null||resumePrefs==null)return;
  MediaItem item=player.getCurrentMediaItem();
  String id=item==null?"":item.mediaId;
  if(!force&&id.equals(gainTrack))return;
  gainTrack=id;
  int generation=++analysisGeneration;
  if(analysis!=null)analysis.cancel(true);
  gainProcessor.setGain(1f);
  if(id.isEmpty()||!resumePrefs.getBoolean(NORMALIZE,true)||analyzer.isShutdown())return;
  analysis=analyzer.submit(()->{
   float gain=TrackNormalizer.gain(this,id);
   if(Thread.currentThread().isInterrupted())return;
   handler.post(()->{
    if(generation==analysisGeneration&&resumePrefs.getBoolean(NORMALIZE,true))gainProcessor.setGain(gain);
   });
  });
 }
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final Runnable resumeTicker=new Runnable(){public void run(){savePlayback(false,false);handler.postDelayed(this,1000);}};
 private final Player.Listener resumeListener=new Player.Listener(){
  @Override public void onEvents(Player p,Player.Events events){
   boolean queueChanged=events.contains(Player.EVENT_TIMELINE_CHANGED);
   if(queueChanged||events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION))updateNormalization(false);
   if(queueChanged||events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)||events.contains(Player.EVENT_POSITION_DISCONTINUITY)||events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)||events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)||events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)||events.contains(Player.EVENT_REPEAT_MODE_CHANGED)){
    savePlayback(queueChanged,false);
   }
  }
 };
 private final SharedPreferences.OnSharedPreferenceChangeListener folderListener=(prefs,key)->{if(Catalog.SELECTED.equals(key))onFoldersChanged();};
 @Override public void onCreate(){
  super.onCreate();
  DefaultRenderersFactory renderers=new DefaultRenderersFactory(this){
   @Override protected AudioSink buildAudioSink(Context context,boolean enableFloatOutput,boolean enableAudioTrackPlaybackParams){
    return new DefaultAudioSink.Builder(context).setEnableFloatOutput(false)
     .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
     .setAudioProcessors(new AudioProcessor[]{gainProcessor}).build();
   }
  };
  player=new ExoPlayer.Builder(this,renderers).build();
  player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),true);
  player.setHandleAudioBecomingNoisy(true);
  PendingIntent pi=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  session=new MediaLibrarySession.Builder(this,player,new Callback()).setSessionActivity(pi).build();
  folderPrefs=Catalog.prefs(this);folderPrefs.registerOnSharedPreferenceChangeListener(folderListener);
  resumePrefs=getSharedPreferences(RESUME_PREFS,MODE_PRIVATE);
  restorePlayback();
  resumePrefs.registerOnSharedPreferenceChangeListener(normalizeListener);
  player.addListener(resumeListener);
  updateNormalization(true);
  handler.postDelayed(resumeTicker,1000);
 }
 private void restorePlayback(){
  String id=resumePrefs.getString("song","");
  if(id.isEmpty())return;
  List<MediaItem> catalog=Catalog.songs(this);
  Map<String,MediaItem> byId=new HashMap<>();
  for(MediaItem item:catalog)byId.put(item.mediaId,item);
  if(!byId.containsKey(id))return; // Removed files or excluded folders must not autoplay.
  List<MediaItem> queue=new ArrayList<>();
  try{
   JSONArray saved=new JSONArray(resumePrefs.getString("queue","[]"));
   for(int i=0;i<saved.length();i++){MediaItem item=byId.get(saved.getString(i));if(item!=null)queue.add(item);}
  }catch(JSONException ignored){}
  int index=-1;
  for(int i=0;i<queue.size();i++)if(queue.get(i).mediaId.equals(id)){index=i;break;}
  if(index<0){
   queue=new ArrayList<>(catalog);
   for(int i=0;i<queue.size();i++)if(queue.get(i).mediaId.equals(id)){index=i;break;}
  }
  if(index<0)return;
  player.setMediaItems(queue,index,Math.max(0,resumePrefs.getLong("position",0)));
  player.setShuffleModeEnabled(resumePrefs.getBoolean("shuffle",false));
  player.setRepeatMode(Math.max(0,Math.min(2,resumePrefs.getInt("repeat",0))));
  // Keep background service startup silent. The phone activity or car's Play command starts playback.
  player.prepare();
 }
 private void savePlayback(boolean queueChanged,boolean sync){
  if(player==null||resumePrefs==null)return;
  MediaItem item=player.getCurrentMediaItem();
  if(item==null)return;
  long pos=player.getPlaybackState()==Player.STATE_ENDED?0:Math.max(0,player.getCurrentPosition());
  SharedPreferences.Editor editor=resumePrefs.edit();
  boolean changed=false;
  if(!item.mediaId.equals(resumePrefs.getString("song",""))){editor.putString("song",item.mediaId);changed=true;}
  if(pos!=resumePrefs.getLong("position",-1)){editor.putLong("position",pos);changed=true;}
  if(player.getShuffleModeEnabled()!=resumePrefs.getBoolean("shuffle",false)){editor.putBoolean("shuffle",player.getShuffleModeEnabled());changed=true;}
  if(player.getRepeatMode()!=resumePrefs.getInt("repeat",0)){editor.putInt("repeat",player.getRepeatMode());changed=true;}
  if(queueChanged||!resumePrefs.contains("queue")){
   JSONArray ids=new JSONArray();
   for(int i=0;i<player.getMediaItemCount();i++)ids.put(player.getMediaItemAt(i).mediaId);
   String queue=ids.toString();
   if(!queue.equals(resumePrefs.getString("queue",""))){editor.putString("queue",queue);changed=true;}
  }
  if(sync)editor.commit();else if(changed)editor.apply();
 }
 @Override public void onTaskRemoved(Intent rootIntent){savePlayback(true,true);super.onTaskRemoved(rootIntent);}
 @Override public MediaLibrarySession onGetSession(MediaSession.ControllerInfo c){return session;}
 private void onFoldersChanged(){
  if(player==null||session==null)return;
  player.pause();player.clearMediaItems();
  if(resumePrefs!=null)resumePrefs.edit().remove("song").remove("position").remove("queue").apply();
  List<MediaItem> songs=Catalog.songs(this);Set<String> albums=new HashSet<>(),artists=new HashSet<>();
  for(MediaItem i:songs){albums.add(String.valueOf(i.mediaMetadata.albumTitle));artists.add(String.valueOf(i.mediaMetadata.artist));}
  session.notifyChildrenChanged("root",3,null);
  session.notifyChildrenChanged("all",songs.size()<=100?songs.size():(songs.size()+99)/100,null);
  session.notifyChildrenChanged("albums",albums.size(),null);
  session.notifyChildrenChanged("artists",artists.size(),null);
 }
 @Override public void onDestroy(){analysisGeneration++;if(analysis!=null)analysis.cancel(true);analyzer.shutdownNow();if(resumePrefs!=null)resumePrefs.unregisterOnSharedPreferenceChangeListener(normalizeListener);handler.removeCallbacks(resumeTicker);savePlayback(true,true);if(folderPrefs!=null)folderPrefs.unregisterOnSharedPreferenceChangeListener(folderListener);if(player!=null)player.removeListener(resumeListener);if(session!=null)session.release();if(player!=null)player.release();super.onDestroy();}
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
