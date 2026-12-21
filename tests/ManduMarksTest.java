package studio.leaf.reader;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.json.*;

public final class ManduMarksTest {
    private static final ZoneId SHANGHAI=ZoneId.of("Asia/Shanghai");
    private static final String HEADER="[[LEAF-MARK-V1]]\nTITLE=示例\nLINK=https://mp.weixin.qq.com/s?idx=1&mid=17&__biz=foo\n"+
        "CREATED=2024-08-03 15:03:58\nYEAR=2024\nMONTH=08\nDAY=03\nHOUR=15\nMINUTE=03\nSECOND=58\n"+
        "COLOR=ff9922\nBGCOLOR=ff992210\nTEXTCOLOR=335577aa\nUNDERLINE=wavy\n";
    /** manduId, time, title, bgColor, textColor, underline as written by the unmodified 0.7.5 parser. */
    private static final String[][] GOLDEN={
        {"2r4_hL7Yb7MeXISu3YW-XmqvKCAFvOrtlej20SKSjr8","1722668638000","示例","ff992210","335577aa","wavy"},
        {"sNuK_7JXTqSYXFWikLVRu6SlU_zTtlLryrY2RDdaQSk","1672880820000","知乎回答","","",""},
        {"DjrY9g6AORx4qQXvSd37I3jWvR8hWIFaLeCLz5FztWU","1672502399000","专栏","","ff0000ff","solid"},
        {"WhwIA-3KruzlUg1iP2OvswpnUkFZIlqbIRQszBDGRtU","1582905600000","公众号短链","","","dashed"},
        {"3RM-Tl0ST8aQ4EqBMwjArE0bPzcZmZe6VJpCoRyZ3d8","1722668638000","外链","00ff0080","",""},
        {"wilTW57CK8UptuxYI_90YV-kT-7h0N2hdJGeZ_IPYuU","1722668638000","小红书","","",""},
        {"ONAZjgQ4S0LWVjL2E51-hQ44jkZXygadjsGexC3BJYs","1722668638000","blog.example.org","12345678","9abcde",""},
        {"6DXkyvDPUi77PhxWTwXp_rU8F1XXz0jvRApxjOI6pcU","1722668638000","多行标题?","","","wavy"}};
    static byte[] sample(){
        return ("\uFEFF"+HEADER+"[[TEXT]]\n第一行 \n第二行\n\n[[NOTE]]\n笔记一\n\n笔记二\n[[END-LEAF-MARK]]\n---LEAF-MARK---\n")
            .replace("\n","\r\n").getBytes(StandardCharsets.UTF_8);
    }
    /** title, link, created, color, bgcolor, textcolor, underline, text, note. A null note leaves out the [[NOTE]] line. */
    static String row(String... f){
        StringBuilder out=new StringBuilder("[[LEAF-MARK-V1]]\n");
        String[] keys={"TITLE","LINK","CREATED","COLOR","BGCOLOR","TEXTCOLOR","UNDERLINE"};
        for(int i=0;i<keys.length;i++)out.append(keys[i]).append('=').append(f[i]).append('\n');
        out.append("[[TEXT]]\n").append(f[7]).append('\n');
        if(f.length>8&&f[8]!=null)out.append("[[NOTE]]\n").append(f[8]).append('\n');
        return out.append("[[END-LEAF-MARK]]\n").toString();
    }
    static ManduMarks.Parsed read(String text)throws Exception{return ManduMarks.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));}
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    static long at(int y,int m,int d,int h,int i,int s){return LocalDateTime.of(y,m,d,h,i,s).atZone(SHANGHAI).toInstant().toEpochMilli();}
    public static void main(String[] args)throws Exception{
        List<ManduMarks.Entry> rows=ManduMarks.read(new ByteArrayInputStream(sample())).entries;
        JSONObject n=rows.get(0).note;
        check(rows.get(0).note.getString("text").equals("第一行 \n第二行\n"),"excerpt whitespace");
        check(n.getString("memo").equals("笔记一\n\n笔记二"),"multiline note");
        check(n.getString("bgColor").equals("ff992210")&&n.getString("textColor").equals("335577aa")&&n.getString("underline").equals("wavy"),"styles");
        check(n.getLong("time")==Instant.parse("2024-08-03T07:03:58Z").toEpochMilli(),"timestamp");
        check(ManduMarks.key(rows.get(0).link).equals(ManduMarks.key("https://mp.weixin.qq.com/s?__biz=foo&mid=17&idx=1&scene=1")),"WeChat key");
        check(!ManduMarks.key(rows.get(0).link).equals(ManduMarks.key("https://mp.weixin.qq.com/s?__biz=foo&mid=18&idx=1")),"unique articles");
        System.out.println("PASS multiline, styles, timezone, WeChat matching");

        // tests/mandu-golden.md was read by the 0.7.5 parser. Ids and times must not move, or a second import doubles notes.
        ManduMarks.Parsed golden=ManduMarks.read(Files.newInputStream(Paths.get("tests","mandu-golden.md")));
        check(golden.entries.size()==GOLDEN.length&&golden.issues.isEmpty(),"golden record count "+golden.entries.size()+" "+golden.issues);
        for(int i=0;i<GOLDEN.length;i++){
            JSONObject note=golden.entries.get(i).note;
            check(note.getString("manduId").equals(GOLDEN[i][0]),"id of record "+(i+1));
            check(note.getLong("time")==Long.parseLong(GOLDEN[i][1]),"time of record "+(i+1));
            check(golden.entries.get(i).title.equals(GOLDEN[i][2]),"title of record "+(i+1));
            check(note.getString("bgColor").equals(GOLDEN[i][3])&&note.getString("textColor").equals(GOLDEN[i][4])&&note.getString("underline").equals(GOLDEN[i][5]),"style of record "+(i+1));
        }
        ManduMarks.Entry second=golden.entries.get(1);
        check(second.note.getString("memo").isEmpty()&&second.note.getInt("color")==0,"empty note and style");
        check(golden.entries.get(2).note.getString("memo").equals("笔记 & \"引号\" "+(char)92+" 反斜杠\n换行"),"quotes, backslash and newline in a note");
        System.out.println("PASS 8 notes keep the ids and times of 0.7.5");

        JSONArray source=new JSONArray(),stored=new JSONArray().put(new JSONObject().put("text","已有标注"));
        for(ManduMarks.Entry e:golden.entries)source.put(e.note);
        check(ManduMarks.append(stored,source)==GOLDEN.length&&ManduMarks.append(stored,source)==0,"idempotent");
        JSONObject renamed=new JSONObject(source.getJSONObject(0).toString()).put("manduId","another-id");
        check(ManduMarks.append(stored,new JSONArray().put(renamed))==0,"same note under an older id is still a duplicate");
        JSONObject elsewhere=new JSONObject(source.getJSONObject(0).toString()).put("manduId","another-id").put("manduUrl","https://example.com/other");
        check(ManduMarks.append(stored,new JSONArray().put(elsewhere))==1,"same words on another article are kept");
        System.out.println("PASS repeat import, older ids, distinct notes");

        String brackets="[[LEAF-MARK-V1]]\nTITLE=方括号变量\nLINK=https://example.com/c\nCREATED=2024-08-03 15:03:58\nYEAR={{CREATED[Y]}}\n"+
            "MONTH={{CREATED[M]}}\nDAY={{CREATED[D]}}\nHOUR={{CREATED[h]}}\nMINUTE={{CREATED[m]}}\nSECOND={{CREATED[s]}}\n[[TEXT]]\n六\n[[NOTE]]\n\n[[END-LEAF-MARK]]\n";
        long before=System.currentTimeMillis();
        ManduMarks.Parsed loose=read(String.join("---LEAF-MARK---\n",
            row("修好的链接","https://blog.example.org/我的 文章?q=中文 和空格","2024-8-3 5:03:58","#F00","ff0000","zzzz","double","一",""),
            "# 导出时夹在中间的文字\n",
            row("没有链接","","2024/08/03 15:03","","","","","二","只有笔记"),
            row("","javascript:alert(1)","昨天","","","","","三",null),
            row("秒级时间戳","https://example.com/a","1712345678","","","","","四",""),
            row("毫秒时间戳","https://example.com/b","1712345678123","","","","","五",""),
            brackets,
            "",
            row("空记录","https://example.com/d","2024-08-03 15:03:58","","","","","  "," "),
            row("缺结束标记","https://example.com/e","2024-08-03 15:03:58","","","","","七","").replace("[[END-LEAF-MARK]]\n",""),
            row("缺笔记段","https://example.com/f","2024-08-03 15:03:58","","","","","八",null).replace("[[END-LEAF-MARK]]","[[END-LEAF-MARK]]  "),
            row("被截断","https://example.com/g","2024-08-03 15:03:58","","","","","九","没写完").replace("[[END-LEAF-MARK]]\n","")));
        List<ManduMarks.Entry> e=loose.entries;
        check(e.size()==8,"lenient record count "+e.size()+" "+loose.issues);
        check(loose.issues.size()==3&&loose.issues.toString().contains("第 7 条已跳过")&&loose.issues.toString().contains("第 8 条缺少结束标记")&&loose.issues.toString().contains("第 10 条不完整"),"issues "+loose.issues);
        check(e.get(0).linked&&e.get(0).link.equals("https://blog.example.org/%E6%88%91%E7%9A%84%20%E6%96%87%E7%AB%A0?q=%E4%B8%AD%E6%96%87%20%E5%92%8C%E7%A9%BA%E6%A0%BC"),"link repaired "+e.get(0).link);
        check(e.get(0).note.getLong("time")==at(2024,8,3,5,3,58)&&e.get(0).note.getString("sourceColor").equals("ff0000")&&e.get(0).note.getString("bgColor").equals("ff0000")
            &&e.get(0).note.getString("textColor").isEmpty()&&e.get(0).note.getBoolean("under")&&e.get(0).note.getString("underline").equals("double"),"single digit date, short colour, unknown style");
        check(!e.get(1).linked&&!e.get(2).linked,"empty and script addresses are not links");
        check(e.get(1).title.equals("没有链接")&&e.get(1).group.equals("text:没有链接")&&e.get(2).title.equals("未命名文章")&&e.get(2).note.getString("memo").isEmpty(),"notes without an address");
        check(e.get(1).note.getLong("time")==at(2024,8,3,15,3,0)&&e.get(2).note.getLong("time")==e.get(1).note.getLong("time"),"slash date, then an unreadable date follows the previous note");
        check(e.get(3).note.getLong("time")==1712345678000L&&e.get(4).note.getLong("time")==1712345678123L,"numeric timestamps");
        check(e.get(5).note.getLong("time")==at(2024,8,3,15,3,58)&&e.get(5).title.equals("方括号变量"),"unexpanded template variables are ignored");
        check(e.get(6).note.getString("memo").isEmpty()&&e.get(7).note.getString("memo").isEmpty(),"unclosed record and record without a note section");
        check(read(row("无日期","https://example.com/n","不知道","","","","","零","")).entries.get(0).note.getLong("time")>=before,"a note without any usable date takes the import time");
        System.out.println("PASS repaired link, missing link, date shapes, odd colours, stray text, empty, unclosed, truncated");

        try{read("# 我的笔记\n\n只是一篇普通的 Markdown");throw new AssertionError("foreign file accepted");}catch(IOException expected){check(expected.getMessage().contains("LEAF-MARK-V1"),"guidance "+expected.getMessage());}
        try{read(row("空","https://example.com/x","2024-08-03 15:03:58","","","","","",""));throw new AssertionError("empty file accepted");}catch(IOException expected){check(expected.getMessage().contains("都无法识别"),"all bad "+expected.getMessage());}
        byte[] wide=("\uFEFF"+row("宽字符","https://example.com/w","2024-08-03 15:03:58","","","","","é𝄞","")).getBytes(StandardCharsets.UTF_16LE);
        check(ManduMarks.read(new ByteArrayInputStream(wide)).entries.get(0).note.getString("text").equals("é𝄞"),"UTF-16 file");
        try{ManduMarks.read(new ByteArrayInputStream(new byte[]{(byte)0xd6,(byte)0xd0,(byte)0xce,(byte)0xc4}));throw new AssertionError("GBK file accepted");}catch(IOException expected){check(expected.getMessage().contains("UTF-8"),"encoding message");}
        System.out.println("PASS foreign, empty, UTF-16 and GBK files are reported clearly");

        check(ManduMarks.key("https://www.xiaohongshu.com/explore/64abc?xsec_token=AB&xsec_source=pc_feed").equals(ManduMarks.key("https://xiaohongshu.com/discovery/item/64abc/?xsec_token=ZZ")),"red note identity");
        check(ManduMarks.key("https://www.zhihu.com/question/1/answer/2?utm_source=x").equals(ManduMarks.key("https://oia.zhihu.com/answers/2?is_display_title=1"))&&ManduMarks.key("https://www.zhihu.com/question/1/answer/2").equals(ManduMarks.key("http://www.zhihu.com/answer/2")),"answer identity");
        check(ManduMarks.key("https://zhuanlan.zhihu.com/p/7").equals(ManduMarks.key("https://www.zhihu.com/tardis/zm/art/7?utm_psn=1")),"column identity");
        check(!ManduMarks.key("https://www.zhihu.com/pin/7").equals(ManduMarks.key("https://zhuanlan.zhihu.com/p/7"))&&!ManduMarks.key("https://www.zhihu.com/question/1").equals(ManduMarks.key("https://www.zhihu.com/question/1/answer/2")),"pins, questions and answers stay apart");
        check(ManduMarks.key("https://www.example.org/p/?b=2&a=1&utm_source=x&fbclid=y#top").equals(ManduMarks.key("http://example.org/p?a=1&b=2")),"generic address ignores scheme, www., tracking and fragment only");
        check(!ManduMarks.key("https://example.org/p?type=note").equals(ManduMarks.key("https://example.org/p?type=video")),"meaningful parameters are kept");
        check(ManduMarks.key("https://mp.weixin.qq.com/s?__biz=a&mid=1&idx=1&sn=x").equals(ManduMarks.key("https://mp.weixin.qq.com/s?idx=1&sn=y&__biz=a&mid=1")),"long WeChat address");
        check(ManduMarks.key("https://mp.weixin.qq.com/s?__biz=a&mid=1&idx=2&sn=x").equals(ManduMarks.key("https://mp.weixin.qq.com/s?__biz=b&mid=1&idx=1&sn=x"))==false,"WeChat parts stay apart");
        check(ManduMarks.key("javascript:alert(1)").equals("javascript:alert(1)")&&ManduMarks.key("https://u:p@example.com/").equals("https://u:p@example.com/"),"unusable addresses pass through");
        System.out.println("PASS link pairing");

        Map<String,Integer> hues=new HashMap<>();
        String[][] tints={{"ff0000","3"},{"ffff00","0"},{"00ff00","1"},{"0000ff","2"},{"ff8c00","4"},{"00ffff","5"},{"8000ff","3"},{"ffffff","0"},{"808080","0"},{"f7bc29","0"},{"5fce92","1"},{"6caafa","2"},{"fc8897","3"},{"f38d30","4"},{"36bac7","5"}};
        for(ManduMarks.Entry entry:read(String.join("",Arrays.stream(tints).map(t->row("色","https://example.com/"+t[0],"2024-08-03 15:03:58",t[0],"","","","x","")).toArray(String[]::new))).entries)
            hues.put(entry.note.getString("sourceColor"),entry.note.getInt("color"));
        for(String[] t:tints)check(hues.get(t[0])==Integer.parseInt(t[1]),"swatch for "+t[0]+" is "+hues.get(t[0]));
        System.out.println("PASS swatches follow hue and map back onto Leaf's own palette");

        if(args.length==0)return;
        ManduMarks.Parsed export=ManduMarks.read(new FileInputStream(args[0]));
        Set<String> groups=new HashSet<>();
        int notes=0;
        for(ManduMarks.Entry entry:export.entries){
            groups.add(entry.group);
            if(!entry.note.getString("memo").trim().isEmpty())notes++;
        }
        System.out.println("Export: "+export.entries.size()+" annotations, "+groups.size()+" articles, "+notes+" with a note, "+export.issues.size()+" issues");
        export.issues.stream().limit(12).forEach(i->System.out.println("  "+i));
    }
}
