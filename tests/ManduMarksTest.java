package studio.leaf.reader;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.json.*;

public final class ManduMarksTest {
    private static final String HEADER="[[LEAF-MARK-V1]]\nTITLE=示例\nLINK=https://mp.weixin.qq.com/s?idx=1&mid=17&__biz=foo\n"+
        "CREATED=2024-08-03 15:03:58\nYEAR=2024\nMONTH=08\nDAY=03\nHOUR=15\nMINUTE=03\nSECOND=58\n"+
        "COLOR=ff9922\nBGCOLOR=ff992210\nTEXTCOLOR=335577aa\nUNDERLINE=wavy\n";
    static byte[] sample(){
        return ("\uFEFF"+HEADER+"[[TEXT]]\n第一行 \n第二行\n\n[[NOTE]]\n笔记一\n\n笔记二\n[[END-LEAF-MARK]]\n---LEAF-MARK---\n")
            .replace("\n","\r\n").getBytes(StandardCharsets.UTF_8);
    }
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    public static void main(String[] args)throws Exception{
        List<ManduMarks.Entry> rows=ManduMarks.read(new ByteArrayInputStream(sample()));
        JSONObject n=rows.get(0).note;
        check(n.getString("text").equals("第一行 \n第二行\n"),"excerpt whitespace");
        check(n.getString("memo").equals("笔记一\n\n笔记二"),"multiline note");
        check(n.getString("bgColor").equals("ff992210")&&n.getString("textColor").equals("335577aa")&&n.getString("underline").equals("wavy"),"styles");
        check(n.getLong("time")==Instant.parse("2024-08-03T07:03:58Z").toEpochMilli(),"timestamp");
        JSONArray source=new JSONArray().put(n),existing=new JSONArray().put(new JSONObject().put("text","已有标注"));
        check(ManduMarks.append(existing,source)==1&&ManduMarks.append(existing,source)==0&&existing.length()==2,"idempotent");
        check(ManduMarks.key(rows.get(0).url).equals(ManduMarks.key("https://mp.weixin.qq.com/s?__biz=foo&mid=17&idx=1&scene=1")),"WeChat key");
        check(!ManduMarks.key(rows.get(0).url).equals(ManduMarks.key("https://mp.weixin.qq.com/s?__biz=foo&mid=18&idx=1")),"unique articles");
        String bad=new String(sample(),StandardCharsets.UTF_8).replace("[[END-LEAF-MARK]]","");
        try{ManduMarks.read(new ByteArrayInputStream(bad.getBytes(StandardCharsets.UTF_8)));throw new AssertionError("partial file accepted");}catch(IOException expected){}
        System.out.println("PASS multiline, styles, timezone, URL matching, repeat import, malformed file");
        if(args.length==0)return;
        try(InputStream in=new FileInputStream(args[0])){rows=ManduMarks.read(in);}
        Set<String> groups=new HashSet<>(),ids=new HashSet<>();
        int notes=0;
        for(ManduMarks.Entry row:rows){
            groups.add(ManduMarks.key(row.url));ids.add(row.note.getString("manduId"));
            if(!row.note.getString("memo").trim().isEmpty())notes++;
        }
        check(rows.size()==118&&ids.size()==118&&groups.size()==34,"actual export counts");
        System.out.println("PASS export: "+rows.size()+" annotations, "+groups.size()+" articles, "+notes+" nonempty notes");
    }
}
