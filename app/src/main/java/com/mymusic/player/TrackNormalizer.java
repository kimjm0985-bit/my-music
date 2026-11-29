package com.mymusic.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.SystemClock;
import androidx.media3.common.C;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Track RMS estimate with quiet-block gating and sample-peak headroom.
 *  This is not an EBU R128/LUFS measurement. Never modifies the source. */
@UnstableApi
final class TrackNormalizer {
 private static final String CACHE="track_gain_v1";
 private static final double TARGET=0.12589254; // -18 dBFS RMS
 private static final double MAX_GAIN=1.995262; // +6 dB
 private static final double MIN_GAIN=0.12589254; // -18 dB
 private static final double HEADROOM=0.89125094; // -1 dBFS sample peak
 private static final long TIMEOUT_MS=25000;
 static float gain(Context context,String id) {
  Uri uri=Uri.parse(id);
  String key=null;
  try(Cursor cursor=context.getContentResolver().query(uri,new String[]{"_size","date_modified"},null,null,null)){
   if(cursor!=null&&cursor.moveToFirst())key=id+":"+cursor.getLong(0)+":"+cursor.getLong(1);
  }catch(Exception ignored){}
  SharedPreferences cache=context.getSharedPreferences(CACHE,Context.MODE_PRIVATE);
  if(key!=null&&cache.contains(key))return cache.getFloat(key,1f);
  Float value=analyze(context,uri);
  if(value==null)return 1f;
  if(key!=null&&!Thread.currentThread().isInterrupted())cache.edit().putFloat(key,value).apply();
  return value;
 }
 private static Float analyze(Context context,Uri uri){
  MediaExtractor extractor=new MediaExtractor();
  MediaCodec decoder=null;
  boolean started=false;
  long deadline=SystemClock.elapsedRealtime()+TIMEOUT_MS;
  try{
   extractor.setDataSource(context,uri,null);
   MediaFormat format=null;
   String mime=null;
   for(int i=0;i<extractor.getTrackCount();i++){
    MediaFormat candidate=extractor.getTrackFormat(i);
    String type=candidate.getString(MediaFormat.KEY_MIME);
    if(type!=null&&type.startsWith("audio/")){format=candidate;mime=type;extractor.selectTrack(i);break;}
   }
   if(format==null)return null;
   decoder=MediaCodec.createDecoderByType(mime);
   decoder.configure(format,null,null,0);
   decoder.start();started=true;
   int encoding=AudioFormat.ENCODING_PCM_16BIT;
   int sampleRate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE),channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
   Meter meter=new Meter(sampleRate,channels);
   MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
   boolean inputDone=false,outputDone=false;
   while(!outputDone&&!Thread.currentThread().isInterrupted()&&SystemClock.elapsedRealtime()<deadline){
    if(!inputDone){
     int slot=decoder.dequeueInputBuffer(2000);
     if(slot>=0){
      ByteBuffer input=decoder.getInputBuffer(slot);
      if(input==null)return null;
      input.clear();
      int size=extractor.readSampleData(input,0);
      if(size<0){decoder.queueInputBuffer(slot,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true;}
      else{decoder.queueInputBuffer(slot,0,size,Math.max(0,extractor.getSampleTime()),0);extractor.advance();}
     }
    }
    int slot=decoder.dequeueOutputBuffer(info,2000);
    if(slot==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
     MediaFormat output=decoder.getOutputFormat();
     encoding=output.containsKey(MediaFormat.KEY_PCM_ENCODING)?output.getInteger(MediaFormat.KEY_PCM_ENCODING):AudioFormat.ENCODING_PCM_16BIT;
     if(encoding!=AudioFormat.ENCODING_PCM_16BIT&&encoding!=AudioFormat.ENCODING_PCM_FLOAT)return null;
     meter.setFormat(output.getInteger(MediaFormat.KEY_SAMPLE_RATE),output.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
    }else if(slot>=0){
     try{
      ByteBuffer output=decoder.getOutputBuffer(slot);
      if(output!=null&&info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
       output.position(info.offset);output.limit(info.offset+info.size);output.order(ByteOrder.nativeOrder());
       if(encoding==AudioFormat.ENCODING_PCM_FLOAT){while(output.remaining()>=4)meter.add(output.getFloat());}
       else{while(output.remaining()>=2)meter.add(output.getShort()/32768.0);}
      }
      outputDone=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
     }finally{decoder.releaseOutputBuffer(slot,false);}
    }
   }
   if(!outputDone||Thread.currentThread().isInterrupted())return null;
   return meter.result();
  }catch(Exception ignored){return null;}
  finally{
   if(decoder!=null){if(started)try{decoder.stop();}catch(Exception ignored){}try{decoder.release();}catch(Exception ignored){}}
   try{extractor.release();}catch(Exception ignored){}
  }
 }
 private static final class Meter {
  int blockSize,count;
  long totalCount;
  double blockPower,totalPower,peak;
  Meter(int sampleRate,int channels){setFormat(sampleRate,channels);}
  void setFormat(int sampleRate,int channels){finishBlock();blockSize=Math.max(1,sampleRate*Math.max(1,channels)/4);}
  void add(double x){
   if(!Double.isFinite(x))return;
   double abs=Math.abs(x);
   peak=Math.max(peak,abs);blockPower+=x*x;count++;
   if(count>=blockSize)finishBlock();
  }
  void finishBlock(){
   // Ignore very quiet 250-ms blocks to avoid amplifying long silences.
   if(count>0&&blockPower/count>=0.00001){totalPower+=blockPower;totalCount+=count;}
   count=0;blockPower=0;
  }
  float result(){
   finishBlock();
   if(totalCount==0||peak<=0)return 1f;
   double rms=Math.sqrt(totalPower/totalCount);
   double gain=Math.max(MIN_GAIN,Math.min(MAX_GAIN,TARGET/rms));
   gain=Math.min(gain,HEADROOM/peak);
   return (float)Math.max(0.01,gain);
  }
 }
 /** Gain is constant per song; short ramp avoids clicks when analysis arrives. */
 static final class Processor extends BaseAudioProcessor {
  private volatile float target=1f;
  private float current=1f;
  private float increment=0.001f;
  void setGain(float gain){target=Float.isFinite(gain)?Math.max(0.01f,Math.min(2f,gain)):1f;}
  @Override protected AudioProcessor.AudioFormat onConfigure(AudioProcessor.AudioFormat input) throws UnhandledAudioFormatException {
   if(input.encoding!=C.ENCODING_PCM_16BIT)return AudioProcessor.AudioFormat.NOT_SET;
   increment=1f/Math.max(1,input.sampleRate*input.channelCount/10);
   return input;
  }
  @Override public void queueInput(ByteBuffer input){
   int size=input.remaining();
   ByteBuffer out=replaceOutputBuffer(size);
   input.order(ByteOrder.nativeOrder());
   out.order(ByteOrder.nativeOrder());
   float desired=target;
   while(input.remaining()>=2){
    current+=Math.max(-increment,Math.min(increment,desired-current));
    int sample=Math.round(input.getShort()*current);
    out.putShort((short)Math.max(-32768,Math.min(32767,sample)));
   }
   input.position(input.limit());
   out.flip();
  }
  @Override protected void onFlush(){current=target;}
 }
}
