package com.vjstb.ledscheme.blackbox;

import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Single-worker SQLite journal. Construction is passive. Only owned, numbered files rotate.
 * Rollback journals have reserved disk space; no WAL can grow behind the retention policy. */
public final class JournalStore implements AutoCloseable {
    public record Policy(long segmentBytes,long diskBytes,int maxRowsPerSegment){
        public Policy{
            if(segmentBytes<256*1024||segmentBytes>16L*1024*1024||segmentBytes%4096!=0||diskBytes<segmentBytes*4||diskBytes>8L*1024*1024*1024||
                    diskBytes/segmentBytes>512||maxRowsPerSegment<1||maxRowsPerSegment>1_000_000)throw new IllegalArgumentException("Invalid journal limits");
        }
        public int retainedSegments(){return (int)(diskBytes/segmentBytes)-2;}
        public static Policy defaults(){return new Policy(8L*1024*1024,128L*1024*1024,20_000);}
    }
    public record Filter(String projectId,String sceneId,String deviceId,String portId,String kind){public static Filter all(){return new Filter(null,null,null,null,null);}}
    public record Entry(long sequence,JournalRecord record){}
    private static final int APPLICATION_ID=0x41564242;
    private static final String COLUMNS="seq,run_id,elapsed_ns,recorded_at,project_id,scene_id,device_id,port_id,kind,field_id,quality,received_at,device_time,time_quality,payload";
    private final Path directory;
    private final Policy policy;
    private FileChannel lockChannel;
    private FileLock lock;
    private Connection active;
    private Path activePath;
    private long sequence,segment;
    private int rows;
    private boolean closed;
    private Thread owner;
    public JournalStore(Path directory,Policy policy){this.directory=directory.toAbsolutePath().normalize();this.policy=Objects.requireNonNull(policy);}
    public Path directory(){return directory;}
    public Policy policy(){return policy;}
    private void worker(){
        if(closed)throw new IllegalStateException("Journal closed");
        if(javax.swing.SwingUtilities.isEventDispatchThread())throw new IllegalStateException("Journal IO on EDT");
        if(owner==null)owner=Thread.currentThread();else if(owner!=Thread.currentThread())throw new IllegalStateException("Journal has one owner thread");
    }
    /** Opens and recovers existing segments, or explicitly creates a recording directory. */
    public void open()throws IOException,SQLException{
        worker();if(active!=null)return;
        if(Files.isSymbolicLink(directory))throw new IOException("Journal directory is a link");
        Files.createDirectories(directory);
        try{
            Path lockPath=directory.resolve("recording.lock");if(Files.isSymbolicLink(lockPath))throw new IOException("Journal lock is a link");
            lockChannel=FileChannel.open(lockPath,StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
            try{lock=lockChannel.tryLock();}catch(OverlappingFileLockException busy){throw new IOException("Journal is already open",busy);}
            if(lock==null)throw new IOException("Journal is already open");
            var paths=segments();
            if(paths.isEmpty()){segment=1;activePath=path(segment);Files.createFile(activePath);}
            else{
                activePath=paths.getLast();segment=number(activePath);
                // A crash between creating a segment and its first transaction must not reset seq.
                for(int i=paths.size()-1;i>=0&&sequence==0;i--)if(Files.size(paths.get(i))>0){try(var connection=connect(paths.get(i))){validate(connection);sequence=scalar(connection,"SELECT COALESCE(MAX(seq),0) FROM events");}}
            }
            boolean fresh=Files.size(activePath)==0;active=connect(activePath);initialize(active,fresh);rows=(int)scalar(active,"SELECT count(*) FROM events");
            trim();
        }catch(IOException|SQLException|RuntimeException failure){try{cleanup();}catch(IOException cleanup){failure.addSuppressed(cleanup);}throw failure;}
    }
    private Connection connect(Path path)throws SQLException{
        return connect(path,false);
    }
    private Connection connect(Path path,boolean readOnly)throws SQLException{
        SqliteVersion.initialize();
        // Direct connection avoids DriverManager discovery of unrelated application drivers.
        var config=new org.sqlite.SQLiteConfig();config.setReadOnly(readOnly);config.setBusyTimeout(1000);
        try{return org.sqlite.JDBC.createConnection("jdbc:sqlite:"+path,config.toProperties());}
        finally{
            // JDBC's initializer registers a global driver; never pin an optional package's loader.
            for(var drivers=DriverManager.getDrivers();drivers.hasMoreElements();){var driver=drivers.nextElement();
                if(driver.getClass().getName().equals("org.sqlite.JDBC")&&driver.getClass().getClassLoader()==JournalStore.class.getClassLoader())DriverManager.deregisterDriver(driver);}
        }
    }
    /** Xerial 3.54.1.0 VersionHolder leaves its cached pom.properties stream open.
     * Close that exact private resource's cached JarFile after the one-time version read.
     * This uses public APIs, changes no global URL caching settings, and does not close
     * the class loader's separate class-path JarFile or any unrelated JDBC runtime. */
    private static final class SqliteVersion {
        private static final SQLException FAILURE=initializeVersion();
        static void initialize()throws SQLException{if(FAILURE!=null)throw FAILURE;}
        private static SQLException initializeVersion(){
            try{
                var resource=org.sqlite.SQLiteJDBCLoader.class.getResource("/META-INF/maven/org.xerial/sqlite-jdbc/pom.properties");
                if(resource!=null&&resource.openConnection() instanceof java.net.JarURLConnection connection){
                    // VersionHolder opens the identical URL through the shared JarURLConnection cache.
                    try(var cached=connection.getJarFile()){org.sqlite.SQLiteJDBCLoader.getVersion();}
                }else org.sqlite.SQLiteJDBCLoader.getVersion();
                return null;
            }catch(IOException failure){return new SQLException("Cannot initialize private SQLite metadata",failure);}
        }
    }
    private void initialize(Connection connection,boolean fresh)throws SQLException{
        if(!fresh)validate(connection);
        execute(connection,"PRAGMA busy_timeout=1000");execute(connection,"PRAGMA page_size=4096");
        execute(connection,"PRAGMA journal_mode=DELETE");execute(connection,"PRAGMA synchronous=EXTRA");
        execute(connection,"PRAGMA journal_size_limit=0");execute(connection,"PRAGMA temp_store=MEMORY");
        execute(connection,"PRAGMA cache_size=-2048");
        long limit=scalar(connection,"PRAGMA max_page_count="+(policy.segmentBytes()/4096));
        if(limit>policy.segmentBytes()/4096)throw new SQLException("Existing journal exceeds configured segment bound");
        if(fresh){
            connection.setAutoCommit(false);
            try{
                execute(connection,"CREATE TABLE events(seq INTEGER PRIMARY KEY,run_id TEXT NOT NULL,elapsed_ns INTEGER NOT NULL,recorded_at TEXT NOT NULL,project_id TEXT,scene_id TEXT,device_id TEXT,port_id TEXT,kind TEXT NOT NULL,field_id TEXT,quality TEXT NOT NULL,received_at TEXT,device_time TEXT,time_quality TEXT NOT NULL,payload TEXT NOT NULL)");
                execute(connection,"CREATE INDEX event_scope ON events(project_id,scene_id,seq)");
                execute(connection,"CREATE INDEX event_device ON events(device_id,port_id,seq)");
                execute(connection,"PRAGMA application_id="+APPLICATION_ID);execute(connection,"PRAGMA user_version=1");connection.commit();
            }catch(SQLException failure){connection.rollback();throw failure;}finally{connection.setAutoCommit(true);}
        }
        validate(connection);
    }
    private static void validate(Connection connection)throws SQLException{
        if(scalar(connection,"PRAGMA application_id")!=APPLICATION_ID||scalar(connection,"PRAGMA user_version")!=1)throw new SQLException("Unrecognized journal schema");
        try(var statement=connection.createStatement();var result=statement.executeQuery("PRAGMA quick_check(1)")){
            if(!result.next()||!result.getString(1).equals("ok"))throw new SQLException("Journal integrity check failed");
        }
    }
    public List<Entry> append(List<JournalRecord> records)throws IOException,SQLException{
        worker();if(records.isEmpty())return List.of();if(records.size()>256)throw new IllegalArgumentException("Journal batch exceeds bound");
        long bytes=0;for(var record:records)bytes+=Objects.requireNonNull(record).payload().getBytes(java.nio.charset.StandardCharsets.UTF_8).length+2048;
        if(bytes>policy.segmentBytes()/2)throw new IllegalArgumentException("Journal batch exceeds segment reservation");
        open();
        if(rows>0&&(rows+records.size()>policy.maxRowsPerSegment()||Files.size(activePath)+bytes>policy.segmentBytes()*3/4))rotate();
        try{return transaction(records);}catch(SQLException full){
            // max_page_count exhaustion rotates once; genuine disk-full remains an explicit failure.
            if((full.getErrorCode()&255)!=13||rows==0)throw full;
            rotate();return transaction(records);
        }
    }
    private List<Entry> transaction(List<JournalRecord> records)throws SQLException{
        long next=sequence;var written=new ArrayList<Entry>();active.setAutoCommit(false);Exception primary=null;
        try(var statement=active.prepareStatement("INSERT INTO events("+COLUMNS+") VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")){
            for(var r:records){
                next=Math.addExact(next,1);statement.setLong(1,next);statement.setString(2,r.runId());statement.setLong(3,r.elapsedNanos());
                statement.setString(4,r.recordedAt());statement.setString(5,r.projectId());statement.setString(6,r.sceneId());statement.setString(7,r.deviceId());statement.setString(8,r.portId());
                statement.setString(9,r.kind());statement.setString(10,r.fieldId());statement.setString(11,r.quality());statement.setString(12,r.receivedAt());statement.setString(13,r.deviceTime());
                statement.setString(14,r.timeQuality());statement.setString(15,r.payload());statement.addBatch();written.add(new Entry(next,r));
            }
            statement.executeBatch();active.commit();sequence=next;rows+=records.size();return List.copyOf(written);
        }catch(SQLException|RuntimeException failure){primary=failure;try{active.rollback();}catch(SQLException rollback){failure.addSuppressed(rollback);}throw failure;}
        finally{
            // SQLITE_FULL may auto-rollback. Do not mask it with a secondary "no transaction" error.
            try{active.setAutoCommit(true);}catch(SQLException reset){if(primary!=null)primary.addSuppressed(reset);else throw reset;}
        }
    }
    private void rotate()throws IOException,SQLException{
        active.close();active=null;segment=Math.addExact(segment,1);activePath=path(segment);
        // Trim before allocating the next segment, preserving space for its rollback journal.
        trimTo(policy.retainedSegments()-1);Files.createFile(activePath);active=connect(activePath);initialize(active,true);rows=0;
    }
    private void trim()throws IOException{trimTo(policy.retainedSegments());}
    private void trimTo(int count)throws IOException{
        var files=segments();for(int i=0;i<files.size()-count;i++){
            var file=files.get(i);if(file.equals(activePath)&&active!=null)throw new IOException("Cannot rotate active segment");
            Path journal=file.resolveSibling(file.getFileName()+"-journal");
            if(Files.exists(journal))throw new IOException("Archived journal requires recovery before rotation");
            Files.delete(file);
        }
    }
    public List<Entry> query(Filter filter,long beforeExclusive,int limit)throws IOException,SQLException{
        worker();Objects.requireNonNull(filter);if(limit<1||limit>1000||beforeExclusive<1)throw new IllegalArgumentException("Invalid query bound");
        if(!Files.exists(directory))return List.of();var result=new ArrayList<Entry>();var files=segments();
        for(int i=files.size()-1;i>=0&&result.size()<limit;i--){
            Path file=files.get(i);if(Files.size(file)==0)continue;Connection connection=file.equals(activePath)&&active!=null?active:connect(file,true);
            try{
                if(connection!=active)validate(connection);
                String sql="SELECT "+COLUMNS+" FROM events WHERE seq<?";var values=new ArrayList<String>();
                String[] columns={"project_id","scene_id","device_id","port_id","kind"};String[] filters={filter.projectId(),filter.sceneId(),filter.deviceId(),filter.portId(),filter.kind()};
                for(int n=0;n<columns.length;n++)if(filters[n]!=null){sql+=" AND "+columns[n]+"=?";values.add(filters[n]);}
                sql+=" ORDER BY seq DESC LIMIT ?";
                try(var statement=connection.prepareStatement(sql)){
                    statement.setLong(1,beforeExclusive);int index=2;for(var value:values)statement.setString(index++,value);statement.setInt(index,limit-result.size());
                    try(var records=statement.executeQuery()){while(records.next())result.add(entry(records));}
                }
            }finally{if(connection!=active)connection.close();}
        }
        return List.copyOf(result);
    }
    public long bytes()throws IOException{worker();if(!Files.exists(directory))return 0;long sum=0;try(var stream=Files.newDirectoryStream(directory)){for(var file:stream)if(Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))sum=Math.addExact(sum,Files.size(file));}return sum;}
    private List<Path> segments()throws IOException{
        var result=new ArrayList<Path>();try(var stream=Files.newDirectoryStream(directory,"segment-*.sqlite")){
            for(var file:stream){if(!file.getFileName().toString().matches("segment-[0-9]{16}\\.sqlite")||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("Invalid journal segment");
                result.add(file);if(result.size()>512)throw new IOException("Too many journal segments");}
        }
        result.sort(Comparator.comparing(p->p.getFileName().toString()));return result;
    }
    private Path path(long segment){if(segment<1||segment>9_999_999_999_999_999L)throw new IllegalStateException("Segment sequence exhausted");return directory.resolve(String.format(Locale.ROOT,"segment-%016d.sqlite",segment));}
    private static long number(Path path){return Long.parseLong(path.getFileName().toString().substring(8,24));}
    private static Entry entry(ResultSet r)throws SQLException{return new Entry(r.getLong(1),new JournalRecord(r.getString(2),r.getLong(3),r.getString(4),r.getString(5),r.getString(6),r.getString(7),r.getString(8),r.getString(9),r.getString(10),r.getString(11),r.getString(12),r.getString(13),r.getString(14),r.getString(15)));}
    private static long scalar(Connection connection,String sql)throws SQLException{try(var statement=connection.createStatement();var result=statement.executeQuery(sql)){if(!result.next())throw new SQLException("Missing journal scalar");return result.getLong(1);}}
    private static void execute(Connection connection,String sql)throws SQLException{try(var statement=connection.createStatement()){statement.execute(sql);}}
    private void cleanup()throws IOException{
        IOException error=null;try{if(active!=null)active.close();}catch(SQLException failed){error=new IOException("Failed to close journal",failed);}finally{active=null;}
        try{if(lock!=null)lock.release();}catch(IOException failed){error=failed;}finally{lock=null;}
        try{if(lockChannel!=null)lockChannel.close();}catch(IOException failed){error=failed;}finally{lockChannel=null;}
        if(error!=null)throw error;
    }
    @Override public void close()throws IOException{if(closed)return;worker();closed=true;cleanup();}
}
