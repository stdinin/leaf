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
    static final String[] FIELDS={"cat","tag","name","summary","marks","spot","outline","star","done","seen","pct","scroll","favorite","progressAt","collectAt","collectDay","collectApprox"};
    static final Set<String> BOOLEANS=new HashSet<>(Arrays.asList("star","done","favorite","collectDay","collectApprox"));
    static final Set<String> TIMES=new HashSet<>(Arrays.asList("seen","progressAt","collectAt"));
    static final Set<String> INTEGERS=new HashSet<>(Arrays.asList("pct","scroll"));
    private static final String[] EDITED={"name","summary","outline"};
    private static final String[] POSITION={"spot","pct","scroll","progressAt"};
    static final Pattern ACTIVE_HTML=Pattern.compile("(?i)<\\s*(iframe|script|object|style|form|input|video|audio|link|meta|base|svg|embed)\\b");
    static final int MAX_NOTES=2_000_000;
    static final long MIN_COLLECT_TIME=1262304000000L;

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
                String rawMarks=remote.props.optString("marks");
                if(rawMarks.length()>MAX_NOTES)remote.props.put("marks",mergeMarks(rawMarks,""));
                remote.added=true;
                if(!versions.isEmpty()){
                    remote.meta.put("syncVariant",true);
                    remote.meta.put("syncAt",System.currentTimeMillis());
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
        String localMarks=local.props.optString("marks"),remoteMarks=remote.props.optString("marks");
        if(!localMarks.isEmpty()||!remoteMarks.isEmpty()){
            String merged=mergeMarks(localMarks,remoteMarks);
            if(!merged.equals(localMarks)&&!(localMarks.isEmpty()&&merged.equals("[]")))
                local.props.put("marks",merged);
        }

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
        boolean remoteExact=remoteDate>0&&!remote.props.optBoolean("collectApprox");
        boolean localExact=localDate>0&&!local.props.optBoolean("collectApprox");
        if(remoteExact){
            if(!localExact||remoteDate>localDate||remoteDate==localDate&&local.props.optBoolean("collectDay")&&!remote.props.optBoolean("collectDay")){
                local.props.put("collectAt",remoteDate).put("collectDay",remote.props.optBoolean("collectDay"));
                local.props.remove("collectApprox");
            }
        }else if(remoteDate>0&&!localExact&&remoteDate>localDate){
            local.props.put("collectAt",remoteDate).put("collectDay",false).put("collectApprox",true);
        }

        boolean addedAsset=false;
        for(Map.Entry<String,File> entry:remote.assets.entrySet()){
            if(local.assets.putIfAbsent(entry.getKey(),entry.getValue())==null){
                local.additions.put(entry.getKey(),entry.getValue());
                addedAsset=true;
            }
        }
        if(addedAsset)updateMissing(local);
        boolean metaChanged=mergeMetaDate(local.meta,remote.meta,"edited",true)
            |mergeMetaDate(local.meta,remote.meta,"published",false);
        return addedAsset||metaChanged||!old.equals(local.props.toString());
    }

    static boolean mergeMetaDate(JSONObject localMeta,JSONObject remoteMeta,String key,boolean preferNewer)throws JSONException{
        if(localMeta==null||remoteMeta==null)return false;
        String rv=remoteMeta.optString(key,"").trim();
        if(!rv.matches("\\d{4}-\\d{2}-\\d{2}"))return false;
        String lv=localMeta.optString(key,"").trim();
        if(!lv.matches("\\d{4}-\\d{2}-\\d{2}")){
            localMeta.put(key,rv);
            return true;
        }
        if(rv.equals(lv))return false;
        if((preferNewer&&rv.compareTo(lv)>0)||(!preferNewer&&rv.compareTo(lv)<0)){
            localMeta.put(key,rv);
            return true;
        }
        return false;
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

    static String mergeMarks(String a,String b)throws JSONException{
        JSONArray left=notes(a),right=notes(b);
        List<JSONObject> slots=new ArrayList<>(left.length()+right.length());
        Map<String,Integer> byKey=new HashMap<>();
        boolean changed=false;
        for(int i=0;i<left.length();i++){
            if(ingestNote(slots,byKey,left.getJSONObject(i),false))changed=true;
        }
        for(int i=0;i<right.length();i++){
            if(ingestNote(slots,byKey,right.getJSONObject(i),true))changed=true;
        }
        List<JSONObject> kept=new ArrayList<>(slots.size());
        for(JSONObject o:slots)if(o!=null)kept.add(o);
        if(pruneToLimit(kept,MAX_NOTES))changed=true;
        if(!changed&&(a==null||a.length()<=MAX_NOTES))return (a==null||a.isEmpty())?"[]":a;
        JSONArray out=new JSONArray();
        for(JSONObject o:kept)out.put(o);
        return out.toString();
    }

    private static boolean ingestNote(List<JSONObject> slots,Map<String,Integer> byKey,JSONObject note,boolean fromRight)throws JSONException{
        List<String> keys=noteKeys(note);
        int target=-1;
        List<Integer> extra=null;
        for(String k:keys){
            Integer hit=byKey.get(k);
            if(hit==null)continue;
            if(target<0)target=hit;
            else if(hit!=target){
                if(extra==null)extra=new ArrayList<>(1);
                if(!extra.contains(hit))extra.add(hit);
            }
        }
        if(target<0){
            int idx=slots.size();
            slots.add(note);
            for(String k:keys)byKey.put(k,idx);
            return fromRight;
        }
        JSONObject winner=slots.get(target);
        boolean replaced=false;
        String extraMandu="";
        if(extra!=null){
            for(int other:extra){
                JSONObject alt=slots.get(other);
                if(alt!=null){
                    if(extraMandu.isEmpty())extraMandu=str(alt,"manduId");
                    if(preferNote(winner,alt)){winner=alt;replaced=true;}
                }
                slots.set(other,null);
                for(Map.Entry<String,Integer> e:byKey.entrySet())
                    if(e.getValue()==other)e.setValue(target);
            }
            replaced=true;
        }
        if(preferNote(winner,note)){
            if(extraMandu.isEmpty())extraMandu=str(winner,"manduId");
            winner=note;
            replaced=true;
        }else if(extraMandu.isEmpty()){
            extraMandu=str(note,"manduId");
        }
        if(winner.optBoolean("deleted")&&str(winner,"manduId").isEmpty()&&!extraMandu.isEmpty()&&!str(winner,"id").equals("m:"+extraMandu)){
            winner=new JSONObject(winner.toString()).put("manduId",extraMandu);
            replaced=true;
        }
        slots.set(target,winner);
        for(String k:keys)byKey.put(k,target);
        return replaced||!fromRight;
    }

    private static List<String> noteKeys(JSONObject o)throws JSONException{
        String id=str(o,"id"),mandu=str(o,"manduId");
        List<String> keys=new ArrayList<>(2);
        if(!id.isEmpty())keys.add(id);
        if(!mandu.isEmpty()){
            String mk="m:"+mandu;
            if(!mk.equals(id))keys.add(mk);
        }
        if(keys.isEmpty())keys.add("\0"+canonicalJson(o));
        return keys;
    }

    private static String str(JSONObject o,String key){
        return o.isNull(key)?"":o.optString(key,"").trim();
    }

    private static long noteTime(JSONObject o){
        return o.optBoolean("deleted")?o.optLong("deletedAt",o.optLong("time")):o.optLong("updatedAt",o.optLong("time"));
    }

    private static boolean preferNote(JSONObject cur,JSONObject cand)throws JSONException{
        long tc=noteTime(cur),tn=noteTime(cand);
        if(tn!=tc)return tn>tc;
        boolean dc=cur.optBoolean("deleted"),dn=cand.optBoolean("deleted");
        if(dc!=dn)return dc;
        return canonicalJson(cand).length()>canonicalJson(cur).length();
    }

    private static boolean pruneToLimit(List<JSONObject> list,int limit){
        int count=list.size();
        if(count==0)return false;
        int[] lengths=new int[count];
        long total=2;
        for(int i=0;i<count;i++){
            lengths[i]=list.get(i).toString().length();
            total+=lengths[i]+(i>0?1:0);
        }
        if(total<=limit)return false;
        boolean[] drop=new boolean[count];
        int remaining=count;
        List<Integer> tombstones=new ArrayList<>();
        for(int i=0;i<count;i++)if(list.get(i).optBoolean("deleted"))tombstones.add(i);
        Collections.sort(tombstones,(i,j)->{
            int c=Long.compare(noteTime(list.get(i)),noteTime(list.get(j)));
            return c!=0?c:Integer.compare(i,j);
        });
        for(int idx:tombstones){
            if(total<=limit)break;
            drop[idx]=true;
            remaining--;
            total-=lengths[idx]+(remaining>0?1:0);
        }
        if(total>limit){
            List<Integer> active=new ArrayList<>();
            for(int i=0;i<count;i++)if(!drop[i])active.add(i);
            Collections.sort(active,(i,j)->{
                int c=Long.compare(noteTime(list.get(i)),noteTime(list.get(j)));
                return c!=0?c:Integer.compare(j,i);
            });
            for(int idx:active){
                if(total<=limit)break;
                drop[idx]=true;
                remaining--;
                total-=lengths[idx]+(remaining>0?1:0);
            }
        }
        List<JSONObject> kept=new ArrayList<>(remaining);
        for(int i=0;i<count;i++)if(!drop[i])kept.add(list.get(i));
        list.clear();
        list.addAll(kept);
        return true;
    }

    private static JSONArray notes(String raw)throws JSONException{
        JSONArray list=new JSONArray(raw==null||raw.isEmpty()?"[]":raw);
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

    static Map<String,Long> computeOrderAnchors(List<String> keys,Map<String,Long> existingExact,Map<String,Long> existingApprox,long nowMs){
        Map<String,Long> out=new LinkedHashMap<>();
        if(keys==null||keys.isEmpty())return out;
        List<String> list=new ArrayList<>(keys.size());
        Set<String> seen=new HashSet<>(keys.size());
        for(String k:keys)if(k!=null&&!k.isEmpty()&&seen.add(k))list.add(k);
        int n=list.size();
        if(n==0)return out;

        long[] anchor=new long[n];
        boolean[] isExact=new boolean[n];
        for(int i=0;i<n;i++){
            String k=list.get(i);
            Long ex=existingExact==null?null:existingExact.get(k);
            if(ex!=null&&ex>0){anchor[i]=ex;isExact[i]=true;}
            else{
                Long ap=existingApprox==null?null:existingApprox.get(k);
                if(ap!=null&&ap>0)anchor[i]=ap;
            }
        }

        // Ignore approx anchors that break descending order against exact or newer anchors.
        long minExactBefore=Long.MAX_VALUE;
        for(int i=0;i<n;i++){
            if(isExact[i])minExactBefore=Math.min(minExactBefore,anchor[i]);
            else if(anchor[i]>0&&anchor[i]>=minExactBefore)anchor[i]=0;
        }
        long maxExactAfter=0;
        for(int i=n-1;i>=0;i--){
            if(isExact[i])maxExactAfter=Math.max(maxExactAfter,anchor[i]);
            else if(anchor[i]>0&&anchor[i]<=maxExactAfter)anchor[i]=0;
        }
        long prevAnchor=Long.MAX_VALUE;
        for(int i=0;i<n;i++){
            if(anchor[i]<=0)continue;
            if(!isExact[i]&&anchor[i]>=prevAnchor){anchor[i]=0;continue;}
            prevAnchor=Math.min(prevAnchor,anchor[i]);
        }

        List<Integer> anchorIdx=new ArrayList<>();
        for(int i=0;i<n;i++)if(anchor[i]>0)anchorIdx.add(i);

        long[] values=Arrays.copyOf(anchor,n);
        if(anchorIdx.isEmpty()){
            for(int i=0;i<n;i++){
                long v=nowMs-i*60_000L;
                values[i]=nowMs>=MIN_COLLECT_TIME?Math.max(MIN_COLLECT_TIME,v):v;
            }
        }else{
            int firstIdx=anchorIdx.get(0);
            if(firstIdx>0){
                long firstVal=values[firstIdx];
                long step=nowMs>firstVal?Math.min(60_000L,Math.max(1L,(nowMs-firstVal)/Math.max(1,firstIdx+1))):1000L;
                for(int i=0;i<firstIdx;i++)values[i]=firstVal+(firstIdx-i)*step;
            }
            for(int a=0;a+1<anchorIdx.size();a++){
                int leftIdx=anchorIdx.get(a),rightIdx=anchorIdx.get(a+1);
                if(rightIdx-leftIdx<=1)continue;
                long leftVal=values[leftIdx],rightVal=values[rightIdx];
                long span=leftVal-rightVal;
                int gap=rightIdx-leftIdx;
                long prev=leftVal;
                for(int i=leftIdx+1;i<rightIdx;i++){
                    long v;
                    if(span>gap){
                        v=leftVal-(long)((double)span*(i-leftIdx)/gap);
                        if(v>=prev)v=prev-1;
                        long minAllowed=rightVal+(rightIdx-i);
                        if(v<minAllowed)v=minAllowed;
                    }else if(span>0){
                        v=Math.max(rightVal+1,leftVal-(i-leftIdx));
                    }else{
                        long raw=leftVal-(i-leftIdx);
                        v=leftVal>=MIN_COLLECT_TIME?Math.max(MIN_COLLECT_TIME,raw):raw;
                    }
                    values[i]=v;
                    prev=v;
                }
            }
            int lastIdx=anchorIdx.get(anchorIdx.size()-1);
            for(int i=lastIdx+1;i<n;i++){
                values[i]=Math.max(MIN_COLLECT_TIME,values[lastIdx]-(i-lastIdx)*60_000L);
            }
        }

        for(int i=0;i<n;i++){
            if(!isExact[i])out.put(list.get(i),values[i]);
        }
        return out;
    }

    static Map<String,Long> calibrateOrder(List<String> orderedKeys,long nowMs){
        Map<String,Long> out=new LinkedHashMap<>();
        if(orderedKeys==null||orderedKeys.isEmpty())return out;
        int rank=0;
        for(String k:orderedKeys){
            if(k==null||k.isEmpty()||out.containsKey(k))continue;
            long v=nowMs-rank*60_000L;
            out.put(k,nowMs>=MIN_COLLECT_TIME?Math.max(MIN_COLLECT_TIME,v):v);
            rank++;
        }
        return out;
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
