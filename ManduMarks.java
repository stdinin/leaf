package studio.leaf.reader;

import java.io.*;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;

final class ManduMarks {
    static final String EXCERPTS="manduExcerpts";
    static final int MAX_NOTES=2_000_000;
    private static final String START="[[LEAF-MARK-V1]]", END="[[END-LEAF-MARK]]", SEPARATOR="---LEAF-MARK---";
    private static final Pattern RECORD=Pattern.compile("(?m)^"+Pattern.quote(START)+"\\n(?s:.*?)^"+Pattern.quote(END)+"[ \\t]*(?=\\n|$)");
    private static final Pattern META=Pattern.compile("(?m)^(TITLE|LINK|CREATED|YEAR|MONTH|DAY|HOUR|MINUTE|SECOND|COLOR|BGCOLOR|TEXTCOLOR|UNDERLINE)=");
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss",Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    private static final int[] COLORS={0xf7bc29,0x5fce92,0x6caafa,0xfc8897,0xf38d30,0x36bac7};
    static final class Entry {
        final String title,url;
        final JSONObject note;
        Entry(String title,String url,JSONObject note){this.title=title;this.url=url;this.note=note;}
    }
    static List<Entry> read(InputStream in)throws Exception{
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        Archive.copy(in,buffer,16L<<20);
        String raw=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(buffer.toByteArray())).toString();
        raw=raw.replaceFirst("^\uFEFF","").replace("\r\n","\n").replace('\r','\n');
        ArrayList<Entry> entries=new ArrayList<>();
        Matcher records=RECORD.matcher(raw);
        int previous=0;
        while(records.find()){
            if(!between(raw.substring(previous,records.start())))throw format(entries.size()+1);
            String record=records.group();
            int textAt=record.indexOf("\n[[TEXT]]\n"),noteAt=record.indexOf("\n[[NOTE]]\n",Math.max(0,textAt));
            int end=record.lastIndexOf("\n"+END);
            if(textAt<0||noteAt<0||end<noteAt+10)throw format(entries.size()+1);
            Map<String,String> meta=new HashMap<>();
            Matcher fields=META.matcher(record.substring(START.length()+1,textAt));
            int begin=0;
            String name=null,header=record.substring(START.length()+1,textAt);
            while(fields.find()){
                if(name!=null)meta.put(name,header.substring(begin,fields.start()-1));
                else if(fields.start()!=0)throw format(entries.size()+1);
                name=fields.group(1);
                if(meta.containsKey(name))throw format(entries.size()+1);
                begin=fields.end();
            }
            if(name!=null)meta.put(name,header.substring(begin));
            if(meta.size()!=13)throw format(entries.size()+1);
            String quote=record.substring(textAt+10,noteAt),memo=record.substring(noteAt+10,end);
            String url=meta.get("LINK").trim(),title=meta.get("TITLE").trim(),created=meta.get("CREATED").trim();
            URI uri;
            try{uri=new URI(url);}catch(java.net.URISyntaxException e){throw format(entries.size()+1);}
            String scheme=uri.getScheme();
            if(uri.getHost()==null||uri.getRawUserInfo()!=null||!("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme))||quote.trim().isEmpty())throw format(entries.size()+1);
            long time;
            try{time=LocalDateTime.parse(created,DATE).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();}
            catch(DateTimeException e){
                try{
                    String parts=String.format(Locale.ROOT,"%04d-%02d-%02d %02d:%02d:%02d",Integer.parseInt(meta.get("YEAR")),
                        Integer.parseInt(meta.get("MONTH")),Integer.parseInt(meta.get("DAY")),Integer.parseInt(meta.get("HOUR")),
                        Integer.parseInt(meta.get("MINUTE")),Integer.parseInt(meta.get("SECOND")));
                    time=LocalDateTime.parse(parts,DATE).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();
                }catch(RuntimeException badDate){throw format(entries.size()+1);}
            }
            String rgb=color(meta.get("COLOR"),6),bg=color(meta.get("BGCOLOR"),8),fg=color(meta.get("TEXTCOLOR"),8);
            String line=meta.get("UNDERLINE").trim();
            if((!line.isEmpty()&&!Arrays.asList("solid","wavy","dashed").contains(line))||rgb==null||bg==null||fg==null)throw format(entries.size()+1);
            String id=hash(new JSONArray(Arrays.asList(key(url),time,quote,memo,rgb,bg,fg,line)).toString());
            JSONObject n=new JSONObject().put("text",quote).put("memo",memo).put("time",time)
                .put("color",palette(rgb.isEmpty()?(bg.isEmpty()?fg:bg):rgb)).put("under",!line.isEmpty())
                .put("manduId",id).put("manduCreated",created).put("manduTitle",title).put("manduUrl",url).put("sourceColor",rgb)
                .put("bgColor",bg).put("textColor",fg).put("underline",line);
            entries.add(new Entry(title.isEmpty()?uri.getHost():title,url,n));
            previous=records.end();
        }
        if(entries.isEmpty()||!between(raw.substring(previous)))throw format(entries.size()+1);
        return entries;
    }
    static IOException format(int record){return new IOException("第 "+record+" 条附近的格式有误。请使用原模板重新导出的 Markdown 文件");}
    private static boolean between(String s){return s.replace(SEPARATOR,"").trim().isEmpty();}
    private static String color(String s,int max){
        String raw=s.trim().toLowerCase(Locale.ROOT).replaceFirst("^#","");
        return raw.isEmpty()||raw.matches("[0-9a-f]{6}")||max==8&&raw.matches("[0-9a-f]{8}")?raw:null;
    }
    private static int palette(String rgb){
        if(rgb.isEmpty())return 0;
        int target=Integer.parseInt(rgb.substring(0,6),16),best=0,error=Integer.MAX_VALUE;
        for(int i=0;i<COLORS.length;i++){
            int score=0;
            for(int shift=0;shift<=16;shift+=8){
                int delta=((target>>shift)&255)-((COLORS[i]>>shift)&255);
                score+=delta*delta;
            }
            if(score<error){error=score;best=i;}
        }
        return best;
    }
    private static String hash(String content)throws Exception{
        return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));
    }
    static String key(String url){
        try{
            URI uri=new URI(url);
            if(uri.getHost()==null||uri.getRawUserInfo()!=null)return url;
            String host=uri.getHost().toLowerCase(Locale.ROOT),path=uri.getRawPath().replaceFirst("/+$","");
            String query=uri.getRawQuery();
            if(uri.getPort()==-1&&Arrays.asList("zhihu.com","www.zhihu.com","zhuanlan.zhihu.com").contains(host)){
                if(path.matches("/question/\\d+/answer/\\d+"))return "zhihu"+path.substring(path.lastIndexOf("/answer/"));
                if(path.matches("/(p|tardis/zm/art)/\\d+"))return "zhihu/p"+path.substring(path.lastIndexOf('/'));
                if(path.matches("/(question|pin)/\\d+"))return "zhihu"+path;
            }
            List<String> params=new ArrayList<>();
            if(query!=null)for(String param:query.split("&",-1))
                if(!param.split("=",2)[0].matches("(?i)utm_[a-z_]+|spm|fbclid|gclid"))params.add(param);
            if(host.equals("mp.weixin.qq.com")&&path.equals("/s")){
                Map<String,String> wechat=new HashMap<>();
                for(String param:params){
                    String[] pair=param.split("=",2);
                    if(pair.length==2)wechat.put(pair[0],pair[1]);
                }
                if(wechat.keySet().containsAll(Arrays.asList("__biz","mid","idx")))
                    return host+"/s?__biz="+wechat.get("__biz")+"&mid="+wechat.get("mid")+"&idx="+wechat.get("idx");
            }
            if(host.equals("mp.weixin.qq.com")&&path.matches("/s/[A-Za-z0-9_-]+"))params.clear();
            Collections.sort(params);
            return host+(uri.getPort()==-1?"":":"+uri.getPort())+path+(params.isEmpty()?"":"?"+String.join("&",params));
        }catch(Exception e){return url;}
    }
    static int append(JSONArray to,JSONArray from)throws JSONException,IOException{
        Set<String> ids=new HashSet<>();
        for(int i=0;i<to.length();i++)ids.add(to.getJSONObject(i).optString("manduId",""));
        int added=0;
        for(int i=0;i<from.length();i++){
            JSONObject n=from.getJSONObject(i);
            String id=n.optString("manduId","");
            if(id.isEmpty()||ids.add(id)){to.put(n);added++;}
        }
        if(to.toString().length()>MAX_NOTES)throw new IOException("单篇文章标注超过拾页的存储上限");
        return added;
    }
}
