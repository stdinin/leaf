package studio.leaf.reader;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.json.*;

/** Plans a loss-averse merge from an authenticated, fully received archive. */
final class ShelfMerge {
    static final String[] FIELDS={"cat","tag","name","summary","marks","spot","outline","star","done","seen","pct","scroll","favorite","progressAt","collectAt","collectDay"};
    static final Set<String> BOOLEANS=new HashSet<>(Arrays.asList("star","done","favorite","collectDay"));
    static final Set<String> TIMES=new HashSet<>(Arrays.asList("seen","progressAt","collectAt"));
    static final Set<String> INTEGERS=new HashSet<>(Arrays.asList("pct","scroll"));
    private static final String[] EDITED={"name","summary","outline"};
    private static final String[] POSITION={"spot","pct","scroll","progressAt"};
    static final Pattern ACTIVE_HTML=Pattern.compile("(?i)<\\s*(iframe|script|object|style|form|input|video|audio|link|meta|base|svg|embed)\\b");

    interface SaveState {boolean save(Map<String,JSONObject> records)throws Exception;}

    private static final class Record {
        final File dir;
        final JSONObject meta, props;
        final Map<String,File> assets=new TreeMap<>();
        final Map<String,File> additions=new TreeMap<>();
        String bodyHash;
        String localId;
        boolean dirty, added;
        Record(File dir, JSONObject props)throws Exception{
            this.dir=dir;
            this.props=props;
            meta=new JSONObject(read(new File(dir,"meta")));
            meta.getString("title");
            File[] files=dir.listFiles();
            if(files==null)throw new IOException("无法读取文章文件");
            for(File f:files){
                if(f.isFile()&&f.getName().matches("i[0-9]{1,5}|original|snapshot|links"))assets.put(f.getName(),f);
            }
        }
        String bodyHash()throws Exception{
            if(bodyHash==null)bodyHash=digest(new File(dir,"body"));
            return bodyHash;
        }
        String key(Function<String,String> urlKey)throws Exception{
            String url=meta.optString("url").trim();
            return url.isEmpty()?"local:"+bodyHash()+":"+meta.optString("title"):"url:"+urlKey.apply(url);
        }
    }

    static final class Plan {
        final File shelf;
        final List<Record> changes=new ArrayList<>();
        int added,merged,conflicts,trashed;
        Plan(File shelf){this.shelf=shelf;}

        String report(){
            return "新增 "+added+" 篇，合并 "+merged+" 篇"+
                (conflicts>0?"，其中 "+conflicts+" 篇为冲突版本":"")+
                (trashed>0?"，保留本机回收站 "+trashed+" 篇":"");
        }

        void apply(SaveState saveState)throws Exception{apply(saveState,null);}
        void apply(SaveState saveState,Archive.Count count)throws Exception{
            int done=0;
            List<File> installed=new ArrayList<>();
            Map<File,byte[]> oldMeta=new LinkedHashMap<>();
            Map<String,JSONObject> states=new LinkedHashMap<>();
            try{
                for(Record record:changes){
                    if(count!=null)count.update(done++,changes.size());
                    File target=new File(shelf,record.localId);
                    if(record.added){
                        if(target.exists()||new File(shelf,"trash-"+record.localId).exists())
                            throw new IOException("文章编号冲突");
                        for(Map.Entry<String,File> asset:record.additions.entrySet()){
                            Files.copy(asset.getValue().toPath(),new File(record.dir,asset.getKey()).toPath());
                        }
                        Path metadata=new File(record.dir,"meta").toPath();
                        Files.write(metadata,record.meta.toString().getBytes(StandardCharsets.UTF_8));
                        Files.delete(new File(record.dir,"prefs").toPath());
                        Files.move(record.dir.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
                        installed.add(target);
                    }else{
                        for(Map.Entry<String,File> asset:record.additions.entrySet()){
                            File dest=new File(target,asset.getKey());
                            if(dest.exists()){
                                if(!digest(dest).equals(digest(asset.getValue())))
                                    throw new IOException("图片在同步时发生变化");
                                continue;
                            }
                            Path temp=Files.createTempFile(target.toPath(),".sync-",".part");
                            try{
                                Files.copy(asset.getValue().toPath(),temp,StandardCopyOption.REPLACE_EXISTING);
                                Files.move(temp,dest.toPath());
                                installed.add(dest);
                            }finally{Files.deleteIfExists(temp);}
                        }
                        File metadata=new File(target,"meta");
                        byte[] previous=Files.readAllBytes(metadata.toPath());
                        byte[] next=record.meta.toString().getBytes(StandardCharsets.UTF_8);
                        if(!Arrays.equals(previous,next)){
                            oldMeta.put(metadata,previous);
                            atomic(metadata,next);
                        }
                    }
                    states.put(record.localId,record.props);
                }
                if(!states.isEmpty()&&!saveState.save(states))throw new IOException("保存同步状态失败");
            }catch(Exception failure){
                for(Map.Entry<File,byte[]> previous:oldMeta.entrySet()){
                    try{atomic(previous.getKey(),previous.getValue());}catch(IOException e){failure.addSuppressed(e);}
                }
                for(File path:installed)Archive.deleteTree(path);
                throw failure;
            }
        }
    }

