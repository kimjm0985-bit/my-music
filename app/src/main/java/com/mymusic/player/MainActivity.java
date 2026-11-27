package com.mymusic.player;
import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.text.*;
import androidx.media3.common.*;
import androidx.media3.session.*;
import androidx.media3.session.MediaController;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.*;
public class MainActivity extends Activity {
 private ListenableFuture<MediaController> future;private MediaController player;
 private TextView now;private Button play,shuffle,repeat;private ListView list;private EditText search;private List<MediaItem> visible=new ArrayList<>();
 private final Player.Listener listener=new Player.Listener(){@Override public void onEvents(Player p,Player.Events events){refreshControls();}};
 @Override public void onCreate(Bundle b){
  super.onCreate(b);LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);layout.setPadding(20,48,20,24);
  TextView heading=new TextView(this);heading.setText("My Music");heading.setTextSize(28);layout.addView(heading);
  now=new TextView(this);now.setText("음악을 선택하세요");now.setTextSize(18);layout.addView(now);
  LinearLayout row=new LinearLayout(this);Button prev=button("이전",()->{if(player!=null)player.seekToPreviousMediaItem();});play=button("재생",()->{if(player!=null){if(player.isPlaying())player.pause();else{player.prepare();player.play();}}});Button next=button("다음",()->{if(player!=null)player.seekToNextMediaItem();});row.addView(prev);row.addView(play);row.addView(next);layout.addView(row);
  LinearLayout opts=new LinearLayout(this);shuffle=button("셔플",()->{if(player!=null)player.setShuffleModeEnabled(!player.getShuffleModeEnabled());});repeat=button("반복",()->{if(player!=null)player.setRepeatMode((player.getRepeatMode()+1)%3);});opts.addView(shuffle);opts.addView(repeat);opts.addView(button("새로고침",()->reload()));layout.addView(opts);
  search=new EditText(this);search.setSingleLine(true);search.setHint("곡 · 가수 · 앨범 검색");layout.addView(search);
  list=new ListView(this);layout.addView(list,new LinearLayout.LayoutParams(-1,0,1));setContentView(layout);
  list.setOnItemClickListener((a,v,p,id)->{if(player!=null&&p<visible.size()){player.setMediaItems(new ArrayList<>(visible),p,C.TIME_UNSET);player.prepare();player.play();}});
  search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int before,int count){reload();}public void afterTextChanged(Editable e){}});
  String permission=Build.VERSION.SDK_INT>=33?Manifest.permission.READ_MEDIA_AUDIO:Manifest.permission.READ_EXTERNAL_STORAGE;
  if(checkSelfPermission(permission)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{permission},1);else reload();
  future=new MediaController.Builder(this,new SessionToken(this,new ComponentName(this,MusicService.class))).buildAsync();
  future.addListener(()->{try{player=future.get();player.addListener(listener);refreshControls();}catch(Exception e){now.setText("재생 서비스 연결 실패");}},getMainExecutorCompat());
 }
 private java.util.concurrent.Executor getMainExecutorCompat(){return command->runOnUiThread(command);}
 private Button button(String text,Runnable action){Button b=new Button(this);b.setText(text);b.setOnClickListener(v->action.run());return b;}
 private void reload(){if(search==null)return;visible=Catalog.search(this,search.getText().toString());List<String> names=new ArrayList<>();for(MediaItem i:visible)names.add(i.mediaMetadata.title+"\n"+i.mediaMetadata.artist);list.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,names));if(visible.isEmpty())now.setText("음악 파일이 없거나 접근 권한이 필요합니다.");}
 private void refreshControls(){if(player==null)return;CharSequence title=player.getMediaMetadata().title;if(title!=null)now.setText(title+" · "+player.getMediaMetadata().artist);play.setText(player.isPlaying()?"일시정지":"재생");shuffle.setText(player.getShuffleModeEnabled()?"셔플 켜짐":"셔플 꺼짐");repeat.setText(new String[]{"반복 꺼짐","한 곡 반복","전체 반복"}[player.getRepeatMode()]);}
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);reload();}
 @Override public void onDestroy(){if(player!=null)player.removeListener(listener);if(future!=null)MediaController.releaseFuture(future);super.onDestroy();}
}
