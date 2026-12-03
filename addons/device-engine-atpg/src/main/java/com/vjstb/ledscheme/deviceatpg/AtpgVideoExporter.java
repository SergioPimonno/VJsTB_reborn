package com.vjstb.ledscheme.deviceatpg;

import com.vjstb.ledscheme.service.content.FfmpegTool;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.*;

/** Explicit lossless RGB AVI export. Uses an existing external component; never installs or polls it. */
public final class AtpgVideoExporter {
    public record Result(Path file,long bytes,long frames,FrameRate rate) { }
    @FunctionalInterface interface Starter { Process start(List<String> command)throws IOException; }
    private final Starter starter;
    public AtpgVideoExporter(){this(command->new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).start());}
    AtpgVideoExporter(Starter starter){this.starter=Objects.requireNonNull(starter);}
    public Result exportInstalled(PatternSequence sequence,Path target,long maxRawBytes,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        validate(sequence,target,maxRawBytes,cancelled,progress);
        var tool=FfmpegTool.locate();if(tool==null)throw new FileNotFoundException("FFmpeg component is unavailable");
        return export(tool.ffmpegFile().toPath(),sequence,target,maxRawBytes,cancelled,progress);
    }
    public Result export(Path executable,PatternSequence sequence,Path target,long maxRawBytes,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        Path file=validate(sequence,target,maxRawBytes,cancelled,progress);
        if(executable==null||!Files.isRegularFile(executable))throw new FileNotFoundException("FFmpeg executable is unavailable");
        Path temporary=Files.createTempFile(file.getParent(),".atpg-video-",".avi");
        Process process=null;Thread diagnostics=null,watcher=null;var done=new AtomicBoolean();var tail=new Tail();Thread caller=Thread.currentThread();
        try{
            checkCancelled(cancelled);process=starter.start(command(executable,sequence,temporary));Process owned=process;
            diagnostics=new Thread(()->{try(var input=owned.getErrorStream()){byte[] chunk=new byte[1024];int length;while((length=input.read(chunk))!=-1)tail.append(chunk,length);}catch(IOException ignored){}},"AVE-ATPG-encoder-stderr");diagnostics.setDaemon(true);diagnostics.start();
            watcher=new Thread(()->{
                while(!done.get()&&owned.isAlive()){
                    if(caller.isInterrupted()||cancelled.getAsBoolean()){owned.destroyForcibly();return;}
                    try{Thread.sleep(20);}catch(InterruptedException stopped){return;}
                }
            },"AVE-ATPG-encoder-cancel");watcher.setDaemon(true);watcher.start();
            IOException pipeFailure=null;
            try(var output=new BufferedOutputStream(process.getOutputStream(),64*1024)){
                sequence.writeRgb24(output,maxRawBytes,cancelled,progress);
            }catch(IOException failure){pipeFailure=failure;}
            if(pipeFailure!=null){checkCancelled(cancelled);throw new IOException("Video encoder input failed: "+tail.text(),pipeFailure);}
            int exit;
            try{exit=process.waitFor();diagnostics.join(1000);}
            catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new InterruptedIOException("Video export interrupted");}
            checkCancelled(cancelled);
            if(exit!=0)throw new IOException("Video encoder failed ("+exit+"): "+tail.text());
            long bytes=Files.size(temporary);if(bytes==0)throw new IOException("Video encoder produced an empty file");
            Files.move(temporary,file); // Same-directory publication, no replacement even if another writer races us.
            return new Result(file,bytes,sequence.count(),sequence.rate());
        }finally{
            done.set(true);if(watcher!=null)watcher.interrupt();
            boolean interrupted=Thread.interrupted();
            try{
                if(process!=null){
                    if(process.isAlive())process.destroyForcibly();
                    try{if(!process.waitFor(2,TimeUnit.SECONDS))throw new IOException("Owned video encoder did not stop");}
                    catch(InterruptedException failure){interrupted=true;throw new InterruptedIOException("Interrupted while closing video encoder");}
                    try{process.getOutputStream().close();}catch(IOException ignored){}try{process.getErrorStream().close();}catch(IOException ignored){}try{process.getInputStream().close();}catch(IOException ignored){}
                }
                for(Thread thread:new Thread[]{watcher,diagnostics})if(thread!=null)try{thread.join(1000);}catch(InterruptedException failure){interrupted=true;}
            }finally{try{Files.deleteIfExists(temporary);}finally{if(interrupted)Thread.currentThread().interrupt();}}
        }
    }
    private static Path validate(PatternSequence sequence,Path target,long maxBytes,BooleanSupplier cancelled,LongConsumer progress)throws IOException{
        Objects.requireNonNull(sequence);Objects.requireNonNull(target);Objects.requireNonNull(cancelled);Objects.requireNonNull(progress);checkCancelled(cancelled);
        if(maxBytes<1||sequence.rawBytes().compareTo(java.math.BigInteger.valueOf(maxBytes))>0)throw new IllegalArgumentException("Sequence exceeds the output byte budget");
        Path file=target.toAbsolutePath().normalize();if(file.getFileName()==null||!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".avi"))throw new IllegalArgumentException("Choose an AVI file");
        if(Files.exists(file,LinkOption.NOFOLLOW_LINKS))throw new FileAlreadyExistsException(file.toString());
        if(file.getParent()==null||!Files.isDirectory(file.getParent()))throw new IOException("Output directory must exist");return file;
    }
    static List<String> command(Path executable,PatternSequence sequence,Path temporary){
        var first=sequence.first();return List.of(executable.toAbsolutePath().toString(),"-hide_banner","-loglevel","error","-nostdin","-y",
                "-f","rawvideo","-pixel_format","rgb24","-video_size",first.width()+"x"+first.height(),"-framerate",sequence.rate().expression(),"-i","pipe:0",
                "-an","-frames:v",Long.toString(sequence.count()),"-c:v","ffv1","-level","3","-pix_fmt","bgr0","-threads","1","-f","avi",temporary.toAbsolutePath().toString());
    }
    private static void checkCancelled(BooleanSupplier cancelled)throws InterruptedIOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Video export interrupted");
        if(cancelled.getAsBoolean())throw new CancellationException("Video export cancelled");
    }
    private static final class Tail{
        private final byte[] bytes=new byte[8192];private int next,size;
        synchronized void append(byte[] source,int length){for(int i=0;i<length;i++){bytes[next]=source[i];next=(next+1)%bytes.length;size=Math.min(bytes.length,size+1);}}
        synchronized String text(){byte[] result=new byte[size];for(int i=0;i<size;i++)result[i]=bytes[(next-size+i+bytes.length)%bytes.length];return new String(result,StandardCharsets.UTF_8);}
    }
}