    static Plan prepare(File[] incoming,File shelf,Map<String,?> localState,Function<String,String> urlKey)throws Exception{
        return prepare(incoming,shelf,localState,urlKey,null);
    }
    static Plan prepare(File[] incoming,File shelf,Map<String,?> localState,Function<String,String> urlKey,Archive.Count count)throws Exception{
        int checked=0;
        Plan plan=new Plan(shelf);
        Map<String,List<Record>> index=new HashMap<>();
        Set<String> inTrash=new HashSet<>();
        Set<String> taken=new HashSet<>();
        File[] existing=shelf.listFiles(f->f.getName().matches("(trash-)?[0-9]+"));
        if(existing==null)throw new IOException("无法读取书架");
        for(File dir:existing){
            if(count!=null)count.update(checked++,existing.length+incoming.length);
            String id=dir.getName().replaceFirst("^trash-","");
            taken.add(id);
            Record record=new Record(dir,properties(localState,id));
            if(dir.getName().startsWith("trash-"))inTrash.add(record.key(urlKey));
            else{
                record.localId=id;
                index.computeIfAbsent(record.key(urlKey),key->new ArrayList<>()).add(record);
            }
        }

        long nextId=System.currentTimeMillis();
        Arrays.sort(incoming,Comparator.comparing(File::getName));
        for(File dir:incoming){
            if(count!=null)count.update(checked++,existing.length+incoming.length);
            JSONObject prefs=new JSONObject(read(new File(dir,"prefs")));
            validate(dir,prefs);
            Record remote=new Record(dir,prefs);
            String key=remote.key(urlKey);
            List<Record> versions=index.computeIfAbsent(key,k->new ArrayList<>());
            if(versions.isEmpty()&&inTrash.contains(key)){plan.trashed++;continue;}
            Record match=null;
            for(Record candidate:versions){
                if(compatible(candidate,remote)){match=candidate;break;}
            }
            if(match!=null){
                boolean changed=merge(match,remote);
                if(changed&&!match.added&&!match.dirty){
                    match.dirty=true;
                    plan.changes.add(match);
                    plan.merged++;
                }
            }else{
                remote.localId=dir.getName();
                if(!taken.add(remote.localId)){
                    do{remote.localId=Long.toString(nextId++);}while(!taken.add(remote.localId));
                }
                if(!remote.meta.has("importedAt")&&!dir.getName().equals("1"))
                    remote.meta.put("importedAt",Long.parseLong(dir.getName()));
                updateMissing(remote);
                remote.added=true;
                if(!versions.isEmpty()){
                    remote.meta.put("syncVariant",true);
                    plan.conflicts++;
                }
                versions.add(remote);
                plan.changes.add(remote);
                plan.added++;
            }
        }
        return plan;
    }

    private static void validate(File dir,JSONObject props)throws Exception{
        File body=new File(dir,"body");
        if(body.length()>(32L<<20)||ACTIVE_HTML.matcher(read(body)).find())throw new IOException("正文格式异常");
        for(String key:FIELDS){
            if(!props.has(key))continue;
            Object value=props.opt(key);
            if(BOOLEANS.contains(key)){
                if(!(value instanceof Boolean))throw new IOException("标记格式异常");
            }else if(TIMES.contains(key)||INTEGERS.contains(key)){
                if(!(value instanceof Number)||((Number)value).longValue()<0)
                    throw new IOException("时间或位置格式异常");
            }else{
                if(!(value instanceof String))throw new IOException("文章属性格式异常");
                if(key.equals("marks"))notes((String)value);
                if((key.equals("outline")||key.equals("spot"))&&!((String)value).isEmpty())
                    new JSONObject((String)value);
            }
        }
        File links=new File(dir,"links");
        if(links.isFile()){
            JSONArray urls=new JSONArray(read(links));
            for(int i=0;i<urls.length();i++)urls.getString(i);
        }
    }

    static JSONObject properties(Map<String,?> state,String id)throws JSONException{
        JSONObject result=new JSONObject();
        for(String field:FIELDS){
            Object value=state.get(field+id);
            if(value!=null)result.put(field,value);
        }
        return result;
    }

    private static boolean compatible(Record local,Record remote)throws Exception{
        if(!local.bodyHash().equals(remote.bodyHash()))return false;
        for(String key:EDITED){
            String left=local.props.optString(key),right=remote.props.optString(key);
            if(!left.isEmpty()&&!right.isEmpty()&&!left.equals(right))return false;
        }
        for(Map.Entry<String,File> asset:remote.assets.entrySet()){
            File other=local.assets.get(asset.getKey());
            if(other!=null&&!digest(other).equals(digest(asset.getValue())))return false;
        }
        return true;
    }

