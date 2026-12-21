package studio.leaf.reader;

import android.content.SharedPreferences;
import java.io.*;
import java.nio.file.*;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

final class ManduImport {
    private static final String WAITING="manduWaiting";
    private final Main app;
    ManduImport(Main app){this.app=app;}

    private static final class Article {
        final File dir;
        final JSONObject meta;
        Article(File dir,JSONObject meta){this.dir=dir;this.meta=meta;}
        boolean excerptsOnly(){return meta.optBoolean(ManduMarks.EXCERPTS);}
    }

    private Map<String,List<Article>> index(){
        File[] dirs=app.items();
        Arrays.sort(dirs,Comparator.comparing(File::getName));
        Map<String,List<Article>> index=new LinkedHashMap<>();
        for(File dir:dirs)try{
            JSONObject meta=new JSONObject(Main.read(new File(dir,"meta")));
            String url=meta.optString("url");
            if(!url.isEmpty()&&new File(dir,"body").isFile()){
                List<Article> versions=index.computeIfAbsent(ManduMarks.key(url),k->new ArrayList<>());
                Article entry=new Article(dir,meta);
                if(entry.excerptsOnly())versions.add(entry);else versions.add(0,entry);
            }
        }catch(Exception ignored){}
        return index;
    }

    /** Links of annotated articles that still have no body. The caller queues them, and the pending queue saves them. */
    final List<String> missing=new ArrayList<>();

    String load(InputStream source)throws Exception{
        ManduMarks.Parsed parsed=ManduMarks.read(source);
        List<ManduMarks.Entry> entries=parsed.entries;
        Map<String,List<ManduMarks.Entry>> groups=new LinkedHashMap<>();
        for(ManduMarks.Entry entry:entries)groups.computeIfAbsent(entry.group,k->new ArrayList<>()).add(entry);
        Map<String,List<Article>> catalog=index();
        SharedPreferences.Editor changes=app.prefs.edit(),undo=app.prefs.edit();
        List<File> created=new ArrayList<>();
        Map<String,String> prevMarks=new LinkedHashMap<>();
        missing.clear();
        int added=0,matched=0,unlinked=0;
        long nextId=System.currentTimeMillis();
        boolean success=false;
        try{
            for(Map.Entry<String,List<ManduMarks.Entry>> group:groups.entrySet()){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                List<Article> versions=catalog.get(group.getKey());
                ManduMarks.Entry first=group.getValue().get(0);
                Article target=versions==null?null:versions.get(0);
                String url=first.linked?app.normalize(first.link):"";
                JSONArray incoming=new JSONArray();
                for(ManduMarks.Entry record:group.getValue())incoming.put(record.note);
                if(target==null){
                    String id;
                    do{id=Long.toString(nextId++);}while(new File(app.shelf,id).exists()||new File(app.shelf,"trash-"+id).exists());
                    File dir=new File(app.shelf,id);
                    JSONObject meta=new JSONObject().put("url",url).put("title",first.title)
                        .put("source","慢读标注").put("strategy","慢读标注").put(ManduMarks.EXCERPTS,true)
                        .put("date",new SimpleDateFormat("MM月dd日",Locale.CHINA).format(new Date()));
                    File staged=Files.createTempDirectory(app.shelf.toPath(),"mandu-").toFile();
                    try{
                        Main.write(new File(staged,"meta"),meta.toString());
                        Main.write(new File(staged,"body"),"<p>已导入此文章的慢读标注。正文保存后，标注会自动关联到原文。</p>"+
                            (Main.valid(url)?"<p><a href=\""+Main.escape(url)+"\">打开原网页</a></p>":""));
                        Files.move(staged.toPath(),dir.toPath(),StandardCopyOption.ATOMIC_MOVE);
                        created.add(dir);
                    }finally{Main.remove(staged);}
                    target=new Article(dir,meta);
                }
                String id=target.dir.getName(),pref="marks"+id;
                String before=app.field("marks",id);
                JSONArray notes=new JSONArray(before.isEmpty()?"[]":before);
                int count=ManduMarks.append(notes,incoming);
                if(count>0){
                    added+=count;
                    if(!target.excerptsOnly())matched+=count;else if(!Main.valid(url))unlinked+=count;
                    if(!prevMarks.containsKey(id))prevMarks.put(id,before);
                    if(!ShelfIndex.writeState(app.shelf,"marks",id,notes.toString()))throw new IOException("标注写入失败，请检查设备剩余空间");
                    changes.remove(pref);
                    if(app.prefs.contains(pref))undo.putString(pref,before);
                }
                // Collected on every import, so an article that failed to save last time is tried again.
                if(target.excerptsOnly()&&Main.valid(url)&&!missing.contains(url))missing.add(url);
            }
            if(!created.isEmpty())changes.putBoolean(WAITING,true);
            if(!changes.commit()){
                undo.commit();
                throw new IOException("标注写入失败，请检查设备剩余空间");
            }
            for(File dir:created)app.metaCache.invalidate(dir.getName());
            success=true;
        }finally{if(!success){
            missing.clear();
            for(Map.Entry<String,String> prev:prevMarks.entrySet())ShelfIndex.writeState(app.shelf,"marks",prev.getKey(),prev.getValue().isEmpty()?null:prev.getValue());
            for(File dir:created)Main.remove(dir);
        }}
        String report="读取 "+entries.size()+" 条，涉及 "+groups.size()+" 篇文章。\n新增 "+added+" 条，跳过重复 "+(entries.size()-added)+" 条。";
        if(matched>0)report+="\n已关联本地正文 "+matched+" 条。";
        if(!missing.isEmpty())report+="\n有 "+missing.size()+" 篇文章还没有正文，已加入待读自动保存，存好后标注会自动关联到原文。";
        if(unlinked>0)report+="\n"+unlinked+" 条标注所属的文章没有可用链接，已保留在标注列表。";
        if(!parsed.issues.isEmpty())
            report+="\n\n另有 "+parsed.issues.size()+" 条记录未能完整识别：\n"+android.text.TextUtils.join("\n",parsed.issues.subList(0,Math.min(3,parsed.issues.size())));
        return report;
    }

