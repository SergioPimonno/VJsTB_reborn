package com.vjstb.ledscheme.blackbox;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class JournalStoreTest {
    @TempDir Path temp;
    static JournalRecord record(String project,String device,String port,String kind,long elapsed,String time){return new JournalRecord("run",elapsed,time,project,"scene",device,port,kind,null,"unknown",null,null,"unknown","{\"value\":false,\"count\":0}");}
    static JournalRecord record(long elapsed){return record("p","d","p16","change",elapsed,"2026-12-04T00:00:00Z");}
    static JournalStore.Policy small(){return new JournalStore.Policy(256*1024,1024*1024,3);}
    @Test void constructionAndEmptyHistoryHaveNoDiskOrDriverSideEffects()throws Exception{
        var path=temp.resolve("journal");try(var store=new JournalStore(path,small())){
            assertFalse(Files.exists(path));assertTrue(store.query(JournalStore.Filter.all(),Long.MAX_VALUE,100).isEmpty());assertFalse(Files.exists(path));
        }
    }
    @Test void reopenPreservesOrderingDespiteClockReversalAndFiltersByExactIds()throws Exception{
        var path=temp.resolve("journal");
        try(var store=new JournalStore(path,JournalStore.Policy.defaults())){
            store.append(List.of(record(1),record("p","other",null,"snapshot",2,"2026-12-03T00:00:00Z"),record(3)));
            var rows=store.query(new JournalStore.Filter("p","scene","d","p16","change"),Long.MAX_VALUE,100);
            assertEquals(List.of(3L,1L),rows.stream().map(JournalStore.Entry::sequence).toList());
            assertEquals(List.of(3L,2L,1L),store.query(JournalStore.Filter.all(),Long.MAX_VALUE,100).stream().map(JournalStore.Entry::sequence).toList());
        }
        try(var store=new JournalStore(path,JournalStore.Policy.defaults())){
            assertEquals(4,store.append(List.of(record(4))).getFirst().sequence());
            assertEquals(2,store.query(JournalStore.Filter.all(),3,100).size());
        }
    }
    @Test void rotationBoundsOwnedFilesAndNeverDeletesUnrelatedFiles()throws Exception{
        var path=temp.resolve("journal");Files.createDirectories(path);var unrelated=path.resolve("notes.txt");Files.writeString(unrelated,"keep");
        try(var store=new JournalStore(path,small())){
            for(int i=0;i<20;i++)store.append(List.of(record(i)));
            assertTrue(store.bytes()<=small().diskBytes());
            assertEquals(List.of(20L,19L,18L,17L,16L),store.query(JournalStore.Filter.all(),Long.MAX_VALUE,100).stream().map(JournalStore.Entry::sequence).toList());
            try(var files=Files.list(path)){assertEquals(2,files.filter(p->p.getFileName().toString().endsWith(".sqlite")).count());}
        }
        assertEquals("keep",Files.readString(unrelated));
    }
    @Test void exclusiveWriterIsReleasedAndReadOnlyHistoryDoesNotRotate()throws Exception{
        var path=temp.resolve("journal");try(var first=new JournalStore(path,small())){
            first.append(List.of(record(1)));
            try(var second=new JournalStore(path,small())){assertThrows(java.io.IOException.class,second::open);}
            try(var reader=new JournalStore(path,small())){assertEquals(1,reader.query(JournalStore.Filter.all(),Long.MAX_VALUE,10).size());}
        }
        try(var next=new JournalStore(path,small())){assertEquals(2,next.append(List.of(record(2))).getFirst().sequence());}
    }
    @Test void emptySegmentFromInterruptedRotationDoesNotResetSequence()throws Exception{
        var path=temp.resolve("journal");try(var store=new JournalStore(path,small())){store.append(List.of(record(1),record(2)));}
        Files.createFile(path.resolve("segment-0000000000000002.sqlite"));
        try(var store=new JournalStore(path,small())){assertEquals(3,store.append(List.of(record(3))).getFirst().sequence());}
    }
    @Test void corruptOrForeignDatabaseIsNotRecreatedOrOverwritten()throws Exception{
        var path=temp.resolve("journal");Files.createDirectories(path);var db=path.resolve("segment-0000000000000001.sqlite");Files.writeString(db,"corrupt");var before=Files.readAllBytes(db);
        try(var store=new JournalStore(path,small())){assertThrows(SQLException.class,store::open);}
        assertArrayEquals(before,Files.readAllBytes(db));
    }
    @Test void limitsRejectOversizedBatchesAndInvalidTimeWithoutWriting()throws Exception{
        var path=temp.resolve("journal");try(var store=new JournalStore(path,small())){
            assertThrows(IllegalArgumentException.class,()->store.append(Collections.nCopies(257,record(1))));assertFalse(Files.exists(path));
        }
        assertThrows(IllegalArgumentException.class,()->record(-1));assertThrows(IllegalArgumentException.class,()->record("p","d",null,"change",0,"yesterday"));
        assertThrows(IllegalArgumentException.class,()->new JournalRecord("r",0,Instant.now().toString(),null,null,null,null,"incident",null,"unknown",null,null,"unknown","{\"s\":\""+"a".repeat(65536)+"\"}"));
    }
    @Test void databaseConstraintFailureRollsBackWholeBatchAndLeavesReadableHistory()throws Exception{
        var path=temp.resolve("journal");try(var store=new JournalStore(path,small())){
            store.append(List.of(record(1)));var field=JournalStore.class.getDeclaredField("active");field.setAccessible(true);var connection=(Connection)field.get(store);
            try(var statement=connection.createStatement()){statement.execute("CREATE TRIGGER reject_event BEFORE INSERT ON events BEGIN SELECT RAISE(ABORT,'storage fault'); END");}
            assertThrows(SQLException.class,()->store.append(List.of(record(2),record(3))));
            assertEquals(List.of(1L),store.query(JournalStore.Filter.all(),Long.MAX_VALUE,10).stream().map(JournalStore.Entry::sequence).toList());
        }
    }
    @Test void sqliteFullRollsBackThenRotatesWithoutDuplicateCommittedRows()throws Exception{
        var path=temp.resolve("journal");try(var store=new JournalStore(path,small())){
            store.append(List.of(record(1)));var field=JournalStore.class.getDeclaredField("active");field.setAccessible(true);var connection=(Connection)field.get(store);
            try(var statement=connection.createStatement();var pages=statement.executeQuery("PRAGMA page_count")){pages.next();int size=pages.getInt(1);
                try(var limit=connection.createStatement()){limit.execute("PRAGMA max_page_count="+size);}}
            var large=new JournalRecord("run",2,Instant.now().toString(),"p","scene","d",null,"snapshot",null,"unknown",null,null,"unknown","{\"data\":\""+"a".repeat(60_000)+"\"}");
            assertEquals(2,store.append(List.of(large)).getFirst().sequence());
            assertEquals(List.of(2L,1L),store.query(JournalStore.Filter.all(),Long.MAX_VALUE,100).stream().map(JournalStore.Entry::sequence).toList());
        }
    }
    @Test void abruptOwnedProcessExitRecoversCommittedHistoryAndRollsBackPendingTransaction()throws Exception{
        var path=temp.resolve("journal");var executable=Path.of(System.getProperty("java.home"),"bin","java.exe");if(!Files.exists(executable))executable=executable.resolveSibling("java");
        var process=new ProcessBuilder(executable.toString(),"-cp",System.getProperty("java.class.path"),CrashWriter.class.getName(),path.toString()).redirectErrorStream(true).redirectOutput(temp.resolve("crash.log").toFile()).start();
        try{assertTrue(process.waitFor(15,java.util.concurrent.TimeUnit.SECONDS));assertEquals(17,process.exitValue(),Files.readString(temp.resolve("crash.log")));}
        finally{if(process.isAlive())process.destroyForcibly().waitFor();}
        try(var store=new JournalStore(path,small())){
            store.open();var rows=store.query(JournalStore.Filter.all(),Long.MAX_VALUE,100);assertEquals(1,rows.size());assertEquals(1,rows.getFirst().sequence());
            assertTrue(rows.getFirst().record().payload().contains("false"));assertEquals(2,store.append(List.of(record(2))).getFirst().sequence());
        }
    }
    public static final class CrashWriter {
        public static void main(String[] args)throws Exception{
            var store=new JournalStore(Path.of(args[0]),small());store.append(List.of(record(1)));
            var field=JournalStore.class.getDeclaredField("active");field.setAccessible(true);var connection=(Connection)field.get(store);
            try(var statement=connection.createStatement()){statement.execute("PRAGMA cache_size=1");}
            connection.setAutoCommit(false);
            try(var statement=connection.prepareStatement("UPDATE events SET payload=? WHERE seq=1")){statement.setString(1,"{\"uncommitted\":\""+"x".repeat(60_000)+"\"}");statement.executeUpdate();}
            Runtime.getRuntime().halt(17);
        }
    }
}
