package com.mymusic.player;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import androidx.media3.common.*;
import java.util.*;
final class Catalog {
 static final String PREFS="music_folders", SELECTED="selected_folders";
 static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREFS,Context.MODE_PRIVATE);}
 // A missing preference means all folders, including newly discovered ones.
 static Set<String> selected(Context c){Set<String> s=prefs(c).getStringSet(SELECTED,null);return s==null?null:new HashSet<>(s);}
 static void saveFolders(Context c,Set<String> s){SharedPreferences.Editor e=prefs(c).edit();if(s==null)e.remove(SELECTED);else e.putStringSet(SELECTED,new HashSet<>(s));e.apply();}
 private static String folderKey(Cursor cur){
  if(Build.VERSION.SDK_INT>=29){
   String path=cur.getString(5),volume=cur.getString(6);
   return (volume==null?"external_primary":volume)+":"+(path==null||path.isEmpty()?"/":path);
  }
  String file=cur.getString(5);int end=file==null?-1:file.lastIndexOf('/');
  return "legacy:"+(end<0?"/":file.substring(0,end+1));
 }
 static String folderLabel(String key){
  int colon=key.indexOf(':');String volume=colon<0?"":key.substring(0,colon),path=colon<0?key:key.substring(colon+1);
  if(volume.equals("legacy"))return path;
  return (volume.equals("external_primary")?"내장 저장공간":volume)+" / "+path;
 }
 private static Cursor query(Context c){
  String[] cols=Build.VERSION.SDK_INT>=29?new String[]{"_id","title","artist","album","_display_name","relative_path","volume_name"}:new String[]{"_id","title","artist","album","_display_name","_data"};
  return c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,cols,null,null,"title COLLATE NOCASE ASC");
 }
 static Map<String,Integer> folders(Context c){
  Map<String,Integer> out=new TreeMap<>();
  try(Cursor cur=query(c)){if(cur!=null)while(cur.moveToNext()){String key=folderKey(cur);out.put(key,out.getOrDefault(key,0)+1);}}
  catch(SecurityException ignored){}
  return out;
 }
 static List<MediaItem> songs(Context c) {
  ArrayList<MediaItem> out=new ArrayList<>();
  Set<String> chosen=selected(c);
  if(chosen!=null&&chosen.isEmpty())return out;
  Uri base=MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
  try(Cursor cur=query(c)){
   if(cur!=null)while(cur.moveToNext()){
    if(chosen!=null&&!chosen.contains(folderKey(cur)))continue;
    String title=cur.getString(1),artist=cur.getString(2),album=cur.getString(3);
    if(title==null||title.isEmpty())title=cur.getString(4);
    Uri uri=ContentUris.withAppendedId(base,cur.getLong(0));
    out.add(new MediaItem.Builder().setMediaId(uri.toString()).setUri(uri)
     .setMediaMetadata(new MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album)
      .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build());
   }
  }catch(SecurityException e){return out;}
  return out;
 }
 static MediaItem folder(String id,String name){
  return new MediaItem.Builder().setMediaId(id).setMediaMetadata(new MediaMetadata.Builder().setTitle(name).setIsBrowsable(true).setIsPlayable(false).setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build()).build();
 }
 static List<MediaItem> search(Context c,String q){
  String s=q==null?"":q.toLowerCase(Locale.ROOT);
  List<MediaItem> result=new ArrayList<>();
  for(MediaItem i:songs(c)){MediaMetadata m=i.mediaMetadata;if((m.title+" "+m.artist+" "+m.albumTitle).toLowerCase(Locale.ROOT).contains(s))result.add(i);}
  return result;
 }
}
