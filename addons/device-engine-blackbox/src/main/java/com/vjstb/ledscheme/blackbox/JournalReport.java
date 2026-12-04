package com.vjstb.ledscheme.blackbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Exports exactly the displayed immutable page, including its scope and pagination cursor. */
public final class JournalReport {
    private JournalReport(){}
    public static Path write(BlackBoxSession.Page page,Path target,Locale locale)throws IOException{
        var output=target.toAbsolutePath().normalize();var parent=output.getParent();if(parent==null||!Files.isDirectory(parent)||Files.exists(output,LinkOption.NOFOLLOW_LINKS))throw new IOException("Choose a new report file");
        Path temporary=Files.createTempFile(parent,"ave-blackbox-",".part");
        try{
            boolean ru=locale.getLanguage().equals("ru");var json=new ObjectMapper();
            try(var writer=Files.newBufferedWriter(temporary,StandardCharsets.UTF_8)){
                writer.write("<!doctype html><html lang=\""+(ru?"ru":"en")+"\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\"><title>Show Black Box</title><style>body{font:15px system-ui;margin:28px;color:#182332}table{width:100%;border-collapse:collapse}th,td{text-align:left;vertical-align:top;border-bottom:1px solid #ccd3dc;padding:8px}pre{white-space:pre-wrap;overflow-wrap:anywhere;max-width:70vw}small{color:#455468}</style><h1>Show Black Box</h1><p>"+(ru?"Записей: ":"Records: ")+page.entries().size()+"</p>");
                writer.write("<details><summary>"+(ru?"Область отчёта":"Report scope")+"</summary><pre>"+escape(json.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("filter",page.filter(),"beforeExclusive",page.beforeExclusive(),"more",page.more())))+"</pre></details>");
                writer.write("<table><thead><tr>"+(ru?"<th>№ / время</th><th>Устройство / порт</th><th>Событие</th><th>Данные</th>":"<th># / time</th><th>Device / port</th><th>Event</th><th>Data</th>")+"</tr></thead><tbody>");
                for(var entry:page.entries()){
                    var r=entry.record();writer.write("<tr><td>"+entry.sequence()+"<br>"+escape(r.recordedAt())+"<br><small>"+r.elapsedNanos()+" ns<br>"+escape(r.runId())+"</small></td><td>"+escape(r.deviceId())+"<br>"+escape(r.portId())+"</td><td>"+escape(r.kind())+"<br>"+escape(r.fieldId())+"</td><td><details><summary>"+escape(r.quality())+"</summary><pre>"+escape(json.writerWithDefaultPrettyPrinter().writeValueAsString(r))+"</pre></details></td></tr>");
                }
                writer.write("</tbody></table></html>");
            }
            try(var channel=java.nio.channels.FileChannel.open(temporary,StandardOpenOption.WRITE)){channel.force(true);}
            Files.move(temporary,output);return output;
        }finally{Files.deleteIfExists(temporary);}
    }
    private static String escape(String text){return text==null?"—":text.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");}
}
