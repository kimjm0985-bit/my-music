package com.mymusic.player;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import androidx.media3.common.*;
import java.util.*;
final class Catalog {
 static List<MediaItem> songs(Context c) {
  ArrayList<MediaItem> out=new ArrayList<>();
  Uri base=MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
  String[] cols={"_id","title","artist","album","_display_name"};
  try(Cursor cur=c.getContentResolver().query(base,cols,null,null,"title COLLATE NOCASE ASC")){
   if(cur!=null)while(cur.moveToNext()){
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
