package studio.leaf.reader;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

final class ShelfMergeTest {
    static final String ANSWER="https://zhihu.example/question/7/answer/123";
    static final String NEW="https://zhihu.example/p/456";
    static final String TRASH="https://zhihu.example/p/789";
    static final String ORIGINAL="<p>离线正文，标注可以定位。</p>";
    static final String EDITED="<p>对方编辑了离线正文。</p>";

    static final class Shelf {
        final File dir;
        final Map<String,Object> props=new HashMap<>();
        Shelf(File root,String name)throws IOException{dir=Files.createDirectory(root.toPath().resolve(name)).toFile();}
        File add(String id,String url,String html)throws Exception{
            File entry=Files.createDirectory(dir.toPath().resolve(id)).toFile();
            put(entry,"body",html);
            put(entry,"meta",new JSONObject().put("title","测试文章").put("url",url).toString());
            return entry;
        }
        void saveZip(File archive)throws Exception{
            File[] articles=dir.listFiles(f->f.getName().matches("[0-9]+"));
            Map<String,String> data=new HashMap<>();
            for(File article:articles){
                data.put(article.getName(),ShelfMerge.properties(props,article.getName()).toString());
            }
            Archive.backup(new FileOutputStream(archive),articles,data);
        }
        ShelfMerge.Plan prepare(File zip,File stage)throws Exception{
            return ShelfMerge.prepare(Archive.unpack(new FileInputStream(zip),stage),dir,props,
                url->url.split("\\?",2)[0]);
        }
        boolean save(Map<String,JSONObject> input)throws Exception{
            for(Map.Entry<String,JSONObject> entry:input.entrySet()){
                for(String field:ShelfMerge.FIELDS){
                    String key=field+entry.getKey();
                    if(entry.getValue().has(field))props.put(key,entry.getValue().get(field));
                    else props.remove(key);
                }
            }
            return true;
        }
        int count(){return Objects.requireNonNull(dir.listFiles(f->f.getName().matches("[0-9]+"))).length;}
    }

    static void put(File dir,String file,String text)throws IOException{
        Files.write(new File(dir,file).toPath(),text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    static String get(File dir,String file)throws IOException{
        return new String(Files.readAllBytes(new File(dir,file).toPath()),java.nio.charset.StandardCharsets.UTF_8);
    }
    static void check(boolean condition,String message){
        if(!condition)throw new AssertionError(message);
    }

    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("leaf-merge-test").toFile();
        try{
            Shelf left=new Shelf(root,"left"),right=new Shelf(root,"right");
            File base=left.add("500",ANSWER,ORIGINAL);
            File received=right.add("100",ANSWER+"?tracking=abc",ORIGINAL);
            right.add("200",ANSWER,EDITED);
            right.add("500",NEW,"<p>只有对端拥有的内容。</p>");
            left.add("trash-789",TRASH,"<p>用户移入回收站。</p>");
            right.add("789",TRASH,"<p>对端仍然保留这篇。</p>");
            put(base,"links","[\"https://img.example/i0\",\"https://img.example/i1\"]");
            put(received,"links",get(base,"links"));
            put(base,"i0","本机图片");
            put(received,"i1","另一张图片");
            left.props.put("tag500","本机");
            left.props.put("marks500","[{\"text\":\"共同摘录\",\"memo\":\"笔记\"},{\"text\":\"左边\"}]");
            left.props.put("seen500",100L);
            left.props.put("pct500",23);
            right.props.put("tag100","对端");
            right.props.put("marks100","[{\"memo\":\"笔记\",\"text\":\"共同摘录\"},{\"text\":\"右边\"}]");
            right.props.put("seen100",300L);
            right.props.put("pct100",70);
            right.props.put("collectAt100",1685060000000L);
            right.props.put("star100",true);

            File archive=new File(root,"peer.zip");
            right.saveZip(archive);
            ShelfMerge.Plan plan=left.prepare(archive,new File(root,"initial"));
            check(plan.added==2&&plan.merged==1&&plan.conflicts==1&&plan.trashed==1,plan.report());
            check(left.count()==1&&!new File(base,"i1").exists(),"planning must preserve live content");

            try{
                plan.apply(records->false);
                throw new AssertionError("save failure must roll back");
            }catch(IOException expected){
                check(left.count()==1&&!new File(base,"i1").exists(),"partial install left after failure");
                check(get(base,"body").equals(ORIGINAL),"original body changed");
            }

            plan=left.prepare(archive,new File(root,"retry"));
            plan.apply(left::save);
            check(left.count()==3,"wrong result count");
            check(new JSONArray((String)left.props.get("marks500")).length()==3,"notes not merged or duplicated");
            check(left.props.get("pct500").equals(70),"newest position was not transferred");
            check(left.props.get("collectAt500").equals(1685060000000L),"collection time dropped");
            check(left.props.get("star500").equals(true),"favorite dropped");
            check(left.props.get("tag500").equals("本机，对端"),"tag lost");
            check(get(base,"i0").equals("本机图片")&&get(base,"i1").equals("另一张图片"),"offline image missing");
            check(get(new File(left.dir,"trash-789"),"body").contains("移入回收站"),"trash changed");
            ShelfMerge.Plan repeat=left.prepare(archive,new File(root,"repeat"));
            check(repeat.changes.isEmpty(),"repeated sync should leave an identical shelf");

            File reverse=new File(root,"reverse.zip");
            left.saveZip(reverse);
            ShelfMerge.Plan reversePlan=right.prepare(reverse,new File(root,"peer-receive"));
            reversePlan.apply(right::save);
            check(get(received,"i0").equals("本机图片"),"bidirectional asset copy failed");
            check(new JSONArray((String)right.props.get("marks100")).length()==3,"bidirectional note union failed");

            File truncated=new File(root,"interrupted.zip");
            byte[] zip=Files.readAllBytes(archive.toPath());
            Files.write(truncated.toPath(),Arrays.copyOf(zip,zip.length/2));
            try{
                left.prepare(truncated,new File(root,"truncated"));
                throw new AssertionError("interrupted archive was accepted");
            }catch(IOException expected){check(left.count()==3,"truncation changed the live shelf");}

            File divergent=right.add("990",ANSWER,ORIGINAL);
            put(divergent,"i0","内容不同的同号图片");
            right.saveZip(archive);
            ShelfMerge.Plan variants=left.prepare(archive,new File(root,"image-conflict"));
            check(variants.added==1&&variants.conflicts==1,"different artwork must be saved as a version");

            System.out.println("PASS duplicate URL across devices, note union, newest progress, collection timestamp, photo merge, conflicts, trash, rollback, truncation and repeat");
        }finally{delete(root);}
    }

    static void delete(File dir){
        File[] children=dir.listFiles();
        if(children!=null)for(File child:children)delete(child);
        dir.delete();
    }
}
