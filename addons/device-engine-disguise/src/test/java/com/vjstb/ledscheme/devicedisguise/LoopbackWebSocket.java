package com.vjstb.ledscheme.devicedisguise;

import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Minimal RFC6455 test peer, bound only to loopback. No reusable production
 * server/API. Validates client masking and lets tests exercise fragmented text,
 * withheld protocol ACK/Pong and abrupt close through the actual JDK socket. */
final class LoopbackWebSocket implements AutoCloseable {
    final List<String> commands=new CopyOnWriteArrayList<>();
    final AtomicInteger pings=new AtomicInteger(),closes=new AtomicInteger();
    final CountDownLatch subscribed=new CountDownLatch(1);
    volatile boolean acknowledgements=true,pongs=true,fragmented=true,redirect=false;
    volatile String request;
    private final ServerSocket server;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ObjectMapper json=new ObjectMapper();
    private final Map<Long,Map<String,Object>> subscriptions=new LinkedHashMap<>();
    private volatile Socket peer;
    private long nextId;
    LoopbackWebSocket() throws Exception {
        server=new ServerSocket();server.bind(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),0));
    }
    InetSocketAddress endpoint(){return (InetSocketAddress)server.getLocalSocketAddress();}
    void start(){worker.submit(()->{try{serve();}catch(Exception closed){/* Assertions use observed frames/cache and bounded completion. */}});}
    private void serve() throws Exception {
        peer=server.accept();peer.setSoTimeout(3000);var input=new DataInputStream(peer.getInputStream());
        var header=new ByteArrayOutputStream();int previous=0;
        while(header.size()<8192){int b=input.read();if(b<0)throw new EOFException();header.write(b);previous=(previous<<8)|b;if(previous==0x0d0a0d0a)break;}
        request=header.toString(StandardCharsets.US_ASCII);
        if(redirect){peer.getOutputStream().write(("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:"+endpoint().getPort()+"/wrong\r\nContent-Length: 0\r\n\r\n").getBytes(StandardCharsets.US_ASCII));return;}
        String key=Arrays.stream(request.split("\r\n")).filter(s->s.toLowerCase(Locale.ROOT).startsWith("sec-websocket-key:")).findFirst().orElseThrow().split(":",2)[1].trim();
        String accept=Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
        peer.getOutputStream().write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "+accept+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII));peer.getOutputStream().flush();
        while(!peer.isClosed()) {
            int first=input.readUnsignedByte(),second=input.readUnsignedByte(),op=first&15;
            if((second&128)==0)throw new IOException("Unmasked client frame");
            long length=second&127;if(length==126)length=input.readUnsignedShort();else if(length==127)length=input.readLong();
            if(length<0||length>65536)throw new IOException("Fixture frame size");byte[] mask=input.readNBytes(4),body=input.readNBytes((int)length);
            if(mask.length!=4||body.length!=length)throw new EOFException();for(int i=0;i<body.length;i++)body[i]^=mask[i%4];
            if(op==8){closes.incrementAndGet();frame(8,body,true);return;}
            if(op==9){pings.incrementAndGet();if(pongs)frame(10,body,true);continue;}
            if(op!=1||(first&128)==0)throw new IOException("Unexpected client data frame");
            String command=new String(body,StandardCharsets.UTF_8);commands.add(command);var node=json.readTree(command);
            if(node.has("subscribe")) {
                var subscribe=node.get("subscribe");long id=++nextId;
                subscriptions.put(id,Map.of("id",id,"objectPath",subscribe.get("object").textValue(),"propertyPath",subscribe.get("properties").get(0).textValue()));
                if(acknowledgements){text(json.writeValueAsString(Map.of("subscriptions",subscriptions.values())),false);value(id,"0",fragmented);}
                subscribed.countDown();
            } else if(node.has("unsubscribe")) {
                subscriptions.remove(node.get("unsubscribe").get("id").longValue());
                if(acknowledgements)text(json.writeValueAsString(Map.of("subscriptions",subscriptions.values())),false);
            } else throw new IOException("Unexpected client command");
        }
    }
    void value(long id,String raw,boolean fragments) throws Exception {
        text("{\"valuesChanged\":[{\"id\":"+id+",\"value\":"+raw+",\"changeTimestamp\":1,\"messageTimestamp\":1}]}",fragments);
    }
    void text(String text,boolean fragmented) throws Exception {
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);
        if(fragmented){int half=bytes.length/2;frame(1,Arrays.copyOfRange(bytes,0,half),false);frame(0,Arrays.copyOfRange(bytes,half,bytes.length),true);}
        else frame(1,bytes,true);
    }
    synchronized void frame(int opcode,byte[] body,boolean last) throws IOException {
        var out=new DataOutputStream(peer.getOutputStream());out.writeByte((last?128:0)|opcode);
        if(body.length<126)out.writeByte(body.length);else if(body.length<=65535){out.writeByte(126);out.writeShort(body.length);}else{out.writeByte(127);out.writeLong(body.length);}
        out.write(body);out.flush();
    }
    public void close() throws Exception {
        server.close();if(peer!=null)peer.close();worker.shutdownNow();if(!worker.awaitTermination(2,TimeUnit.SECONDS))throw new AssertionError("Fixture thread remains");
    }
}
