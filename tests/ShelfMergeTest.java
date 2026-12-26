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

            long beforeConflict=System.currentTimeMillis();
            plan=left.prepare(archive,new File(root,"retry"));
            long afterConflict=System.currentTimeMillis();
            plan.apply(left::save);
            check(left.count()==3,"wrong result count");
            JSONObject conflictMeta=new JSONObject(get(new File(left.dir,"200"),"meta"));
            check(conflictMeta.optBoolean("syncVariant"),"conflict copy missing syncVariant");
            long syncAt=conflictMeta.optLong("syncAt");
            check(syncAt>=beforeConflict&&syncAt<=afterConflict,"conflict copy missing valid syncAt: "+syncAt);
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
            variants.apply(left::save);
            JSONObject imgConflictMeta=new JSONObject(get(new File(left.dir,"990"),"meta"));
            check(imgConflictMeta.optBoolean("syncVariant")&&imgConflictMeta.optLong("syncAt")>0,"image conflict missing syncVariant/syncAt");

            testTrashConflictVersions(root);
            testMarkMerging(root);
            testCollectApproxMerge(root);
            testOrderAnchorsAndCalibration();
            System.out.println("PASS duplicate URL across devices, note union, tombstone/id merge, limit safety, newest progress, collection timestamp, collectApprox merge, order anchors/calibration, photo merge, conflicts/syncAt, trash/conflict resurrection, rollback, truncation and repeat");
        }finally{delete(root);}
    }

    static void testTrashConflictVersions(File root)throws Exception{
        String url="https://example.org/trash-conflict";
        String third="<p>对端新收到的第三个正文版本。</p>";
        Shelf local=new Shelf(root,"trash-conflict-local"),remote=new Shelf(root,"trash-conflict-remote");
        File active=local.add("700",url,ORIGINAL);
        File trash=local.add("trash-701",url,EDITED);
        // An active and a trashed version can have the same URL. The latter must stay
        // in trash, while the active copy still receives matching peer changes.
        put(trash,"i0","本机删除版本的离线图片");
        String trashMarks=new JSONArray().put(new JSONObject().put("id","trash-note").put("text","本机删除版本的标注")).toString();
        local.props.put("marks701",trashMarks);
        remote.add("10",url,ORIGINAL);
        remote.props.put("tag10","对端");
        remote.add("20",url,EDITED);
        remote.add("30",url,third);
        File zip=new File(root,"trash-conflict.zip");
        remote.saveZip(zip);
        ShelfMerge.Plan plan=local.prepare(zip,new File(root,"trash-conflict-stage"));
        check(plan.trashed==1&&plan.added==1&&plan.conflicts==1&&plan.merged==1,
            "sync must skip trashed body even with another active version: "+plan.report());
        plan.apply(local::save);
        check(local.count()==2,"trashed version was resurrected into active shelf");
        check(!new File(local.dir,"20").exists(),"peer reintroduced trash body");
        check(get(trash,"body").equals(EDITED)&&get(trash,"i0").equals("本机删除版本的离线图片"),
            "trash content was modified");
        check(trashMarks.equals(local.props.get("marks701")),
            "trash annotations were modified");
        check(get(active,"body").equals(ORIGINAL)&&"对端".equals(local.props.get("tag700")),
            "active copy did not merge");
        check(get(new File(local.dir,"30"),"body").equals(third),"new conflict body was discarded");
        ShelfMerge.Plan repeat=local.prepare(zip,new File(root,"trash-conflict-repeat"));
        check(repeat.changes.isEmpty()&&repeat.trashed==1,"repeat merge resurrected trash or duplicated new version");

        // If an active compatible copy and a trash copy share a body, merge the
        // active one first rather than blanket-skipping the URL or hash.
        Shelf sameLocal=new Shelf(root,"trash-same-local"),sameRemote=new Shelf(root,"trash-same-remote");
        sameLocal.add("100",url,ORIGINAL);
        sameLocal.add("trash-200",url,ORIGINAL);
        sameRemote.add("300",url,ORIGINAL);
        sameRemote.props.put("tag300","同正文");
        File sameZip=new File(root,"trash-same.zip");
        sameRemote.saveZip(sameZip);
        ShelfMerge.Plan same=sameLocal.prepare(sameZip,new File(root,"trash-same-stage"));
        check(same.added==0&&same.merged==1&&same.trashed==0,"active compatible copy was incorrectly skipped");
        same.apply(sameLocal::save);
        check("同正文".equals(sameLocal.props.get("tag100"))&&!sameLocal.props.containsKey("tag200"),
            "matching active copy and trash were not kept separate");
    }

    static void testMarkMerging(File root)throws Exception{
        // 1. Same id + newer updatedAt updates in place (no duplicate), and older peer never overwrites newer local.
        String oldEdit="[{\"id\":\"n1\",\"text\":\"摘录\",\"memo\":\"旧笔记\",\"color\":0,\"time\":1000,\"updatedAt\":1000}]";
        String newEdit="[{\"id\":\"n1\",\"text\":\"摘录\",\"memo\":\"新笔记\",\"color\":2,\"time\":1000,\"updatedAt\":2000}]";
        JSONArray edited=new JSONArray(ShelfMerge.mergeMarks(oldEdit,newEdit));
        check(edited.length()==1,"edited note created duplicate: "+edited);
        check("新笔记".equals(edited.getJSONObject(0).optString("memo"))&&edited.getJSONObject(0).optInt("color")==2,"newer edit did not win");
        JSONArray reverseEdited=new JSONArray(ShelfMerge.mergeMarks(newEdit,oldEdit));
        check(reverseEdited.length()==1&&"新笔记".equals(reverseEdited.getJSONObject(0).optString("memo")),"older edit overwrote newer edit");

        // 2. Deleting a note via tombstone prevents resurrection from peer in both directions.
        String tombstone="[{\"id\":\"n1\",\"deleted\":true,\"deletedAt\":3000}]";
        JSONArray delA=new JSONArray(ShelfMerge.mergeMarks(newEdit,tombstone));
        check(delA.length()==1&&delA.getJSONObject(0).optBoolean("deleted")&&delA.getJSONObject(0).optLong("deletedAt")==3000,"tombstone did not delete active note");
        JSONArray delB=new JSONArray(ShelfMerge.mergeMarks(tombstone,newEdit));
        check(delB.length()==1&&delB.getJSONObject(0).optBoolean("deleted"),"peer active note resurrected deleted note");

        // 3. Deleting an imported manduId note via tombstone prevents resurrection even when peer has old note without id.
        String legacyMandu="[{\"manduId\":\"md-1\",\"text\":\"慢读摘录\",\"time\":1000}]";
        String manduTombWithId="[{\"id\":\"n9\",\"manduId\":\"md-1\",\"deleted\":true,\"deletedAt\":2500}]";
        JSONArray md1=new JSONArray(ShelfMerge.mergeMarks(legacyMandu,manduTombWithId));
        check(md1.length()==1&&md1.getJSONObject(0).optBoolean("deleted"),"mandu tombstone with id did not delete legacy mandu note");
        JSONArray md1Rev=new JSONArray(ShelfMerge.mergeMarks(manduTombWithId,legacyMandu));
        check(md1Rev.length()==1&&md1Rev.getJSONObject(0).optBoolean("deleted"),"legacy mandu note resurrected deleted mandu note");

        String legacyMandu2="[{\"manduId\":\"md-2\",\"text\":\"慢读摘录2\",\"time\":1000}]";
        String manduTombPrefixed="[{\"id\":\"m:md-2\",\"deleted\":true,\"deletedAt\":2500}]";
        JSONArray md2=new JSONArray(ShelfMerge.mergeMarks(legacyMandu2,manduTombPrefixed));
        check(md2.length()==1&&md2.getJSONObject(0).optBoolean("deleted"),"m:-prefixed tombstone did not match manduId note");
        JSONArray md2Rev=new JSONArray(ShelfMerge.mergeMarks(manduTombPrefixed,legacyMandu2));
        check(md2Rev.length()==1&&md2Rev.getJSONObject(0).optBoolean("deleted"),"manduId note resurrected m:-prefixed tombstone");

        String manduEditedWithId="[{\"id\":\"n10\",\"manduId\":\"md-1\",\"text\":\"慢读摘录\",\"memo\":\"补充\",\"time\":1000,\"updatedAt\":1800}]";
        JSONArray mdCross=new JSONArray(ShelfMerge.mergeMarks(legacyMandu,manduEditedWithId));
        check(mdCross.length()==1&&"补充".equals(mdCross.getJSONObject(0).optString("memo")),"manduId cross-match created duplicate");

        // 4. Re-creating / newer updatedAt > deletedAt wins over older tombstone.
        String recreated="[{\"id\":\"n1\",\"text\":\"重新标注\",\"memo\":\"新想法\",\"time\":4000,\"updatedAt\":4000}]";
        JSONArray revived=new JSONArray(ShelfMerge.mergeMarks(tombstone,recreated));
        check(revived.length()==1&&!revived.getJSONObject(0).optBoolean("deleted")&&"新想法".equals(revived.getJSONObject(0).optString("memo")),"newer active did not beat older tombstone");
        JSONArray revivedRev=new JSONArray(ShelfMerge.mergeMarks(recreated,tombstone));
        check(revivedRev.length()==1&&!revivedRev.getJSONObject(0).optBoolean("deleted"),"older tombstone beat newer active");

        // 5. Equal timestamp tie-breaking: active beats deleted; richer active wins; both deleted stays deleted.
        String activeTie="[{\"id\":\"t1\",\"text\":\"同刻\",\"time\":5000,\"updatedAt\":5000}]";
        String tombTie="[{\"id\":\"t1\",\"deleted\":true,\"deletedAt\":5000}]";
        JSONArray tie1=new JSONArray(ShelfMerge.mergeMarks(tombTie,activeTie));
        check(tie1.length()==1&&!tie1.getJSONObject(0).optBoolean("deleted"),"equal timestamp must prefer active over deleted");
        String richerTie="[{\"id\":\"t1\",\"text\":\"同刻\",\"memo\":\"更详细\",\"time\":5000,\"updatedAt\":5000}]";
        JSONArray tie2=new JSONArray(ShelfMerge.mergeMarks(activeTie,richerTie));
        check(tie2.length()==1&&"更详细".equals(tie2.getJSONObject(0).optString("memo")),"equal timestamp must prefer richer active");
        JSONArray tie3=new JSONArray(ShelfMerge.mergeMarks(tombTie,tombTie));
        check(tie3.length()==1&&tie3.getJSONObject(0).optBoolean("deleted"),"both deleted tie must stay deleted");

        // 6. Legacy notes without id still union cleanly without duplicates.
        String legA="[{\"text\":\"共同\",\"memo\":\"a\"},{\"text\":\"仅左\"}]";
        String legB="[{\"memo\":\"a\",\"text\":\"共同\"},{\"text\":\"仅右\"}]";
        JSONArray legMerged=new JSONArray(ShelfMerge.mergeMarks(legA,legB));
        check(legMerged.length()==3,"legacy union failed: "+legMerged);

        // 7. End-to-end shelf sync with edit + tombstone + repeat idempotency.
        Shelf s1=new Shelf(root,"marks-a"),s2=new Shelf(root,"marks-b");
        s1.add("10","https://example.org/marks",ORIGINAL);
        s2.add("10","https://example.org/marks",ORIGINAL);
        s1.props.put("marks10","[{\"id\":\"keep\",\"text\":\"保留\",\"memo\":\"v1\",\"updatedAt\":1000},{\"id\":\"del\",\"text\":\"删我\",\"updatedAt\":1000},{\"manduId\":\"m9\",\"text\":\"慢读\",\"time\":1000}]");
        s2.props.put("marks10","[{\"id\":\"keep\",\"text\":\"保留\",\"memo\":\"v2\",\"updatedAt\":2000},{\"id\":\"del\",\"deleted\":true,\"deletedAt\":2000},{\"id\":\"m:m9\",\"deleted\":true,\"deletedAt\":2000}]");
        File z2=new File(root,"marks-b.zip");
        s2.saveZip(z2);
        ShelfMerge.Plan mp=s1.prepare(z2,new File(root,"marks-stage-1"));
        check(mp.merged==1,"marks sync should merge article");
        mp.apply(s1::save);
        JSONArray synced=new JSONArray((String)s1.props.get("marks10"));
        check(synced.length()==3,"unexpected synced marks length: "+synced.length());
        Map<String,JSONObject> byId=new HashMap<>();
        for(int i=0;i<synced.length();i++){JSONObject o=synced.getJSONObject(i);byId.put(o.getString("id"),o);}
        check("v2".equals(byId.get("keep").optString("memo"))&&!byId.get("keep").optBoolean("deleted"),"end-to-end edit failed");
        check(byId.get("del").optBoolean("deleted"),"end-to-end tombstone failed");
        check(byId.get("m:m9").optBoolean("deleted"),"end-to-end mandu tombstone failed");
        ShelfMerge.Plan mpRepeat=s1.prepare(z2,new File(root,"marks-stage-2"));
        check(mpRepeat.changes.isEmpty(),"marks repeat sync was not idempotent");

        // 8. MAX_NOTES limit safety: prunes oldest tombstones first while preserving active notes, and caps active notes too if needed.
        char[] padChars=new char[8000];
        Arrays.fill(padChars,'x');
        String pad=new String(padChars);
        JSONArray bigA=new JSONArray(),bigB=new JSONArray();
        for(int i=0;i<150;i++){
            bigA.put(new JSONObject().put("id","t"+i).put("deleted",true).put("deletedAt",1000L+i).put("pad",pad));
        }
        for(int i=0;i<150;i++){
            bigB.put(new JSONObject().put("id","a"+i).put("text","act"+i).put("updatedAt",5000L+i).put("pad",pad));
        }
        String capped=ShelfMerge.mergeMarks(bigA.toString(),bigB.toString());
        check(capped.length()<=ShelfMerge.MAX_NOTES,"merged marks exceeded MAX_NOTES: "+capped.length());
        JSONArray cappedArr=new JSONArray(capped);
        int activeCount=0,tombCount=0;
        long minKeptTomb=Long.MAX_VALUE;
        for(int i=0;i<cappedArr.length();i++){
            JSONObject o=cappedArr.getJSONObject(i);
            if(o.optBoolean("deleted")){tombCount++;minKeptTomb=Math.min(minKeptTomb,o.getLong("deletedAt"));}
            else activeCount++;
        }
        check(activeCount==150,"pruning dropped active notes when tombstones were sufficient: "+activeCount);
        check(tombCount>0&&tombCount<150&&minKeptTomb>1000L,"oldest tombstones were not pruned first: count="+tombCount+" min="+minKeptTomb);

        JSONArray hugeActive=new JSONArray();
        for(int i=0;i<280;i++){
            hugeActive.put(new JSONObject().put("id","h"+i).put("text","h"+i).put("updatedAt",1000L+i).put("pad",pad));
        }
        String cappedActive=ShelfMerge.mergeMarks(hugeActive.toString(),"[{\"id\":\"old-tomb\",\"deleted\":true,\"deletedAt\":999}]");
        check(cappedActive.length()<=ShelfMerge.MAX_NOTES,"huge active marks exceeded MAX_NOTES: "+cappedActive.length());
        JSONArray cappedActiveArr=new JSONArray(cappedActive);
        for(int i=0;i<cappedActiveArr.length();i++){
            check(!cappedActiveArr.getJSONObject(i).optBoolean("deleted"),"tombstone survived when active notes exceeded limit");
        }
        check(cappedActiveArr.getJSONObject(cappedActiveArr.length()-1).getString("id").equals("h279"),"newest active note was not preserved");
    }

    static void testCollectApproxMerge(File root)throws Exception{
        Shelf local=new Shelf(root,"approx-local"),remote=new Shelf(root,"approx-remote");
        String u1="https://zhihu.example/p/a1";
        String u2="https://zhihu.example/p/a2";
        String u3="https://zhihu.example/p/a3";
        String u4="https://zhihu.example/p/a4";
        local.add("1",u1,ORIGINAL);remote.add("1",u1,ORIGINAL);
        local.add("2",u2,ORIGINAL);remote.add("2",u2,ORIGINAL);
        local.add("3",u3,ORIGINAL);remote.add("3",u3,ORIGINAL);
        local.add("4",u4,ORIGINAL);remote.add("4",u4,ORIGINAL);

        // u1: local approx (newer 2000) vs remote exact (older 1000) -> exact wins and clears collectApprox.
        local.props.put("collectAt1",1700002000000L);local.props.put("collectApprox1",true);
        remote.props.put("collectAt1",1700001000000L);remote.props.put("collectDay1",false);

        // u2: local exact (older 1000) vs remote approx (newer 3000) -> local exact stays untouched.
        local.props.put("collectAt2",1700001000000L);
        remote.props.put("collectAt2",1700003000000L);remote.props.put("collectApprox2",true);

        // u3: local approx (1000) vs remote approx (2500) -> newer approx wins, stays approx, collectDay=false.
        local.props.put("collectAt3",1700001000000L);local.props.put("collectApprox3",true);
        remote.props.put("collectAt3",1700002500000L);remote.props.put("collectApprox3",true);remote.props.put("collectDay3",true);

        // u4: local empty vs remote approx (2000) -> adopts approx.
        remote.props.put("collectAt4",1700002000000L);remote.props.put("collectApprox4",true);

        File zip=new File(root,"approx.zip");
        remote.saveZip(zip);
        ShelfMerge.Plan plan=local.prepare(zip,new File(root,"approx-stage-1"));
        check(plan.merged==3,"expected 3 approx/exact merges, got "+plan.merged);
        plan.apply(local::save);

        check(Long.valueOf(1700001000000L).equals(local.props.get("collectAt1")),"remote exact must beat newer local approx");
        check(!Boolean.TRUE.equals(local.props.get("collectApprox1")),"exact win must clear collectApprox");

        check(Long.valueOf(1700001000000L).equals(local.props.get("collectAt2")),"remote approx must not overwrite local exact");
        check(!Boolean.TRUE.equals(local.props.get("collectApprox2")),"local exact must remain exact");

        check(Long.valueOf(1700002500000L).equals(local.props.get("collectAt3")),"newer remote approx must beat older local approx");
        check(Boolean.TRUE.equals(local.props.get("collectApprox3")),"approx merge must keep collectApprox=true");
        check(Boolean.FALSE.equals(local.props.get("collectDay3")),"approx merge must set collectDay=false");

        check(Long.valueOf(1700002000000L).equals(local.props.get("collectAt4")),"remote approx must populate missing local collectAt");
        check(Boolean.TRUE.equals(local.props.get("collectApprox4")),"populated approx must have collectApprox=true");

        ShelfMerge.Plan repeat=local.prepare(zip,new File(root,"approx-stage-2"));
        check(repeat.changes.isEmpty(),"approx/exact repeat sync must be idempotent");
    }

    static void testOrderAnchorsAndCalibration(){
        long now=1700000000000L;

        // 1. First full scan (no anchors): strictly descending now - i * 60_000.
        List<String> firstKeys=Arrays.asList("k0","k1","k2","k3");
        Map<String,Long> first=ShelfMerge.computeOrderAnchors(firstKeys,Collections.emptyMap(),Collections.emptyMap(),now);
        check(first.size()==4,"first scan size");
        for(int i=0;i<firstKeys.size();i++){
            check(first.get(firstKeys.get(i))==now-i*60_000L,"first scan ts at "+i);
        }

        // 2. Mixed anchors: before first, between anchors (span > gap), broken approx anchor, after last.
        List<String> keys=Arrays.asList("new0","new1","exA","mid1","badAp","mid2","apB","tail1","tail2");
        Map<String,Long> exact=new HashMap<>();
        exact.put("exA",1699000000000L);
        Map<String,Long> approx=new HashMap<>();
        approx.put("badAp",1699500000000L); // newer than exA -> violates monotonicity, must be recomputed
        approx.put("apB",1698000000000L);
        Map<String,Long> res=ShelfMerge.computeOrderAnchors(keys,exact,approx,now);
        check(!res.containsKey("exA"),"exact anchor must never be overwritten or returned");
        check(res.get("apB")==1698000000000L,"valid approx anchor must be preserved");
        long prev=Long.MAX_VALUE;
        for(String k:keys){
            long v=exact.containsKey(k)?exact.get(k):res.get(k);
            check(v<prev,"non-monotonic at "+k+": "+v+" >= "+prev);
            prev=v;
        }
        check(res.get("new0")>res.get("new1")&&res.get("new1")>exact.get("exA"),"new items must sort strictly above first anchor");
        check(res.get("mid1")<exact.get("exA")&&res.get("mid1")>res.get("badAp")&&res.get("badAp")>res.get("mid2")&&res.get("mid2")>res.get("apB"),"middle interpolation must be strictly descending");
        check(res.get("tail1")==1698000000000L-60_000L&&res.get("tail2")==1698000000000L-120_000L,"tail must step -60s");

        // 3. Approx anchor older than a later exact anchor must be invalidated and placed above exact anchor.
        List<String> revKeys=Arrays.asList("top","oldAp","laterEx");
        Map<String,Long> revExact=Collections.singletonMap("laterEx",1699000000000L);
        Map<String,Long> revApprox=Collections.singletonMap("oldAp",1698000000000L);
        Map<String,Long> revRes=ShelfMerge.computeOrderAnchors(revKeys,revExact,revApprox,now);
        check(revRes.get("top")>revRes.get("oldAp")&&revRes.get("oldAp")>1699000000000L,"approx older than later exact must be recomputed above it");

        // 4. Clock skew (nowMs <= first anchor): step 1000L above first anchor.
        Map<String,Long> skew=ShelfMerge.computeOrderAnchors(Arrays.asList("n0","n1","a0"),Collections.singletonMap("a0",now+50_000L),Collections.emptyMap(),now);
        check(skew.get("n1")==now+51_000L&&skew.get("n0")==now+52_000L,"clock-skew step must be 1000L above first anchor");

        // 5. Tight span (span <= gap) between two anchors and floor >= 1262304000000L after last anchor.
        Map<String,Long> tightExact=new HashMap<>();
        tightExact.put("left",1262304000003L);
        tightExact.put("right",1262304000000L);
        Map<String,Long> tight=ShelfMerge.computeOrderAnchors(Arrays.asList("left","m1","m2","m3","right","old"),tightExact,Collections.emptyMap(),now);
        check(tight.get("m1")==1262304000002L&&tight.get("m2")==1262304000001L&&tight.get("m3")==1262304000001L,"tight span clamping failed: "+tight);
        check(tight.get("old")==1262304000000L,"tail floor below 2010-01-01: "+tight.get("old"));

        // 6. calibrateOrder: deduplicates and assigns now - i * 60_000 strictly descending.
        Map<String,Long> cal=ShelfMerge.calibrateOrder(Arrays.asList("u1","u2","u1","u3"),now);
        check(new ArrayList<>(cal.keySet()).equals(Arrays.asList("u1","u2","u3")),"calibrateOrder key order/dedup");
        check(cal.get("u1")==now&&cal.get("u2")==now-60_000L&&cal.get("u3")==now-120_000L,"calibrateOrder timestamps");
    }

    static void delete(File dir){
        File[] children=dir.listFiles();
        if(children!=null)for(File child:children)delete(child);
        dir.delete();
    }
}