    /** Run on the shelf worker after committing a body. Copies marks before removing excerpt records. */
    void attach(File target,String... urls){
        Set<String> keys=new HashSet<>();
        for(String url:urls)if(url!=null&&!url.isEmpty())keys.add(ManduMarks.key(url));
        if(keys.isEmpty()||!app.prefs.getBoolean(WAITING,false))return;
        synchronized(app){attachLocked(target,keys);}
    }
    private void attachLocked(File target,Set<String> keys){
        try{
            ArrayList<Article> entries=new ArrayList<>();
            Map<String,List<Article>> catalog=index();
            for(String key:keys)for(Article article:catalog.getOrDefault(key,Collections.emptyList()))
                if(article.excerptsOnly())entries.add(article);
            if(entries.isEmpty()){
                if(catalog.values().stream().flatMap(Collection::stream).noneMatch(Article::excerptsOnly))
                    app.prefs.edit().remove(WAITING).apply();
                return;
            }
            String targetId=target.getName(),targetPref="marks"+targetId;
            String rawTarget=app.field("marks",targetId);
            JSONArray notes=new JSONArray(rawTarget.isEmpty()?"[]":rawTarget);
            for(Article entry:entries){
                String from=app.field("marks",entry.dir.getName());
                ManduMarks.append(notes,new JSONArray(from.isEmpty()?"[]":from));
            }
            if(!ShelfIndex.writeState(app.shelf,"marks",targetId,notes.toString()))return;
            app.prefs.edit().remove(targetPref).apply();
            for(Article entry:entries)retire(entry);
            app.metaCache.invalidate(targetId);
        }catch(Exception ignored){
            // Keep the excerpt entries available if the target cannot store all notes.
        }
    }
    void reconcile(){
        Map<String,List<Article>> catalog=index();
        app.prefs.edit().putBoolean(WAITING,catalog.values().stream().flatMap(Collection::stream).anyMatch(Article::excerptsOnly)).apply();
        for(List<Article> versions:catalog.values()){
            Article latest=versions.get(0);
            if(!latest.excerptsOnly()&&versions.stream().anyMatch(Article::excerptsOnly))
                attach(latest.dir,latest.meta.optString("url"));
        }
    }
    private void retire(Article entry)throws IOException{
        String id=entry.dir.getName();
        if(new File(entry.dir,"original").exists()){
            Files.move(entry.dir.toPath(),new File(app.shelf,"trash-"+id).toPath(),StandardCopyOption.ATOMIC_MOVE);
            return;
        }
        File moved=new File(app.shelf,"mandu-merged-"+UUID.randomUUID());
        Files.move(entry.dir.toPath(),moved.toPath(),StandardCopyOption.ATOMIC_MOVE);
        app.metaCache.invalidate(id);
        SharedPreferences.Editor cleanup=app.prefs.edit();
        for(String field:ShelfMerge.FIELDS)cleanup.remove(field+id);
        cleanup.apply();
        Main.remove(moved);
    }
}
