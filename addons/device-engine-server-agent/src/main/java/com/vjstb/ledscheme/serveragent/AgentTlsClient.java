package com.vjstb.ledscheme.serveragent;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.*;

/** Pinned TLS + explicit token; no discovery, native process launch, global trust changes or retries. */
public final class AgentTlsClient implements AutoCloseable {
    public record Options(String address,int port,String certificateSha256,int timeoutMs){
        public Options{ipv4(address);if(port<1||port>65535||certificateSha256==null||!certificateSha256.matches("[0-9a-f]{64}")||timeoutMs<250||timeoutMs>5000)throw new IllegalArgumentException("invalid_agent_connection");}
    }
    @FunctionalInterface public interface TokenSource {char[] load()throws IOException;}
    public record Received(AgentFrame frame,long transitMs){}
    private final Options options;
    private final Socket transport;
    private volatile SSLSocket socket;
    private InputStream input;
    private OutputStream output;
    private final ScheduledThreadPoolExecutor timer=new ScheduledThreadPoolExecutor(1,r->{var t=new Thread(r,"AVE-ServerAgent-timeout");t.setDaemon(true);return t;});
    private final AtomicBoolean closed=new AtomicBoolean();
    private AgentFrame previous;
    private AgentTlsClient(Options options,Socket transport){this.options=options;this.transport=transport;timer.setRemoveOnCancelPolicy(true);}
    public static AgentTlsClient connect(Options options,TokenSource tokens)throws IOException{
        AgentTlsClient client=null;
        try{
            var context=SSLContext.getInstance("TLS");byte[] pin=HexFormat.of().parseHex(options.certificateSha256());
            var trust=new X509TrustManager(){
                public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
                public void checkClientTrusted(X509Certificate[] chain,String auth)throws CertificateException{throw new CertificateException("client_auth_not_supported");}
                public void checkServerTrusted(X509Certificate[] chain,String auth)throws CertificateException{
                    if(chain==null||chain.length<1||chain.length>8)throw new CertificateException("invalid_agent_certificate");chain[0].checkValidity();
                    try{if(!MessageDigest.isEqual(pin,MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded())))throw new CertificateException("agent_certificate_changed");}
                    catch(NoSuchAlgorithmException impossible){throw new CertificateException("sha256_unavailable",impossible);}
                }
            };
            context.init(null,new TrustManager[]{trust},null);var transport=new Socket();
            client=new AgentTlsClient(options,transport);
            var owned=client;
            client.operation(()->{
                transport.connect(new InetSocketAddress(InetAddress.getByAddress(ipv4(options.address())),options.port()),options.timeoutMs());transport.setTcpNoDelay(true);
                var socket=(SSLSocket)context.getSocketFactory().createSocket(transport,options.address(),options.port(),true);owned.socket=socket;
                socket.setEnabledProtocols(new String[]{"TLSv1.3","TLSv1.2"});socket.setSoTimeout(options.timeoutMs());
                socket.startHandshake(); // Token is not read or sent until peer certificate pin is verified.
                owned.input=new BufferedInputStream(socket.getInputStream());owned.output=socket.getOutputStream();
                char[] token=tokens.load();
                if(token==null)throw new IOException("agent_token_unavailable");
                byte[] preface=new byte[77];
                try{
                    if(token.length!=64)throw new IOException("invalid_agent_token");
                    byte[] prefix="AVE-AGENT/1 ".getBytes(StandardCharsets.US_ASCII);System.arraycopy(prefix,0,preface,0,prefix.length);
                    for(int i=0;i<token.length;i++){char c=token[i];if(c<'0'||c>'9'&&c<'a'||c>'f')throw new IOException("invalid_agent_token");preface[prefix.length+i]=(byte)c;}
                    preface[76]='\n';owned.output.write(preface);owned.output.flush();
                    if(!Arrays.equals(owned.line(8),"OK".getBytes(StandardCharsets.US_ASCII)))throw new IOException("agent_auth_rejected");return null;
                }finally{Arrays.fill(token,'\0');Arrays.fill(preface,(byte)0);}
            });
            return client;
        }catch(Exception failure){if(client!=null)client.close();throw new IOException("agent_connection_failed",failure);}
    }
    public synchronized Received read(String expectedAgentId)throws IOException{
        long began=System.nanoTime();
        return operation(()->{
            output.write("SNAPSHOT\n".getBytes(StandardCharsets.US_ASCII));output.flush();AgentFrame next=AgentFrame.decode(line(512*1024),expectedAgentId);
            if(previous!=null){
                if(!next.runId().equals(previous.runId()))throw new IOException("agent_run_changed_within_connection");
                if(next.sequence()<previous.sequence()||next.elapsedMs()<previous.elapsedMs())throw new IOException("agent_clock_or_sequence_reversed");
                if(next.sequence()==previous.sequence()&&(!next.fields().equals(previous.fields())||!next.ports().equals(previous.ports())||!next.events().equals(previous.events())))throw new IOException("agent_cache_changed_without_sequence");
            }
            previous=next;return new Received(next,TimeUnit.NANOSECONDS.toMillis(Math.max(0,System.nanoTime()-began)));
        });
    }
    private byte[] line(int maximum)throws IOException{
        var buffer=new ByteArrayOutputStream();for(;;){int next=input.read();if(next<0)throw new EOFException("agent_connection_closed");if(next=='\n')return buffer.toByteArray();if(buffer.size()>=maximum)throw new IOException("agent_frame_limit");buffer.write(next);}
    }
    private <T>T operation(Callable<T> work)throws IOException{
        if(closed.get())throw new IOException("agent_client_closed");ScheduledFuture<?> alarm;
        try{alarm=timer.schedule(this::close,options.timeoutMs(),TimeUnit.MILLISECONDS);}catch(RejectedExecutionException stopped){throw new IOException("agent_client_closed");}
        try{T result=work.call();if(closed.get())throw new IOException("agent_deadline");return result;}
        catch(Exception failed){close();throw failed instanceof IOException io?io:new IOException("agent_operation_failed",failed);}
        finally{alarm.cancel(false);}
    }
    public static TokenSource tokenFile(Path path){
        Path selected=path.toAbsolutePath().normalize();return ()->{
            if(!Files.isRegularFile(selected,LinkOption.NOFOLLOW_LINKS)||Files.size(selected)>66)throw new IOException("agent_token_unavailable");
            byte[] bytes;try(var stream=Files.newInputStream(selected,LinkOption.NOFOLLOW_LINKS)){bytes=stream.readNBytes(67);}
            try{if(bytes.length>66)throw new IOException("invalid_agent_token");int n=bytes.length;while(n>0&&(bytes[n-1]=='\n'||bytes[n-1]=='\r'))n--;if(n!=64)throw new IOException("invalid_agent_token");var chars=new char[n];for(int i=0;i<n;i++)chars[i]=(char)bytes[i];return chars;}finally{Arrays.fill(bytes,(byte)0);}
        };
    }
    static byte[] ipv4(String text){
        if(text==null||!text.matches("(0|[1-9][0-9]{0,2})(\\.(0|[1-9][0-9]{0,2})){3}"))throw new IllegalArgumentException("explicit_ipv4_required");
        String[] parts=text.split("\\.");byte[] result=new byte[4];for(int i=0;i<4;i++){int n=Integer.parseInt(parts[i]);if(n>255)throw new IllegalArgumentException("invalid_ipv4");result[i]=(byte)n;}
        if((result[0]&255)>=224||text.equals("0.0.0.0"))throw new IllegalArgumentException("unicast_ipv4_required");return result;
    }
    @Override public void close(){
        if(!closed.compareAndSet(false,true))return;
        // Closing the raw transport first interrupts even a blocked TLS write/handshake.
        try{transport.close();}catch(IOException ignored){}
        try{if(socket!=null)socket.close();}catch(IOException ignored){}finally{timer.shutdownNow();}
    }
}
