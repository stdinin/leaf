package studio.leaf.reader;

import java.io.*;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Annotations exported by 慢读 with the LEAF-MARK-V1 template. One unreadable record never blocks the others. */
final class ManduMarks {
    static final String EXCERPTS="manduExcerpts";
    static final int MAX_NOTES=2_000_000;
    private static final String START="[[LEAF-MARK-V1]]", END="[[END-LEAF-MARK]]", TEXT="[[TEXT]]", NOTE="[[NOTE]]";
    private static final Pattern EDGE=Pattern.compile("^"+Pattern.quote(START)+"\\n(?=[A-Z]+=)|^"+Pattern.quote(END)+"[ \\t]*(?=\\n|$)",Pattern.MULTILINE);
    private static final Pattern META=Pattern.compile("(?m)^(TITLE|LINK|CREATED|YEAR|MONTH|DAY|HOUR|MINUTE|SECOND|COLOR|BGCOLOR|TEXTCOLOR|UNDERLINE)=");
    private static final Pattern NUMBER=Pattern.compile("\\d{1,16}");
    private static final Pattern TRACKING=Pattern.compile("(?i)utm_[a-z0-9_]+|spm|spm_id_from|fbclid|gclid|yclid|msclkid|_hsenc|_hsmi|mc_cid|mc_eid|igshid|is_copy_url|vd_source|share_source|share_medium|share_plat|share_session_id|share_tag");
    private static final Pattern ANSWER=Pattern.compile("^/(?:question/\\d+/)?answers?/(\\d+)"),POST=Pattern.compile("^/(?:p|tardis/zm/art)/(\\d+)"),
        PIN=Pattern.compile("^/pin/(\\d+)"),QUESTION=Pattern.compile("^/question/(\\d+)"),NOTE_ID=Pattern.compile("^/(?:explore|discovery/item)/([\\w-]+)");
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss",Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    private static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final class Entry {
        final String title,url,link,group;
        final boolean linked;
        final JSONObject note;
        Entry(String title,String url,String link,boolean linked,String group,JSONObject note){
            this.title=title;this.url=url;this.link=link;this.linked=linked;this.group=group;this.note=note;
        }
    }
    static final class Parsed {
        final List<Entry> entries=new ArrayList<>();
        final List<String> issues=new ArrayList<>();
    }
    private static final class Unreadable extends Exception {
        Unreadable(String reason){super(reason);}
    }
    static Parsed read(InputStream in)throws Exception{
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        Archive.copy(in,buffer,16L<<20);
        byte[] bytes=buffer.toByteArray();
        Charset encoding=StandardCharsets.UTF_8;
        if(bytes.length>=2&&(bytes[0]==(byte)0xff&&bytes[1]==(byte)0xfe||bytes[0]==(byte)0xfe&&bytes[1]==(byte)0xff)){
            encoding=bytes[0]==(byte)0xff?StandardCharsets.UTF_16LE:StandardCharsets.UTF_16BE;
            bytes=Arrays.copyOfRange(bytes,2,bytes.length);
        }
        String raw;
        try{
            raw=encoding.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
        }catch(CharacterCodingException e){throw new IOException("文件不是 UTF-8 编码，请从慢读重新导出");}
        raw=raw.replaceFirst("^\uFEFF","").replace("\r\n","\n").replace('\r','\n');
        Parsed result=new Parsed();
        long[] last={-1};
        long now=System.currentTimeMillis();
        List<int[]> marks=new ArrayList<>();
        for(Matcher edges=EDGE.matcher(raw);edges.find();)
            marks.add(new int[]{edges.start(),edges.end(),raw.startsWith(START,edges.start())?1:0});
        // 慢读 prints a user-chosen separator between records: the text that follows most closed records.
        Map<String,Integer> gaps=new HashMap<>();
        String separator="";
        for(int i=0;i+1<marks.size();i++){
            if(marks.get(i)[2]!=0||marks.get(i+1)[2]!=1)continue;
            String gap=raw.substring(marks.get(i)[1],marks.get(i+1)[0]).trim();
            if(!gap.isEmpty()&&gaps.merge(gap,1,Integer::sum)>(gaps.getOrDefault(separator,0)))separator=gap;
        }
        int number=0,open=-1;
        for(int[] edge:marks){
            if(edge[2]==1){
                if(open>=0){
                    // A record that lost its end marker still has its complete text and note.
                    String body=raw.substring(open,edge[0]);
                    if(!separator.isEmpty())body=body.replaceAll("(?:\\s*"+Pattern.quote(separator)+")*\\s*$","");
                    collect(result,body,number,last,now,true);
                }
                number++;open=edge[1];
            }else if(open>=0){
                collect(result,raw.substring(open,edge[0]),number,last,now,false);
                open=-1;
            }
        }
        if(open>=0&&!raw.substring(open).trim().isEmpty())
            result.issues.add("文件末尾的第 "+number+" 条不完整，已跳过。导出可能没有完成，请重新导出后再导入一次");
        if(result.entries.isEmpty())throw new IOException(number==0?
            "没有识别到标注记录。\n\n请在慢读的「标注导出 Markdown 设置」里启用 LEAF-MARK-V1 模板，再到「标注」页全选并导出 Markdown。":
            "文件里的 "+number+" 条记录都无法识别。\n\n"+result.issues.get(0));
        return result;
    }
    private static void collect(Parsed result,String record,int number,long[] last,long now,boolean unclosed)throws Exception{
        try{
            result.entries.add(parse(record,number,last,now));
            if(unclosed)result.issues.add("第 "+number+" 条缺少结束标记，已按现有内容读取");
        }catch(Unreadable e){result.issues.add("第 "+number+" 条已跳过："+e.getMessage());}
    }
    private static Entry parse(String record,int number,long[] last,long now)throws Exception{
        int textAt=record.indexOf("\n"+TEXT+"\n");
        if(textAt<0)throw new Unreadable("找不到 [[TEXT]]");
        int end=record.endsWith("\n")?record.length()-1:record.length();
        int noteAt=record.indexOf("\n"+NOTE+"\n",textAt+1);
        if(noteAt<0||noteAt>=end)noteAt=-1;
        String quote=record.substring(textAt+TEXT.length()+2,noteAt<0?end:noteAt),memo=noteAt<0?"":record.substring(noteAt+NOTE.length()+2,end);
        if(quote.trim().isEmpty()&&memo.trim().isEmpty())throw new Unreadable("摘录和笔记都是空的");
        Map<String,String> meta=new HashMap<>();
        String header=record.substring(0,textAt);
        Matcher fields=META.matcher(header);
        int begin=0;String name=null;
        while(fields.find()){
            if(name!=null)meta.putIfAbsent(name,header.substring(begin,fields.start()-1));
            name=fields.group(1);begin=fields.end();
        }
        if(name!=null)meta.putIfAbsent(name,header.substring(begin));
        String url=meta.getOrDefault("LINK","").trim(),title=meta.getOrDefault("TITLE","").trim(),link="";
        try{
            URI uri=new URI(url);
            String scheme=uri.getScheme();
            if(uri.getHost()!=null&&uri.getRawUserInfo()==null&&("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme)))link=url;
        }catch(java.net.URISyntaxException e){
            // Addresses pasted from other apps sometimes keep spaces or unescaped Chinese characters.
            String fixed=repair(url);
            try{
                URI uri=new URI(fixed);
                String scheme=uri.getScheme();
                if(uri.getHost()!=null&&uri.getRawUserInfo()==null&&("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme)))link=fixed;
            }catch(java.net.URISyntaxException ignored){}
        }
        String group=link.isEmpty()?"text:"+(title.isEmpty()?"第"+number+"条":title):key(link);
        String created=meta.getOrDefault("CREATED","").trim();
        long stamp=time(created,meta);
        if(stamp<0)stamp=last[0]>0?last[0]:now;else last[0]=stamp;
        String rgb=color(meta.get("COLOR")),bg=color(meta.get("BGCOLOR")),fg=color(meta.get("TEXTCOLOR"));
        String line=meta.getOrDefault("UNDERLINE","").trim();
        // manduId keeps the 0.7.5 formula. Otherwise importing the same file again after an update would double every note.
        String id=hash(new JSONArray(Arrays.asList(legacyKey(url),stamp,quote,memo,rgb,bg,fg,line)).toString());
        JSONObject n=new JSONObject().put("text",quote).put("memo",memo).put("time",stamp)
            .put("color",palette(rgb.isEmpty()?(bg.isEmpty()?fg:bg):rgb)).put("under",!line.isEmpty())
            .put("manduId",id).put("manduCreated",created).put("manduTitle",title).put("manduUrl",url).put("sourceColor",rgb)
            .put("bgColor",bg).put("textColor",fg).put("underline",line);
        return new Entry(title.isEmpty()?(link.isEmpty()?"未命名文章":host(link)):title,url,link,!link.isEmpty(),group,n);
    }
    private static final String PUNCTUATION="._~:/?#[]@!$&'()*+,;=-";
    /** Percent-encodes everything a URI cannot contain, and leaves existing escapes alone. */
    private static String repair(String url){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<url.length();){
            int c=url.codePointAt(i);
            if(c=='%'&&i+2<url.length()&&hex(url.charAt(i+1))&&hex(url.charAt(i+2))){out.append(url,i,i+3);i+=3;continue;}
            i+=Character.charCount(c);
            if(c<128&&(Character.isLetterOrDigit(c)||PUNCTUATION.indexOf(c)>=0))out.append((char)c);
            else for(byte b:new String(Character.toChars(c)).getBytes(StandardCharsets.UTF_8))
                out.append('%').append(String.format(Locale.ROOT,"%02X",b&255));
        }
        return out.toString();
    }
    private static boolean hex(char c){return c>='0'&&c<='9'||c>='a'&&c<='f'||c>='A'&&c<='F';}
    private static String host(String link){
        try{return new URI(link).getHost();}catch(java.net.URISyntaxException e){return "未命名文章";}
    }
    private static long time(String created,Map<String,String> meta){
        // 0.7.5 read these two shapes only, and its note ids depend on the result.
        try{return LocalDateTime.parse(created,DATE).atZone(ZONE).toInstant().toEpochMilli();}catch(DateTimeException ignored){}
        try{
            return LocalDateTime.parse(String.format(Locale.ROOT,"%04d-%02d-%02d %02d:%02d:%02d",Integer.parseInt(meta.get("YEAR")),
                Integer.parseInt(meta.get("MONTH")),Integer.parseInt(meta.get("DAY")),Integer.parseInt(meta.get("HOUR")),
                Integer.parseInt(meta.get("MINUTE")),Integer.parseInt(meta.get("SECOND"))),DATE).atZone(ZONE).toInstant().toEpochMilli();
        }catch(RuntimeException ignored){}
        // Other 慢读 versions print single digits, another separator or a numeric timestamp.
        try{
            List<Long> found=new ArrayList<>();
            Matcher numbers=NUMBER.matcher(created);
            while(numbers.find())found.add(Long.parseLong(numbers.group()));
            if(found.size()==1&&(found.get(0)>=100_000_000_000L||created.trim().matches("\\d{10}"))){
                long stamp=found.get(0)>=100_000_000_000L?found.get(0):found.get(0)*1000;
                return stamp<4_102_444_800_000L?stamp:-1;
            }
            if(found.size()<3){
                found=new ArrayList<>();
                for(String field:new String[]{"YEAR","MONTH","DAY","HOUR","MINUTE","SECOND"}){
                    String digits=meta.getOrDefault(field,"").replaceAll("\\D","");
                    if(digits.isEmpty())break;
                    found.add(Long.parseLong(digits));
                }
            }
            if(found.size()<3)return -1;
            LocalDateTime date=LocalDateTime.of(found.get(0).intValue(),found.get(1).intValue(),found.get(2).intValue(),
                found.size()>3?found.get(3).intValue():0,found.size()>4?found.get(4).intValue():0,found.size()>5?found.get(5).intValue():0);
            return date.getYear()>=1990&&date.getYear()<=2100?date.atZone(ZONE).toInstant().toEpochMilli():-1;
        }catch(RuntimeException bad){return -1;}
    }
    private static String color(String s){
        String raw=s==null?"":s.trim().toLowerCase(Locale.ROOT).replaceFirst("^#","");
        if(raw.matches("[0-9a-f]{3}"))return ""+raw.charAt(0)+raw.charAt(0)+raw.charAt(1)+raw.charAt(1)+raw.charAt(2)+raw.charAt(2);
        if(raw.matches("[0-9a-f]{4}"))return ""+raw.charAt(0)+raw.charAt(0)+raw.charAt(1)+raw.charAt(1)+raw.charAt(2)+raw.charAt(2)+raw.charAt(3)+raw.charAt(3);
        return raw.matches("[0-9a-f]{6}|[0-9a-f]{8}")?raw:"";
    }
    /** Leaf's six swatches, chosen by hue so that 慢读's red is not filed under orange. */
    private static int palette(String rgb){
        if(rgb.isEmpty())return 0;
        int value=Integer.parseInt(rgb.substring(0,6),16),r=(value>>16)&255,g=(value>>8)&255,b=value&255;
        int high=Math.max(r,Math.max(g,b)),low=Math.min(r,Math.min(g,b)),span=high-low;
        if(high==0||span<38)return 0;
        float hue=high==r?(g-b)*60f/span:high==g?120f+(b-r)*60f/span:240f+(r-g)*60f/span;
        if(hue<0)hue+=360;
        return hue<15||hue>=270?3:hue<34?4:hue<75?0:hue<165?1:hue<199?5:2;
    }
    private static String hash(String content)throws Exception{
        return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));
    }
    /** Article identity that pairs an exported link with a saved one. */
    static String key(String url){
        try{
            URI uri=new URI(url.trim());
            String scheme=uri.getScheme(),host=uri.getHost();
            if(host==null||uri.getRawUserInfo()!=null||!("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme)))return url;
            host=host.toLowerCase(Locale.ROOT);
            String site=host.replaceFirst("^www\\.",""),path=uri.getRawPath().replaceFirst("/+$","");
            Matcher id;
            if(site.equals("zhihu.com")||site.endsWith(".zhihu.com")){
                if((id=ANSWER.matcher(path)).find())return "zhihu/answer/"+id.group(1);
                if((id=POST.matcher(path)).find())return "zhihu/p"+id.group(1);
                if((id=PIN.matcher(path)).find())return "zhihu/pin/"+id.group(1);
                if((id=QUESTION.matcher(path)).find())return "zhihu/question/"+id.group(1);
            }else if(site.equals("xiaohongshu.com")&&(id=NOTE_ID.matcher(path)).find())return "xiaohongshu.com/"+id.group(1);
            else if(host.equals("mp.weixin.qq.com")&&path.equals("/s")){
                Map<String,String> wechat=new HashMap<>();
                for(String param:parameters(uri)){
                    int at=param.indexOf('=');
                    if(at>0)wechat.put(param.substring(0,at),param.substring(at+1));
                }
                if(wechat.keySet().containsAll(Arrays.asList("__biz","mid","idx")))
                    return host+"/s?__biz="+wechat.get("__biz")+"&mid="+wechat.get("mid")+"&idx="+wechat.get("idx");
            }
            List<String> params=host.equals("mp.weixin.qq.com")&&path.matches("/s/[\\w-]+")?new ArrayList<>():parameters(uri);
            Collections.sort(params);
            return site+(uri.getPort()==-1?"":":"+uri.getPort())+path+(params.isEmpty()?"":"?"+String.join("&",params));
        }catch(Exception e){return url;}
    }
    private static List<String> parameters(URI uri){
        List<String> params=new ArrayList<>();
        String query=uri.getRawQuery();
        if(query!=null)for(String param:query.split("&",-1))
            if(!TRACKING.matcher(param.split("=",2)[0]).matches())params.add(param);
        return params;
    }
    /** The pairing rule of 0.7.5, kept only so that manduId stays stable. */
    private static String legacyKey(String url){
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
        Set<String> ids=new HashSet<>(),seen=new HashSet<>();
        for(int i=0;i<to.length();i++){
            JSONObject n=to.getJSONObject(i);
            ids.add(n.optString("manduId",""));
            if(n.has("manduId"))seen.add(signature(n));
        }
        int added=0;
        for(int i=0;i<from.length();i++){
            JSONObject n=from.getJSONObject(i);
            String id=n.optString("manduId","");
            // The signature also recognises a note that an earlier version filed under a different id.
            if(id.isEmpty()||ids.add(id)&&seen.add(signature(n))){to.put(n);added++;}
        }
        if(to.toString().length()>MAX_NOTES)throw new IOException("单篇文章标注超过拾页的存储上限");
        return added;
    }
    private static String signature(JSONObject n){
        return key(n.optString("manduUrl"))+"\n"+n.optLong("time")+"\n"+n.optString("text")+"\n"+n.optString("memo");
    }
}