    private static boolean merge(Record local,Record remote)throws Exception{
        String old=local.props.toString();
        for(String key:EDITED){
            if(local.props.optString(key).isEmpty()&&!remote.props.optString(key).isEmpty())
                local.props.put(key,remote.props.getString(key));
        }
        for(String key:new String[]{"cat","tag"}){
            Set<String> names=new LinkedHashSet<>();
            for(String joined:new String[]{local.props.optString(key),remote.props.optString(key)})
                for(String name:joined.split("[,，]"))if(!name.trim().isEmpty())names.add(name.trim());
            if(!names.isEmpty())local.props.put(key,String.join("，",names));
        }
        for(String key:new String[]{"star","done","favorite"}){
            if(remote.props.optBoolean(key)&&!local.props.optBoolean(key))local.props.put(key,true);
        }
        JSONArray noteList=notes(local.props.optString("marks"));
        JSONArray more=notes(remote.props.optString("marks"));
        Set<String> seen=new HashSet<>();
        for(int i=0;i<noteList.length();i++)seen.add(canonicalJson(noteList.get(i)));
        int count=noteList.length();
        for(int i=0;i<more.length();i++){
            Object note=more.get(i);
            if(seen.add(canonicalJson(note)))noteList.put(note);
        }
        if(noteList.length()>count)local.props.put("marks",noteList.toString());

        long localPosition=local.props.optLong("progressAt",local.props.optLong("seen"));
        long remotePosition=remote.props.optLong("progressAt",remote.props.optLong("seen"));
        if(hasPosition(remote.props)&&(!hasPosition(local.props)||remotePosition>localPosition)){
            for(String key:POSITION){
                if(remote.props.has(key))local.props.put(key,remote.props.get(key));
                else local.props.remove(key);
            }
        }
        if(remote.props.optLong("seen")>local.props.optLong("seen"))
            local.props.put("seen",remote.props.getLong("seen"));
        long remoteDate=remote.props.optLong("collectAt"),localDate=local.props.optLong("collectAt");
        if(remoteDate>0&&(remoteDate>localDate||remoteDate==localDate&&local.props.optBoolean("collectDay")&&!remote.props.optBoolean("collectDay"))){
            local.props.put("collectAt",remoteDate).put("collectDay",remote.props.optBoolean("collectDay"));
        }

        boolean addedAsset=false;
        for(Map.Entry<String,File> entry:remote.assets.entrySet()){
            if(local.assets.putIfAbsent(entry.getKey(),entry.getValue())==null){
                local.additions.put(entry.getKey(),entry.getValue());
                addedAsset=true;
            }
        }
        if(addedAsset)updateMissing(local);
        return addedAsset||!old.equals(local.props.toString());
    }

    private static boolean hasPosition(JSONObject props){
        return props.has("spot")||props.optInt("scroll")>0||props.optInt("pct")>0;
    }

    private static void updateMissing(Record record)throws Exception{
        File links=record.assets.get("links");
        if(links==null)return;
        int missing=0;
        JSONArray urls=new JSONArray(read(links));
        for(int i=0;i<urls.length();i++)if(!record.assets.containsKey("i"+i))missing++;
        record.meta.put("missing",missing);
    }

    private static JSONArray notes(String raw)throws JSONException{
        JSONArray list=new JSONArray(raw.isEmpty()?"[]":raw);
        for(int i=0;i<list.length();i++)list.getJSONObject(i);
        return list;
    }

    private static String canonicalJson(Object value)throws JSONException{
        if(value instanceof JSONObject){
            JSONObject object=(JSONObject)value;
            List<String> keys=new ArrayList<>();
            object.keys().forEachRemaining(keys::add);
            Collections.sort(keys);
            StringJoiner out=new StringJoiner(",","{","}");
            for(String key:keys)out.add(JSONObject.quote(key)+":"+canonicalJson(object.get(key)));
            return out.toString();
        }
        if(value instanceof JSONArray){
            JSONArray array=(JSONArray)value;
            StringJoiner out=new StringJoiner(",","[","]");
            for(int i=0;i<array.length();i++)out.add(canonicalJson(array.get(i)));
            return out.toString();
        }
        return value instanceof String?JSONObject.quote((String)value):String.valueOf(value);
    }

    private static String read(File path)throws IOException{
        return new String(Files.readAllBytes(path.toPath()),StandardCharsets.UTF_8);
    }

    private static String digest(File file)throws Exception{
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream source=new FileInputStream(file)){
            byte[] buffer=new byte[32768];int read;
            while((read=source.read(buffer))!=-1)digest.update(buffer,0,read);
        }
        return Base64.getEncoder().encodeToString(digest.digest());
    }

    private static void atomic(File dest,byte[] data)throws IOException{
        Path temp=Files.createTempFile(dest.getParentFile().toPath(),".sync-",".part");
        try{
            Files.write(temp,data);
            Files.move(temp,dest.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(temp);}
    }

}
