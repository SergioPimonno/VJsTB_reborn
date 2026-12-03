package com.vjstb.ledscheme.deviceatpg;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Process ownership, publication and pipe backpressure: cancellation must close only this export. */
class AtpgVideoExporterTest {
    @TempDir Path temp;
    Path executable;
    @BeforeEach void fixture()throws Exception{executable=Files.writeString(temp.resolve("fake encoder.exe"),"fixture");}
    PatternSequence sequence(){return new PatternSequence(new PatternFrame.Spec(PatternFrame.Pattern.MOVING_BAR,127,63,1,7,3,17),PatternFrame.Budget.DEFAULT,new FrameRate(60000,1001),5);}
    static final class FakeProcess extends Process{
        final CountDownLatch ended=new CountDownLatch(1),writing=new CountDownLatch(1);final AtomicBoolean destroyed=new AtomicBoolean();
        final ByteArrayOutputStream bytes=new ByteArrayOutputStream();final int exit;final InputStream errors;final boolean block;final Runnable finish;
        FakeProcess(int exit,String errors,boolean block,Runnable finish){this.exit=exit;this.errors=new ByteArrayInputStream(errors.getBytes(java.nio.charset.StandardCharsets.UTF_8));this.block=block;this.finish=finish;}
        final OutputStream output=new OutputStream(){
            public void write(int b)throws IOException{write(new byte[]{(byte)b},0,1);}
            public void write(byte[] input,int off,int len)throws IOException{writing.countDown();if(block){try{ended.await();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException();}throw new IOException("Pipe closed");}bytes.write(input,off,len);}
            public void close(){if(!block&&ended.getCount()!=0){try{finish.run();}finally{ended.countDown();}}}
        };
        public OutputStream getOutputStream(){return output;}public InputStream getInputStream(){return InputStream.nullInputStream();}public InputStream getErrorStream(){return errors;}
        public int waitFor()throws InterruptedException{ended.await();return exit;}public boolean waitFor(long timeout,TimeUnit unit)throws InterruptedException{return ended.await(timeout,unit);}
        public int exitValue(){if(isAlive())throw new IllegalThreadStateException();return exit;}public boolean isAlive(){return ended.getCount()!=0;}
        public void destroy(){destroyed.set(true);ended.countDown();}public Process destroyForcibly(){destroy();return this;}
    }
    static void write(Path file,String text){try{Files.writeString(file,text);}catch(IOException e){throw new UncheckedIOException(e);}}
    void noTemporaryFiles()throws Exception{try(var files=Files.list(temp)){assertFalse(files.anyMatch(p->p.getFileName().toString().startsWith(".atpg-video-")));}}
    @Test void commandIsAnArgumentListWithExactRateAndOwnedOutput(){
        var command=AtpgVideoExporter.command(executable,sequence(),temp.resolve("output with spaces.avi"));
        assertEquals(executable.toAbsolutePath().toString(),command.getFirst());assertTrue(command.contains("60000/1001"));assertTrue(command.contains("127x63"));assertTrue(command.contains("rgb24"));assertTrue(command.contains("bgr0"));assertTrue(command.contains("ffv1"));assertEquals("pipe:0",command.get(command.indexOf("-i")+1));
        assertEquals(temp.resolve("output with spaces.avi").toAbsolutePath().toString(),command.getLast());
    }
    @Test void successfulEncoderPublishesOnlyAfterInputAndRetainsExactResult()throws Exception{
        var ref=new AtomicReference<FakeProcess>();var target=temp.resolve("out.avi");var exporter=new AtpgVideoExporter(command->{var p=new FakeProcess(0,"",false,()->{assertFalse(Files.exists(target));write(Path.of(command.getLast()),"encoded");});ref.set(p);return p;});
        var progress=new AtomicLong();var result=exporter.export(executable,sequence(),target,1_000_000,()->false,progress::set);
        assertEquals("encoded",Files.readString(result.file()));assertEquals(5,result.frames());assertEquals(new FrameRate(60000,1001),result.rate());assertEquals(120015,ref.get().bytes.size());assertEquals(5,progress.get());assertFalse(ref.get().destroyed.get());noTemporaryFiles();
    }
    @Test void invalidBudgetExtensionAndExistingTargetNeverStartEncoder()throws Exception{
        var exporter=new AtpgVideoExporter(command->{throw new AssertionError("Unexpected encoder start");});Path existing=Files.writeString(temp.resolve("keep.avi"),"keep");
        assertThrows(FileAlreadyExistsException.class,()->exporter.export(executable,sequence(),existing,1_000_000,()->false,n->{}));
        assertThrows(IllegalArgumentException.class,()->exporter.export(executable,sequence(),temp.resolve("out.mp4"),1_000_000,()->false,n->{}));
        assertThrows(IllegalArgumentException.class,()->exporter.export(executable,sequence(),temp.resolve("out.avi"),1,()->false,n->{}));assertEquals("keep",Files.readString(existing));noTemporaryFiles();
    }
    @Test void targetAppearingDuringEncodeIsPreserved()throws Exception{
        Path target=temp.resolve("race.avi");var exporter=new AtpgVideoExporter(command->new FakeProcess(0,"",false,()->{write(Path.of(command.getLast()),"encoded");write(target,"keep");}));
        assertThrows(FileAlreadyExistsException.class,()->exporter.export(executable,sequence(),target,1_000_000,()->false,n->{}));assertEquals("keep",Files.readString(target));noTemporaryFiles();
    }
    @Test void encoderFailureDrainsBoundedDiagnosticTailAndLeavesNoFinalFile()throws Exception{
        var exporter=new AtpgVideoExporter(command->new FakeProcess(3,"x".repeat(30_000)+"final diagnostic",false,()->{}));Path target=temp.resolve("bad.avi");
        var failure=assertThrows(IOException.class,()->exporter.export(executable,sequence(),target,1_000_000,()->false,n->{}));assertTrue(failure.getMessage().contains("(3)"));assertTrue(failure.getMessage().endsWith("final diagnostic"));assertTrue(failure.getMessage().length()<8300);assertFalse(Files.exists(target));noTemporaryFiles();
    }
    @Test void successfulExitWithEmptyFileIsNotSuccess()throws Exception{
        var exporter=new AtpgVideoExporter(command->new FakeProcess(0,"",false,()->{}));Path target=temp.resolve("empty.avi");
        assertThrows(IOException.class,()->exporter.export(executable,sequence(),target,1_000_000,()->false,n->{}));assertFalse(Files.exists(target));noTemporaryFiles();
    }
    @Test void startupFailureRemovesTemporaryFile()throws Exception{
        var exporter=new AtpgVideoExporter(command->{throw new IOException("Cannot start");});assertThrows(IOException.class,()->exporter.export(executable,sequence(),temp.resolve("start.avi"),1_000_000,()->false,n->{}));noTemporaryFiles();
    }
    @Test void cancellationBreaksBlockedInputPipeByDestroyingOwnedProcess()throws Exception{
        var process=new FakeProcess(1,"",true,()->{});var cancelled=new AtomicBoolean();var exporter=new AtpgVideoExporter(command->process);var executor=Executors.newSingleThreadExecutor();Path target=temp.resolve("cancel.avi");
        try{var future=executor.submit(()->exporter.export(executable,sequence(),target,1_000_000,cancelled::get,n->{}));assertTrue(process.writing.await(2,TimeUnit.SECONDS));cancelled.set(true);
            var failure=assertThrows(ExecutionException.class,()->future.get(3,TimeUnit.SECONDS));assertInstanceOf(CancellationException.class,failure.getCause());assertTrue(process.destroyed.get());assertFalse(process.isAlive());assertFalse(Files.exists(target));noTemporaryFiles();}
        finally{cancelled.set(true);executor.shutdownNow();assertTrue(executor.awaitTermination(3,TimeUnit.SECONDS));}
    }
    @Test void cancelledOrInterruptedBeforeStartCreatesNothing()throws Exception{
        var exporter=new AtpgVideoExporter(command->{throw new AssertionError("Unexpected start");});Path target=temp.resolve("cancel.avi");
        assertThrows(CancellationException.class,()->exporter.export(executable,sequence(),target,1_000_000,()->true,n->{}));
        try{Thread.currentThread().interrupt();assertThrows(InterruptedIOException.class,()->exporter.export(executable,sequence(),target,1_000_000,()->false,n->{}));assertTrue(Thread.currentThread().isInterrupted());}finally{Thread.interrupted();}noTemporaryFiles();
    }
    @Test void progressCallbackFailureClosesEncoderAndDoesNotPublish()throws Exception{
        var process=new FakeProcess(0,"",false,()->{});var exporter=new AtpgVideoExporter(command->process);Path target=temp.resolve("progress.avi");
        assertThrows(IllegalStateException.class,()->exporter.export(executable,sequence(),target,1_000_000,()->false,n->{throw new IllegalStateException("Listener failed");}));assertFalse(process.isAlive());assertFalse(Files.exists(target));noTemporaryFiles();
    }
}
