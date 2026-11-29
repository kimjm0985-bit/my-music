package com.mymusic.player;
import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
 private static final int BG=0xff10141b, PANEL=0xff1c2531, TILE=0xff293746, TEXT=0xfff5f7fa, MUTED=0xffa7b5c7, ACCENT=0xff51e2c2;
 private ListenableFuture<MediaController> future;
 private MediaController player;
 private TextView title, artist, play, shuffle, repeat, count, elapsed, duration, folderButton;
 private boolean folderLoading=false;
 private ImageView cover;
 private TextView coverPlaceholder;
 private ListView list;
 private EditText search;
 private SeekBar seek;
 private boolean dragging=false;
 private List<MediaItem> all=new ArrayList<>(), visible=new ArrayList<>();
 private SongAdapter adapter;
 private String artworkId="";
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final Player.Listener listener=new Player.Listener(){@Override public void onEvents(Player p,Player.Events e){refresh();}};
 private final Runnable ticker=new Runnable(){public void run(){updateTime();handler.postDelayed(this,500);}};
 private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private GradientDrawable rounded(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
 private GradientDrawable gradient(int a,int b,int radius){GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{a,b});d.setCornerRadius(dp(radius));return d;}
 private void clickable(View v,int color,int radius,Runnable action){v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),rounded(color,radius),null));v.setOnClickListener(w->action.run());v.setFocusable(true);}
 private TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setFontFeatureSettings("kern");if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;}
 private LinearLayout vertical(){LinearLayout x=new LinearLayout(this);x.setOrientation(LinearLayout.VERTICAL);return x;}
 private LinearLayout horizontal(){LinearLayout x=new LinearLayout(this);x.setOrientation(LinearLayout.HORIZONTAL);x.setGravity(Gravity.CENTER_VERTICAL);return x;}
 private void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(n)));}
 private void widthGap(LinearLayout l,int n){l.addView(new View(this),new LinearLayout.LayoutParams(dp(n),1));}
 private TextView control(String label,String description,int size,int color,int bg,Runnable action){TextView t=text(label,size,color,true);t.setGravity(Gravity.CENTER);t.setContentDescription(description);clickable(t,bg,24,action);return t;}
 private String value(CharSequence s,String fallback){return s==null||s.toString().trim().isEmpty()||s.toString().equals("<unknown>")?fallback:s.toString();}
 @Override public void onCreate(Bundle state){
  super.onCreate(state);
  getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
  getWindow().getDecorView().setSystemUiVisibility(0);
  getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  LinearLayout root=vertical();root.setBackgroundColor(BG);root.setPadding(dp(20),dp(10),dp(20),dp(10));
  root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(dp(20)+i.getSystemWindowInsetLeft(),dp(10)+i.getSystemWindowInsetTop(),dp(20)+i.getSystemWindowInsetRight(),dp(10)+i.getSystemWindowInsetBottom());return i.consumeSystemWindowInsets();});
  LinearLayout top=horizontal();
  TextView mark=text("♫",24,ACCENT,true);mark.setGravity(Gravity.CENTER);mark.setBackground(rounded(TILE,14));top.addView(mark,new LinearLayout.LayoutParams(dp(44),dp(44)));widthGap(top,12);
  LinearLayout brand=vertical();brand.addView(text("MY MUSIC",22,TEXT,true));brand.addView(text("YOUR SOUND. YOUR DRIVE.",10,MUTED,true));top.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
  TextView reload=control("↻","음악 새로고침",24,MUTED,PANEL,()->loadLibrary());top.addView(reload,new LinearLayout.LayoutParams(dp(44),dp(44)));widthGap(top,6);
  TextView settings=control("⚙","재생 설정",22,MUTED,PANEL,()->showPlaybackSettings());top.addView(settings,new LinearLayout.LayoutParams(dp(44),dp(44)));root.addView(top);gap(root,16);
  LinearLayout card=vertical();card.setPadding(dp(16),dp(14),dp(16),dp(12));card.setBackground(gradient(0xff263b48,0xff1a2430,22));
  TextView tag=text("NOW PLAYING",11,ACCENT,true);tag.setLetterSpacing(.12f);card.addView(tag);gap(card,12);
  LinearLayout hero=horizontal();FrameLayout art=new FrameLayout(this);art.setBackground(gradient(0xff36556a,0xff163f3e,14));art.setClipToOutline(true);
  coverPlaceholder=text("♫",43,ACCENT,false);coverPlaceholder.setGravity(Gravity.CENTER);art.addView(coverPlaceholder,new FrameLayout.LayoutParams(-1,-1));
  cover=new ImageView(this);cover.setScaleType(ImageView.ScaleType.CENTER_CROP);art.addView(cover,new FrameLayout.LayoutParams(-1,-1));hero.addView(art,new LinearLayout.LayoutParams(dp(84),dp(84)));widthGap(hero,14);
  LinearLayout details=vertical();title=text("음악을 선택하세요",20,TEXT,true);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);details.addView(title);gap(details,5);artist=text("내 음악 라이브러리",13,MUTED,false);artist.setMaxLines(2);artist.setEllipsize(TextUtils.TruncateAt.END);details.addView(artist);hero.addView(details,new LinearLayout.LayoutParams(0,-2,1));card.addView(hero);gap(card,10);
  seek=new SeekBar(this);seek.setMax(1000);seek.setProgressTintList(ColorStateList.valueOf(ACCENT));seek.setThumbTintList(ColorStateList.valueOf(ACCENT));seek.setProgressBackgroundTintList(ColorStateList.valueOf(0xff48606d));seek.setContentDescription("재생 위치");card.addView(seek,new LinearLayout.LayoutParams(-1,dp(28)));
  seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar b){dragging=true;}public void onProgressChanged(SeekBar b,int p,boolean user){if(user&&player!=null&&player.getDuration()>0)elapsed.setText(time(player.getDuration()*p/1000));}public void onStopTrackingTouch(SeekBar b){if(player!=null&&player.getDuration()>0)player.seekTo(player.getDuration()*b.getProgress()/1000);dragging=false;}});
  LinearLayout times=horizontal();elapsed=text("0:00",11,MUTED,false);duration=text("0:00",11,MUTED,false);times.addView(elapsed,new LinearLayout.LayoutParams(0,-2,1));times.addView(duration);card.addView(times);gap(card,9);
  LinearLayout controls=horizontal();controls.setGravity(Gravity.CENTER);
  shuffle=control("⤨","셔플",23,MUTED,0x00000000,()->{if(player!=null)player.setShuffleModeEnabled(!player.getShuffleModeEnabled());});controls.addView(shuffle,new LinearLayout.LayoutParams(0,dp(48),1));
  TextView previous=control("❮","이전 곡",26,TEXT,0x00000000,()->{if(player!=null)player.seekToPreviousMediaItem();});controls.addView(previous,new LinearLayout.LayoutParams(0,dp(48),1));
  play=control("▶","재생",25,BG,ACCENT,()->{if(player!=null){if(player.isPlaying())player.pause();else if(player.getMediaItemCount()==0&&!visible.isEmpty())playAt(0);else{player.prepare();player.play();}}});play.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44000000),rounded(ACCENT,32),null));controls.addView(play,new LinearLayout.LayoutParams(dp(62),dp(62)));
  TextView next=control("❯","다음 곡",26,TEXT,0x00000000,()->{if(player!=null)player.seekToNextMediaItem();});controls.addView(next,new LinearLayout.LayoutParams(0,dp(48),1));
  repeat=control("↻","반복",23,MUTED,0x00000000,()->{if(player!=null)player.setRepeatMode((player.getRepeatMode()+1)%3);});controls.addView(repeat,new LinearLayout.LayoutParams(0,dp(48),1));card.addView(controls);root.addView(card);gap(root,18);
  LinearLayout header=horizontal();header.addView(text("내 음악",22,TEXT,true),new LinearLayout.LayoutParams(0,-2,1));count=text("0곡",12,MUTED,false);header.addView(count);widthGap(header,10);folderButton=control("폴더","음악 폴더 선택",12,ACCENT,PANEL,()->chooseFolders());folderButton.setPadding(dp(12),0,dp(12),0);header.addView(folderButton,new LinearLayout.LayoutParams(-2,dp(36)));updateFolderButton();root.addView(header);gap(root,9);
  LinearLayout searchBox=horizontal();searchBox.setPadding(dp(12),0,dp(12),0);searchBox.setBackground(rounded(PANEL,14));searchBox.addView(text("⌕",24,MUTED,true));widthGap(searchBox,8);
  search=new EditText(this);search.setSingleLine(true);search.setTextSize(14);search.setTextColor(TEXT);search.setHintTextColor(MUTED);search.setHint("곡, 가수, 앨범 검색");search.setBackgroundColor(ColorCompat.TRANSPARENT);search.setPadding(0,0,0,0);searchBox.addView(search,new LinearLayout.LayoutParams(0,dp(46),1));root.addView(searchBox);gap(root,6);
  list=new ListView(this);list.setDivider(null);list.setCacheColorHint(0);list.setVerticalScrollBarEnabled(false);list.setPadding(0,0,0,dp(8));list.setClipToPadding(false);adapter=new SongAdapter();list.setAdapter(adapter);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
  list.setOnItemClickListener((a,v,p,id)->playAt(p));search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){filter();}public void afterTextChanged(Editable e){}});
  root.setFocusableInTouchMode(true);root.requestFocus();setContentView(root);root.requestApplyInsets();
  String permission=Build.VERSION.SDK_INT>=33?Manifest.permission.READ_MEDIA_AUDIO:Manifest.permission.READ_EXTERNAL_STORAGE;
  if(checkSelfPermission(permission)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{permission},1);else loadLibrary();
  future=new MediaController.Builder(this,new SessionToken(this,new ComponentName(this,MusicService.class))).buildAsync();
  future.addListener(()->{if(isDestroyed())return;try{player=future.get();player.addListener(listener);refresh();
    if(state==null&&getSharedPreferences(MusicService.RESUME_PREFS,MODE_PRIVATE).getBoolean(MusicService.AUTO_RESUME,true)&&player.getCurrentMediaItem()!=null&&!player.getPlayWhenReady()){player.prepare();player.play();}}catch(Exception e){title.setText("재생 서비스 연결 실패");}},this::runOnUiThread);
  handler.post(ticker);
 }
 private void showPlaybackSettings(){
  android.content.SharedPreferences prefs=getSharedPreferences(MusicService.RESUME_PREFS,MODE_PRIVATE);
  boolean[] checked={prefs.getBoolean(MusicService.AUTO_RESUME,true),prefs.getBoolean(MusicService.NORMALIZE,true)};
  new AlertDialog.Builder(this).setTitle("재생 설정")
   .setMultiChoiceItems(new String[]{"앱 실행 시 자동 이어 듣기","곡별 음량 자동 보정"},checked,(dialog,index,value)->checked[index]=value)
   .setNegativeButton("취소",null)
   .setPositiveButton("저장",(dialog,which)->prefs.edit().putBoolean(MusicService.AUTO_RESUME,checked[0]).putBoolean(MusicService.NORMALIZE,checked[1]).apply())
   .show();
 }
 private static class ColorCompat {static final int TRANSPARENT=0;}
 private void loadLibrary(){if(worker.isShutdown())return;count.setText("불러오는 중");worker.execute(()->{List<MediaItem> data=Catalog.songs(this);runOnUiThread(()->{if(!isDestroyed()){all=data;filter();}});});}
 private void updateFolderButton(){
  if(folderButton==null)return;
  Set<String> chosen=Catalog.selected(this);
  folderButton.setText(chosen==null?"전체 폴더":"폴더 "+chosen.size()+"개");
 }
 private void chooseFolders(){
  if(folderLoading||worker.isShutdown())return;
  String permission=Build.VERSION.SDK_INT>=33?Manifest.permission.READ_MEDIA_AUDIO:Manifest.permission.READ_EXTERNAL_STORAGE;
  if(checkSelfPermission(permission)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{permission},1);return;}
  folderLoading=true;folderButton.setEnabled(false);
  worker.execute(()->{
   Map<String,Integer> found=Catalog.folders(this);
   runOnUiThread(()->{
    if(isDestroyed())return;
    folderLoading=false;folderButton.setEnabled(true);
    Set<String> previous=Catalog.selected(this);
    if(found.isEmpty()&&previous==null){new AlertDialog.Builder(this).setTitle("음악 폴더").setMessage("검색된 오디오 폴더가 없습니다. 저장공간에 음악을 추가한 뒤 새로고침하세요.").setPositiveButton("확인",null).show();return;}
    Set<String> keysSet=new TreeSet<>(found.keySet());if(previous!=null)keysSet.addAll(previous);
    List<String> keys=new ArrayList<>(keysSet);String[] labels=new String[keys.size()];boolean[] checked=new boolean[keys.size()];
    for(int i=0;i<keys.size();i++){String key=keys.get(i);labels[i]=Catalog.folderLabel(key)+" ("+found.getOrDefault(key,0)+"곡)";checked[i]=previous==null||previous.contains(key);}
    LinearLayout dialogHeader=vertical();
    dialogHeader.setPadding(dp(20),dp(18),dp(20),dp(8));
    dialogHeader.addView(text("재생할 음악 폴더 선택",20,TEXT,true));
    gap(dialogHeader,12);
    LinearLayout bulk=horizontal();
    Button selectAll=new Button(this);selectAll.setText("전체 선택");
    Button clearAll=new Button(this);clearAll.setText("전체 해제");
    bulk.addView(selectAll,new LinearLayout.LayoutParams(0,-2,1));
    widthGap(bulk,8);
    bulk.addView(clearAll,new LinearLayout.LayoutParams(0,-2,1));
    dialogHeader.addView(bulk);
    TextView selectionCount=text("",12,MUTED,false);dialogHeader.addView(selectionCount);
    Runnable updateCount=()->{int n=0;for(boolean selected:checked)if(selected)n++;selectionCount.setText(n+" / "+keys.size()+"개 폴더 선택");};
    updateCount.run();
    AlertDialog dialog=new AlertDialog.Builder(this).setCustomTitle(dialogHeader)
     .setMultiChoiceItems(labels,checked,(d,index,isChecked)->{checked[index]=isChecked;updateCount.run();})
     .setNegativeButton("취소",null)
     .setPositiveButton("적용",(d,which)->{
      Set<String> chosen=new HashSet<>();
      for(int i=0;i<keys.size();i++)if(checked[i])chosen.add(keys.get(i));
      // All selected means all folders, including folders discovered later.
      applyFolders(!keys.isEmpty()&&chosen.size()==keys.size()?null:chosen);
     }).create();
    dialog.show();
    selectAll.setOnClickListener(v->{Arrays.fill(checked,true);for(int i=0;i<checked.length;i++)dialog.getListView().setItemChecked(i,true);updateCount.run();});
    clearAll.setOnClickListener(v->{Arrays.fill(checked,false);for(int i=0;i<checked.length;i++)dialog.getListView().setItemChecked(i,false);updateCount.run();});
   });
  });
 }
 private void applyFolders(Set<String> chosen){
  if(Objects.equals(Catalog.selected(this),chosen))return;
  Catalog.saveFolders(this,chosen);updateFolderButton();
  all=new ArrayList<>();filter();loadLibrary();
  Toast.makeText(this,"음악 폴더 설정을 저장했습니다",Toast.LENGTH_SHORT).show();
 }
 private void filter(){String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);visible=new ArrayList<>();for(MediaItem i:all){MediaMetadata m=i.mediaMetadata;if((m.title+" "+m.artist+" "+m.albumTitle).toLowerCase(Locale.ROOT).contains(q))visible.add(i);}count.setText(visible.size()+"곡");adapter.notifyDataSetChanged();}
 private void playAt(int p){if(player!=null&&p>=0&&p<visible.size()){player.setMediaItems(new ArrayList<>(visible),p,C.TIME_UNSET);player.prepare();player.play();}}
 private String time(long ms){long sec=Math.max(0,ms)/1000;return String.format(Locale.ROOT,"%d:%02d",sec/60,sec%60);}
 private void updateTime(){if(player==null||dragging)return;long d=player.getDuration(),p=player.getCurrentPosition();elapsed.setText(time(p));duration.setText(d>0?time(d):"0:00");seek.setProgress(d>0?(int)Math.min(1000,1000*p/d):0);seek.setEnabled(d>0);}
 private void refresh(){if(player==null)return;MediaMetadata m=player.getMediaMetadata();MediaItem item=player.getCurrentMediaItem();
  if(item!=null){title.setText(value(m.title,"제목 없음"));artist.setText(value(m.artist,"알 수 없는 아티스트")+" · "+value(m.albumTitle,"내 음악"));loadArtwork(item.mediaId);}
  else{title.setText("음악을 선택하세요");artist.setText("내 음악 라이브러리");artworkId="";cover.setImageDrawable(null);}
  play.setText(player.isPlaying()?"Ⅱ":"▶");play.setContentDescription(player.isPlaying()?"일시정지":"재생");shuffle.setTextColor(player.getShuffleModeEnabled()?ACCENT:MUTED);shuffle.setContentDescription(player.getShuffleModeEnabled()?"셔플 켜짐":"셔플 꺼짐");repeat.setTextColor(player.getRepeatMode()==0?MUTED:ACCENT);repeat.setText(player.getRepeatMode()==1?"↻¹":"↻");repeat.setContentDescription(new String[]{"반복 꺼짐","한 곡 반복","전체 반복"}[player.getRepeatMode()]);updateTime();adapter.notifyDataSetChanged();}
 private void loadArtwork(String id){if(id.equals(artworkId)||worker.isShutdown())return;artworkId=id;cover.setImageDrawable(null);worker.execute(()->{Bitmap bitmap=null;try(MediaMetadataRetriever retriever=new MediaMetadataRetriever()){retriever.setDataSource(this,Uri.parse(id));byte[] bytes=retriever.getEmbeddedPicture();if(bytes!=null){BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>512)o.inSampleSize*=2;o.inJustDecodeBounds=false;bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);}}catch(Exception ignored){}final Bitmap image=bitmap;runOnUiThread(()->{if(!isDestroyed()&&id.equals(artworkId))cover.setImageBitmap(image);});});}
 private class SongAdapter extends BaseAdapter{
  public int getCount(){return visible.size();}public Object getItem(int p){return visible.get(p);}public long getItemId(int p){return p;}
  public View getView(int p,View old,android.view.ViewGroup parent){
   MediaItem item=visible.get(p);boolean selected=player!=null&&player.getCurrentMediaItem()!=null&&item.mediaId.equals(player.getCurrentMediaItem().mediaId);
   LinearLayout row=horizontal();row.setPadding(dp(7),dp(8),dp(7),dp(8));if(selected)row.setBackground(rounded(0xff203a39,12));
   TextView icon=text(selected?"▮▮":"♫",19,selected?ACCENT:MUTED,true);icon.setGravity(Gravity.CENTER);icon.setBackground(rounded(TILE,10));row.addView(icon,new LinearLayout.LayoutParams(dp(44),dp(44)));widthGap(row,12);
   LinearLayout meta=vertical();TextView name=text(value(item.mediaMetadata.title,"제목 없음"),15,selected?ACCENT:TEXT,true);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);meta.addView(name);gap(meta,4);TextView sub=text(value(item.mediaMetadata.artist,"알 수 없는 아티스트"),12,MUTED,false);sub.setSingleLine(true);sub.setEllipsize(TextUtils.TruncateAt.END);meta.addView(sub);row.addView(meta,new LinearLayout.LayoutParams(0,-2,1));widthGap(row,8);
   TextView arrow=text(selected?"●":"›",19,selected?ACCENT:MUTED,false);arrow.setGravity(Gravity.CENTER);row.addView(arrow,new LinearLayout.LayoutParams(dp(24),dp(40)));return row;
  }
 }
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);loadLibrary();}
 @Override public void onDestroy(){handler.removeCallbacks(ticker);worker.shutdownNow();if(player!=null)player.removeListener(listener);if(future!=null)MediaController.releaseFuture(future);super.onDestroy();}
}
