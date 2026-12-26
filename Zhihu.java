package studio.leaf.reader;

import android.content.SharedPreferences;
import android.net.Uri;
import android.view.*;
import android.webkit.*;
import java.io.*;
import java.util.*;
import org.json.*;

/** One foreground pass. URLs are validated again on the Android side. */
final class Zhihu {
    static final String ROOT="https://www.zhihu.com/collections/mine";
    static final String CATEGORY="知乎收藏";
    static final String PAUSED="zhPaused";
    static boolean isPaused(SharedPreferences prefs){return prefs!=null&&prefs.getBoolean(PAUSED,false);}
    static void setPaused(SharedPreferences prefs,boolean paused){
        if(prefs==null)return;
        if(paused)prefs.edit().putBoolean(PAUSED,true).putBoolean("zhResume",false).apply();
        else prefs.edit().remove(PAUSED).apply();
    }
    static int clearSeen(SharedPreferences prefs){
        if(prefs==null)return 0;
        SharedPreferences.Editor edit=prefs.edit();
        int count=0;
        for(String key:prefs.getAll().keySet()){
            if(key.startsWith("zhSeen")){edit.remove(key);count++;}
            else if(key.startsWith("zhFailed")||key.startsWith("zhHead"))edit.remove(key);
        }
        edit.apply();
        return count;
    }
    static void clearAllState(SharedPreferences prefs){
        if(prefs==null)return;
        SharedPreferences.Editor edit=prefs.edit()
            .remove("zhAuto").remove("zhQueue").remove("zhRepairReport")
            .remove(PAUSED).remove("zhResume").remove("zhRetryAfter")
            .remove("zhBlockedPage").remove("zhResult").remove("zhTime");
        for(String key:prefs.getAll().keySet()){
            if(key.startsWith("zhSeen")||key.startsWith("zhFailed")||key.startsWith("zhHead")
                ||key.startsWith("zhCollectAt")||key.startsWith("zhCollectDay")||key.startsWith("zhCollectApprox"))edit.remove(key);
        }
        edit.apply();
    }
    final Main a;
    final WebView browser;
    final ArrayDeque<String> folders=new ArrayDeque<>();
    final LinkedHashMap<String,String> fresh=new LinkedHashMap<>();
    final Set<String> known=new HashSet<>(),visited=new HashSet<>(),pages=new HashSet<>();
    final Map<String,String> names=new HashMap<>();
    final Map<String,Long> folderDates=new HashMap<>();
    final Map<String,List<String>> catalogArticles=new HashMap<>();
    final List<String> folderOrder=new ArrayList<>();
    final Set<String> folderOrderSeen=new HashSet<>();
    final String script;
    final Set<String> existing=new HashSet<>();
    String head="",onlyFolder="";
    final boolean manual;
    volatile boolean stopped;
    boolean detail,waiting,changed,articleOpen,followCatalog;
    int completed,errorsInRow;
    final Set<String> done=new HashSet<>(),failedKeys=new HashSet<>();
    final Map<String,String> failedUrls=new LinkedHashMap<>();
    static final String DIRECT="batch",REPAIR="repair";
    boolean repairOnly;
    File selectedRepair;
    final Map<String,File> repairTargets=new LinkedHashMap<>();
    static boolean repairable(String address){
        String url=canonical(address);
        return url!=null&& (url.contains("/p/")||url.contains("/answer/"));
    }
    static String compact(String s){return s.replaceAll("[\\s\\u00a0\\u200b\\u3000]+","");}
    static boolean badge(String s){
        return s.matches(".*(知势榜.*上榜答主|领域影响力榜.*答主|优秀回答者|一个热爱.*行业的.*|领域优秀创作者).*");
    }
    boolean candidate(File dir,JSONObject m)throws Exception{
        if(!dir.getName().matches("[0-9]+")||new File(dir,"original").exists()||
            new File(dir,"links").exists()||new File(dir,"i0").exists()||
            "手动选区".equals(m.optString("strategy"))||"整页正文".equals(m.optString("strategy")))return false;
        if(selectedRepair!=null&&!selectedRepair.equals(dir))return false;
        if(selectedRepair==null&&(m.optInt("zhBodyVersion")>=2||m.optInt("length")>160))return false;
        File body=new File(dir,"body");
        if(!body.isFile()||body.length()>32000)return false;
        String html=Main.read(body);
        if(html.contains("<img"))return false;
        if(selectedRepair!=null)return true;
        String t=compact(android.text.Html.fromHtml(html,0).toString());
        if(t.length()<2||t.length()>160||html.matches("(?s).*<(pre|code|math|table|figure|sup|h[1-6]|li)\\b.*"))return false;
        return badge(t)||!t.matches(".*[。！？!?；;].*")||!html.contains("<p");
    }
    // A short document is a reason to inspect, never sufficient evidence for replacement.
    boolean repair(JSONObject data,String ua)throws Exception{
        String url=data.getString("url");
        File dir=repairTargets.get(url);
        if(dir==null||stopped||!dir.isDirectory())return false;
        synchronized(a){
            JSONObject m=new JSONObject(Main.read(new File(dir,"meta")));
            if(!url.equals(canonical(m.optString("url")))||!candidate(dir,m))return false;
            String old=Main.read(new File(dir,"body")),html=data.getString("html");
            String before=compact(android.text.Html.fromHtml(old,0).toString());
            String after=compact(android.text.Html.fromHtml(html,0).toString());
            JSONArray images=data.getJSONArray("images"),bios=data.optJSONArray("zhBios");
            boolean confirmed=false;
            if(bios!=null)for(int i=0;i<bios.length();i++){
                String profile=compact(bios.optString(i));
                if(profile.equals(before)||before.length()>=10&&profile.endsWith(before))confirmed=true;
                if(profile.equals(after)&&!after.isEmpty())return false;
            }
            if(selectedRepair==null&&!confirmed&&!(badge(before)&&data.optBoolean("zhStrong")))return false;
            if(!data.optBoolean("zhStrong")&&!(confirmed&&after.length()>=100)&&!html.matches("(?s).*<(p|pre|figure|table|blockquote)\\b.*"))return false;
            if(images.length()==0&&(before.equals(after)||after.length()<=before.length()&&!confirmed))return false;
            if(after.isEmpty()&&images.length()==0||stopped)return false;
            // Retain the original directory and every per-article preference, including marks.
            for(String k:new String[]{"preview","length","strategy","warning","zhStrong","zhBodyVersion"})m.put(k,data.opt(k));
            m.put("missing",images.length());
            a.atomic(dir,"original",old);
            try{
                if(images.length()>0){
                    a.atomic(dir,"links",images.toString());
                    a.atomic(dir,"auto-images","1");
                }
                a.atomic(dir,"body",html);
                a.atomic(dir,"meta",m.toString());
            }catch(IOException failure){
                a.atomic(dir,"body",old);
                new File(dir,"auto-images").delete();new File(dir,"links").delete();new File(dir,"original").delete();
                throw failure;
            }
            new File(dir,"index").delete();
            if(images.length()>0)a.queuePictures(dir,ua);
            return true;
        }
    }
    static final java.util.regex.Pattern ARTICLE_DIR=java.util.regex.Pattern.compile("(?:trash-)?[0-9]+");
    final Map<String,String> revisions=new HashMap<>();
    boolean fullScan,checkingShelf,inspectAfterShelf;
    String page="",folderName="",fingerprint="",previous="";
    int serial,total,added,failed,skipped,phase,round;
    static boolean site(String address){
        if(address==null||!Main.valid(address))return false;
        Uri u=Uri.parse(address);
        return u.getPort()==-1&&("m.zhihu.com".equals(u.getHost())||"www.zhihu.com".equals(u.getHost())||"zhuanlan.zhihu.com".equals(u.getHost())||"zhihu.com".equals(u.getHost()));
    }
    static String canonical(String address){return ZhLinks.canonical(address);}
    static String identity(String canonical){return ZhLinks.identity(canonical);}
    static boolean isHomepage(String url){
        if(url==null)return false;
        Uri u=Uri.parse(url);
        String host=u.getHost(),path=u.getPath();
        return ("www.zhihu.com".equals(host)||"zhihu.com".equals(host))&&(path==null||path.isEmpty()||"/".equals(path));
    }
    static Map<String,Long> computeOrderAnchors(List<String> keys,Map<String,Long> existingExact,Map<String,Long> existingApprox,long nowMs){
        return ShelfMerge.computeOrderAnchors(keys,existingExact,existingApprox,nowMs);
    }
    static Map<String,Long> calibrateOrder(List<String> orderedKeys,long nowMs){
        return ShelfMerge.calibrateOrder(orderedKeys,nowMs);
    }
    static void desktop(WebView web){
        WebSettings settings=web.getSettings();
        String ua=WebSettings.getDefaultUserAgent(web.getContext());
        String pc=ua.replaceFirst("\\([^)]*\\)","(X11; Linux x86_64)").replace(" Mobile "," ").replace("Version/4.0 ","");
        settings.setUserAgentString(pc);settings.setUseWideViewPort(true);settings.setLoadWithOverviewMode(true);
        settings.setBuiltInZoomControls(true);settings.setDisplayZoomControls(false);
    }
    boolean reuse;
    Zhihu(Main owner,boolean manual){this(owner,manual,null);}
    Zhihu(Main owner,boolean manual,WebView ready){
        reuse=ready!=null;
        a=owner;this.manual=manual;script=a.asset("zhihu.js");
        browser=reuse?ready:new WebView(a);WebSettings s=browser.getSettings();
        s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setMediaPlaybackRequiresUserGesture(true);
        if(!reuse&&a.prefs.getBoolean("zhDesktop",true))desktop(browser);
        // The reader downloads assets separately. Do not wait for image subresources.
        s.setLoadsImagesAutomatically(false);
        browser.setFocusable(false);browser.setClickable(false);browser.setEnabled(false);browser.setAlpha(0);
        browser.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        // Give mobile and desktop layout engines a real viewport without intercepting any touches.
        browser.setTranslationX(-5000);
        a.addContentView(browser,new ViewGroup.LayoutParams(1130,1150));
        browser.setWebViewClient(client());
    }
    WebViewClient client(){
        return new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                if(!r.isForMainFrame())return false;
                if(!site(r.getUrl().toString())){later(0,()->problem("链接跳转到其他网站"));return true;}
                return false;
            }
            // Start once the article DOM is ready, even if slow subresources are still loading.
            @Override public void onPageCommitVisible(WebView v,String url){
                if(!live()||!waiting||!site(url))return;
                if(!detail){
                    if(sameCollection(page,url))probeCatalog(url,0);
                    return;
                }
                if(!Objects.equals(page,canonical(url)))return;
                int token=serial;
                v.evaluateJavascript("document.readyState!=='loading' && !!document.querySelector('.RichText,.Post-RichText,.PinItem-content')",ready->{
                    if(live()&&serial==token&&waiting&&"true".equals(ready)&&url.equals(v.getUrl())){
                        waiting=false;inspect();
                    }
                });
            }
            @Override public void onPageFinished(WebView v,String url){
                if(!live()||!waiting||!Objects.equals(v.getUrl(),url)||"about:blank".equals(url))return;
                if(!site(url)||Uri.parse(url).getPath().matches("/(signin|login|account|captcha|security|unhuman)(/.*)?")){
                    finish("请登录知乎或完成验证");return;
                }
                if(detail&&!Objects.equals(canonical(page),canonical(url))){
                    skip(isHomepage(url)?"失效 · 原页已删除或跳转":"网页跳转，等待核对");return;
                }
                if(!detail&&!sameCollection(page,url)){finish("请打开「我的收藏」后重试");return;}
                waiting=false;
                later(80,Zhihu.this::inspect);
            }
            @Override public void onReceivedHttpError(WebView w,WebResourceRequest r,WebResourceResponse res){
                if(!live()||!r.isForMainFrame()||!Objects.equals(r.getUrl().toString(),w.getUrl())||detail&&!articleOpen)return;
                int code=res.getStatusCode();
                String step=detail?"正文":page.equals(ROOT)?"收藏列表":"收藏夹";
                if(code==429){a.prefs.edit().putLong("zhRetryAfter",System.currentTimeMillis()+300000).apply();finish(step+"请求过多 (429)，请稍后再试");return;}
                if(code==401||code==403){
                    a.prefs.edit().putString("zhBlockedPage",page).apply();
                    finish(step+(code==401?"需要重新登录 (401)":"访问受限 (403)")+"，请在知乎网页确认后点导入");return;
                }
                if(detail&&(code==404||code==410)){skip("失效 · 原页已删除或跳转");return;}
                problem(code==404||code==410?"内容不可用":"网页异常 HTTP "+code);
            }
            @Override public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError e){
                if(live()&&r.isForMainFrame()&&Objects.equals(r.getUrl().toString(),w.getUrl())){
                    if(e.getErrorCode()==ERROR_HOST_LOOKUP||e.getErrorCode()==ERROR_CONNECT)finish("网络不可用，进度已保存");
                    else problem("网页加载失败");
                }
            }
            @Override public boolean onRenderProcessGone(WebView w,RenderProcessGoneDetail info){
                if(live())finish("网页进程已退出，进度已保存");return true;
            }
        };
    }
    // A populated, paginated DOM can be read before slow subresources finish.
    // Keep onPageFinished as fallback for empty, unpaginated and login pages.
    void probeCatalog(String url,int attempt){
        if(!waiting||detail||!url.equals(browser.getUrl()))return;
        int token=serial;
        String selector=page.equals(ROOT)?"a[href*=\"/collection/\"]":
            "a[href*=\"/question/\"],a[href*=\"/pin/\"],a[href*=\"/p/\"]";
        browser.evaluateJavascript("document.readyState!=='loading' && !!document.querySelector('.Pagination,.pagination,[rel=next]') && !!document.querySelector('"+selector+"')",ready->{
            if(!live()||token!=serial||!waiting||!url.equals(browser.getUrl()))return;
            if("true".equals(ready)){waiting=false;inspect();}
            else if(attempt<3)later(200,()->probeCatalog(url,attempt+1));
        });
    }
    void problem(String message){
        if(!live())return;
        if(!detail){finish(message);return;}
        if(!articleOpen)return;
        if(++errorsInRow>=5){finish("连续加载异常，稍后可继续");return;}
        skip(message);
    }
    boolean sameCollection(String from,String to){
        String p=Uri.parse(to).getPath().replaceFirst("/+$","");
        return Uri.parse(from).getPath().equals(p)||from.equals(ROOT)&&p.equals("/collections");
    }
    boolean live(){return !stopped&&a.sync==this&&!a.isDestroyed();}
    void later(int delay,Runnable r){
        int token=serial;
        a.screen.postDelayed(()->{if(live()&&token==serial)r.run();},delay);
    }
    void start(String start){
        repairOnly=start.equals(REPAIR);
        if(!repairOnly){
            if(manual)a.prefs.edit().remove(PAUSED).apply();
            else if(isPaused(a.prefs)){close();if(a.sync==this){a.sync=null;a.syncState("");}a.schedulePending();return;}
        }
        onlyFolder=start.equals(ROOT)||start.equals(DIRECT)?"":start;
        // Overlap catalog I/O with the local scan. Pending details retain priority.
        String queue=a.field("zhQueue",""),pending=a.field("pending","");
        boolean preload=!repairOnly&&!start.equals(DIRECT)&&!reuse&&
            (!onlyFolder.isEmpty()||((queue.isEmpty()||queue.equals("[]"))&&(pending.isEmpty()||pending.equals("[]"))));
        checkingShelf=preload;
        if(preload)load(start);else status("正在核对书架");
        a.worker.execute(()->{
            File[] files=a.shelf.listFiles(f->ARTICLE_DIR.matcher(f.getName()).matches());
            if(files!=null)for(File f:files)try{
                if(stopped)return;
                String link=a.metaCache.importLink(f,ManduMarks.EXCERPTS);
                if(repairOnly&&repairable(link)&&candidate(f,a.metaCache.metadataOnly(f)))repairTargets.put(link,f);
                if(link!=null){
                    String key=identity(link);
                    known.add(key);
                    if(!repairOnly&&!start.equals(DIRECT)&&!f.getName().startsWith("trash-"))
                        catalogArticles.computeIfAbsent(key,ignored->new ArrayList<>()).add(f.getName());
                }
            }catch(Exception ignored){}
            a.runOnUiThread(()->{
                if(!live())return;
                if(repairOnly){
                    for(String url:repairTargets.keySet())fresh.put(url,"");
                    beginDetails();return;
                }
                checkingShelf=false;
                if(preload){
                    if(inspectAfterShelf)inspect();
                    return;
                }
                existing.addAll(known);
                if(onlyFolder.isEmpty()){
                    // A waiting link does not mean that a local article exists.
                    LinkedHashMap<String,String> batch=a.syncQueue();
                    if(!start.equals(DIRECT)){
                        for(String link:a.links()){
                            String url=canonical(link);
                            if(url!=null&&!a.flag("zhFailed",identity(url)))batch.putIfAbsent(url,"");
                        }
                    }
                    for(Map.Entry<String,String> pair:batch.entrySet()){
                        String url=pair.getKey(),id=identity(url);
                        if(a.flag("zhSeen",id)||existing.contains(id)){done.add(id);skipped++;continue;}
                        if(known.add(id))fresh.put(url,pair.getValue());
                    }
                    followCatalog=!start.equals(DIRECT);
                    if(reuse&&start.equals(DIRECT)&&!fresh.containsKey(canonical(browser.getUrl())))reuse=false;
                    if(start.equals(DIRECT)||!reuse&&(!fresh.isEmpty()||!followCatalog)){beginDetails();return;}
                    if(reuse)followCatalog=false;
                    checkpoint();
                }
                load(start);
            });
        });
    }
    void checkpoint(){
        if(repairOnly)return;
        if(onlyFolder.isEmpty())a.saveSyncQueue(fresh);
        else{
            LinkedHashMap<String,String> batch=a.syncQueue();
            batch.entrySet().removeIf(e->done.contains(identity(e.getKey()))||failedKeys.contains(identity(e.getKey())));
            batch.putAll(fresh);a.saveSyncQueue(batch);
        }
        if(!done.isEmpty()||!failedUrls.isEmpty()){
            ArrayList<String> pending=a.links();
            Set<String> keep=new HashSet<>();
            pending.removeIf(link->{
                String url=canonical(link);if(url==null)return false;
                String id=identity(url);keep.add(id);return done.contains(id);
            });
            for(String url:failedUrls.keySet())if(keep.add(identity(url)))pending.add(url);
            a.storeLinks(pending);
        }
        done.clear();failedUrls.clear();
    }
    void beginDetails(){
        detail=true;total=fresh.size();completed=0;checkpoint();
        nextArticle();
    }
    void status(String text){a.syncState(text);}
    void load(String url){
        if(!live())return;
        serial++;page=url;waiting=true;articleOpen=detail;round=0;previous="";fingerprint="";phase=0;
        if(!detail){
            pages.clear();head="";folderName=names.get(url);
            folderOrder.clear();folderOrderSeen.clear();
            status(url.equals(ROOT)?"正在读取我的收藏":"正在检查收藏夹 · 新增 "+fresh.size());
        }else if(repairOnly)status("核对 "+(completed+1)+"/"+total+" · 已修复 "+added);
        else status("导入 "+(completed+1)+"/"+total+" · 已存 "+added+(failed==0?"":" · 失败 "+failed));
        a.cookies.setAcceptThirdPartyCookies(browser,a.prefs.getBoolean("third:"+Uri.parse(url).getHost(),a.flag("third","")));
        later(detail?15000:30000,()->{
            if(detail&&articleOpen)problem("单篇超时");
            else if(waiting)finish("收藏夹加载超时，已保留进度");
        });
        if(detail&&completed%20==0)browser.clearHistory();
        if(reuse){
            reuse=false;waiting=false;later(50,this::inspect);
        }else browser.loadUrl(url);
    }
    void inspect(){
        if(!live())return;
        if(checkingShelf){inspectAfterShelf=true;return;}
        String current=browser.getUrl();
        if(!site(current)){finish("请登录知乎或完成验证");return;}
        if(detail){
            if(!Objects.equals(canonical(page),canonical(current))){skip(isHomepage(current)?"失效 · 原页已删除或跳转":"网页地址已变化");return;}
            evaluate("(()=>{if([...document.querySelectorAll('.SignFlow,.Captcha,.Unhuman,.SignContainer')].some(el=>el.getClientRects().length)||/访问异常|操作过于频繁|请完成安全验证|当前请求存在异常|请先登录|登录后查看|登录\\/注册/.test(document.body.innerText.slice(0,600)))return {pause:true};return "+a.extractor(0,page).replace("const autoExpand=false","const autoExpand=true").replace("const repairCheck=false","const repairCheck="+repairOnly)+"})()",this::article);
        }else{
            if(!sameCollection(page,current)){finish("请在网页确认收藏夹");return;}
            evaluate(script,this::catalog);
        }
    }
    interface Handler{void handle(JSONObject data)throws Exception;}
    void evaluate(String js,Handler handler){
        int token=serial;
        browser.evaluateJavascript(js,raw->{
            if(!live()||token!=serial)return;
            try{handler.handle(raw==null||"null".equals(raw)?new JSONObject():new JSONObject(raw));}
            catch(Exception e){problem("正文结构未识别");}
        });
    }
    void poll(){later(detail?(round<=2?150:400):(round==0?160:480),this::inspect);}
    void catalog(JSONObject data)throws Exception{
        if(data.has("blocked")){finish(data.getString("blocked"));return;}
        JSONArray rows=data.optJSONArray("rows");
        boolean index=page.equals(ROOT);
        if(rows==null||data.optBoolean("index")!=index||
                (!index&&!page.endsWith("/"+data.optString("folder")))){finish("未识别到收藏页面");return;}
        if(rows.length()==0&&!data.optBoolean("empty")){
            if(++round<10)poll();else finish("未读到收藏，请在网页确认登录和收藏夹");
            return;
        }
        if(rows.length()==0){nextFolder();return;}
        String contents=rows.toString(),signature=contents+"/"+data.optBoolean("next");
        if(!previous.isEmpty()&&contents.equals(previous)){
            if(++round<14)poll();else finish("翻页未完成，已保留进度");return;
        }
        if(!signature.equals(fingerprint)){
            if(++phase>30){finish("列表持续变化，已保留进度");return;}
            fingerprint=signature;
            browser.evaluateJavascript(script.replace("mode='read'","mode='scroll'"),null);
            // Leave late pagination controls time to appear on an apparently final page.
            if(data.optBoolean("next"))poll();else later(320,this::inspect);
            return;
        }
        if(!pages.add(signature)){finish("遇到重复页，已保留进度");return;}
        if(!index&&head.isEmpty()){
            head=Main.digest(signature);
            if(!manual&&!fullScan&&!revisions.containsKey(page)&&head.equals(a.field("zhHead",page))){nextFolder();return;}
        }
        if(!index&&data.optString("title").length()>0)folderName=data.getString("title");
        android.content.SharedPreferences.Editor dates=a.prefs.edit();
        int before=fresh.size();
        for(int j=0;j<rows.length();j++){
            JSONArray row=rows.getJSONArray(j);String link=row.getString(0);
            if(index){
                if(link.matches("https://www\\.zhihu\\.com/collection/[0-9]+")&&visited.add(link)){
                    String revision=row.optString(3,"");
                    if(!revision.isEmpty()){
                        revisions.put(link,revision);
                        if(!fullScan&&revision.equals(a.field("zhHeadRevision",link)))continue;
                    }
                    folders.add(link);names.put(link,row.optString(1));
                    long updated=row.optLong(2);if(updated>0)folderDates.put(link,updated);
                }
            }else{
                String url=canonical(link);if(url==null)continue;
                String id=identity(url);
                if(folderOrderSeen.add(id))folderOrder.add(id);
                recordCollectionDate(dates,id,row.optLong(2),row.optBoolean(3));
                if(!known.add(id)){skipped++;continue;}
                if(a.flag("zhFailed",id))continue;
                if(a.flag("zhSeen",id))continue;
                fresh.put(url,folderName==null?"":folderName);
            }
        }
        dates.apply();
        if(fresh.size()!=before)remember();
        if(data.optBoolean("next")){
            previous=contents;fingerprint="";round=phase=0;
            int token=serial;
            browser.evaluateJavascript(script.replace("mode='read'","mode='next'"),ok->{
                if(!live()||serial!=token)return;
                if(!"true".equals(ok)){finish("请在网页确认下一页");return;}
                poll();
            });
        }else{
            if(!index&&!head.isEmpty()){
                // Only trust a revision after all pages and their queued links have been recorded.
                a.prefs.edit().putString("zhHead"+page,head)
                    .putString("zhHeadRevision"+page,ZhLinks.verifiedRevision(revisions.get(page),folderOrderSeen.size())).apply();
            }
            nextFolder();
        }
    }
    void recordCollectionDate(android.content.SharedPreferences.Editor editor,String key,long timestamp,boolean dayOnly){
        if(timestamp<1262304000000L||timestamp>System.currentTimeMillis()+86400000L)return;
        long previous=a.prefs.getLong("zhCollectAt"+key,0);
        boolean prevExact=previous>0&&!a.flag("zhCollectApprox",key);
        if(!prevExact||timestamp>previous||timestamp==previous&&!dayOnly&&a.flag("zhCollectDay",key)){
            editor.putLong("zhCollectAt"+key,timestamp).putBoolean("zhCollectDay"+key,dayOnly).remove("zhCollectApprox"+key);
        }
        List<String> articles=catalogArticles.get(key);
        if(articles==null)return;
        for(String article:articles){
            long old=a.prefs.getLong("collectAt"+article,0);
            boolean oldExact=old>0&&!a.flag("collectApprox",article);
            if(!oldExact||timestamp>old||timestamp==old&&!dayOnly&&a.flag("collectDay",article)){
                editor.putLong("collectAt"+article,timestamp).putBoolean("collectDay"+article,dayOnly).remove("collectApprox"+article);
                changed=true;
            }
        }
    }
    void applyFolderOrder(){
        if(folderOrder.isEmpty())return;
        Map<String,Long> exact=new HashMap<>(),approx=new HashMap<>();
        for(String key:folderOrder){
            long zt=a.prefs.getLong("zhCollectAt"+key,0);
            if(zt>0){
                if(a.flag("zhCollectApprox",key))approx.merge(key,zt,Math::max);
                else exact.merge(key,zt,Math::max);
            }
            List<String> articles=catalogArticles.get(key);
            if(articles!=null)for(String id:articles){
                long at=a.prefs.getLong("collectAt"+id,0);
                if(at>0){
                    if(a.flag("collectApprox",id))approx.merge(key,at,Math::max);
                    else exact.merge(key,at,Math::max);
                }
            }
        }
        long now=System.currentTimeMillis();
        long updated=folderDates.getOrDefault(page,0L);
        long base=updated>0?Math.min(now,updated):now;
        Map<String,Long> resolved=ShelfMerge.computeOrderAnchors(folderOrder,exact,approx,base);
        if(!resolved.isEmpty()){
            SharedPreferences.Editor editor=a.prefs.edit();
            for(Map.Entry<String,Long> entry:resolved.entrySet()){
                String key=entry.getKey();
                long ts=entry.getValue();
                long oldZh=a.prefs.getLong("zhCollectAt"+key,0);
                if(oldZh<=0||a.flag("zhCollectApprox",key)){
                    editor.putLong("zhCollectAt"+key,ts).putBoolean("zhCollectDay"+key,false).putBoolean("zhCollectApprox"+key,true);
                }
                List<String> articles=catalogArticles.get(key);
                if(articles==null)continue;
                for(String id:articles){
                    long old=a.prefs.getLong("collectAt"+id,0);
                    boolean oldExact=old>0&&!a.flag("collectApprox",id);
                    if(!oldExact&&(old!=ts||!a.flag("collectApprox",id)||a.flag("collectDay",id))){
                        editor.putLong("collectAt"+id,ts).putBoolean("collectDay"+id,false).putBoolean("collectApprox"+id,true);
                        changed=true;
                    }
                }
            }
            editor.apply();
        }
        folderOrder.clear();folderOrderSeen.clear();
    }
    void remember(){
        if(fresh.isEmpty())return;
        LinkedHashMap<String,String> batch=a.syncQueue();
        batch.putAll(fresh);a.saveSyncQueue(batch);
    }
    void nextFolder(){
        applyFolderOrder();
        if(!folders.isEmpty()){load(folders.remove());return;}
        beginDetails();
    }
    void nextArticle(){
        if(fresh.isEmpty()){
            checkpoint();
            if(followCatalog){
                followCatalog=false;detail=false;load(ROOT);
            }else finish("");
            return;
        }
        String url=fresh.keySet().iterator().next();
        later(reuse||completed==0?0:100,()->load(url));
    }
    void article(JSONObject data)throws Exception{
        String warning=data.optString("warning"),blocked=data.optString("blocked");
        if(data.optBoolean("pause")||warning.contains("验证")||warning.contains("登录")||blocked.startsWith("请先登录")||blocked.startsWith("当前页面是验证")){finish("请在知乎网页完成登录或验证");return;}
        if(data.has("blocked")||data.optString("html").isEmpty()||warning.contains("尚未展开")||warning.contains("仍在加载")){
            if(++round<10){poll();return;}
            skip(data.has("blocked")?"未找到对应正文":"正文未完整加载");return;
        }
        if(!data.optString("source").equals("知乎")||data.optString("strategy").equals("通用提取")||data.optInt("length")<12&&!data.optBoolean("zhStrong")&&data.getJSONArray("images").length()==0){
            skip("未识别到完整正文");return;
        }
        String currentUrl=browser.getUrl();
        if(!Objects.equals(canonical(page),canonical(currentUrl))){skip(isHomepage(currentUrl)?"失效 · 原页已删除或跳转":"网页地址已变化");return;}
        String url=page,ua=browser.getSettings().getUserAgentString(),folder=fresh.get(url);
        data.put("url",url);serial++;articleOpen=false;errorsInRow=0;
        a.worker.execute(()->{
            try{
                boolean saved=repairOnly?repair(data,ua):a.autoArchive(this,data,ua,folder);
                a.runOnUiThread(()->{
                    if(!live())return;
                    if(!repairOnly){
                        String key=identity(url);
                        done.add(key);
                        if(saved&&data.has("localId")){
                            catalogArticles.computeIfAbsent(key,ignored->new ArrayList<>()).add(data.optString("localId"));
                        }
                    }
                    if(!repairOnly)a.prefs.edit().remove("zhFailed"+identity(url)).remove(a.reviewKey(url)).apply();
                    if(saved){
                        changed=true;added++;
                        if(repairOnly&&repairTargets.get(url).getName().equals(a.reading))a.note("正文已修复，重新打开即可阅读");
                        if(added==1||added%10==0)a.refreshSyncShelf();
                    }else skipped++;
                    complete();
                });
            }catch(Exception e){a.runOnUiThread(()->{if(live())finish("未完成保存，已保留链接");});}
        });
    }
    void skip(String why){
        if(!live()||!articleOpen)return;
        if(repairOnly){failed++;complete();return;}
        failedKeys.add(identity(page));failedUrls.put(page,why);
        a.prefs.edit().putBoolean("zhFailed"+identity(page),true).putString(a.reviewKey(page),why).apply();
        failed++;complete();
    }
    void complete(){
        serial++;waiting=false;articleOpen=false;completed++;
        fresh.remove(page);
        if(completed%10==0||completed==1)checkpoint();
        nextArticle();
    }
    void pauseByUser(){
        if(!repairOnly){
            a.prefs.edit().putBoolean(PAUSED,true).putBoolean("zhResume",false)
                .putString("zhResult","已暂停，点「立即导入」可继续").apply();
        }
        close();
        if(a.sync==this){a.sync=null;a.syncState("");}
        a.schedulePending();
    }
    void close(){
        if(stopped)return;
        if(detail)checkpoint();
        stopped=true;serial++;browser.stopLoading();
        if(browser.getParent() instanceof ViewGroup)((ViewGroup)browser.getParent()).removeView(browser);
        browser.destroy();a.cookies.flush();
    }
    void finish(String why){
        if(!live())return;
        if(!detail&&!folderOrder.isEmpty())applyFolderOrder();
        if(why.isEmpty()&&!repairOnly)a.prefs.edit().remove("zhBlockedPage").remove("zhRetryAfter").apply();
        else if(why.contains("登录")||why.contains("验证"))a.prefs.edit().putString("zhBlockedPage",page).apply();
        close();a.sync=null;
        if(repairOnly){
            if(selectedRepair==null)a.prefs.edit().putBoolean("zhChecked07",true).apply();
            String report=(why.isEmpty()?"":why+" · ")+(total==0?(selectedRepair==null?"没有发现疑似异常的旧文章":"已跳过编辑过、手选或含图的文章"):
                "已修复 "+added+" 篇"+(skipped>0?"，保留原文 "+skipped+" 篇":"")+(failed>0?"，未取得正文 "+failed+" 篇":""));
            if(manual||total>0){
                a.prefs.edit().putString("zhRepairReport",report).apply();
                a.note("知乎正文 · "+report);
            }
            a.syncState("");
            if(changed)a.refreshSyncShelf();
            if(!manual&&why.isEmpty()&&!isPaused(a.prefs)&&(a.flag("zhAuto","")||a.flag("zhResume","")))a.startSync(false,a.flag("zhResume","")?DIRECT:ROOT);
            if(!a.isDestroyed()&&a.active)a.screen.post(a::schedulePending);
            return;
        }
        boolean resume=!why.isEmpty()&&!a.syncQueue().isEmpty();
        a.prefs.edit().putBoolean("zhResume",resume).apply();
        String result=(why.isEmpty()?"":why+" · ")+"新增 "+added+" 篇"+(skipped>0?"，跳过 "+skipped+" 条":"")+(failed>0?"，待核对 "+failed+" 条":"");
        a.prefs.edit().putString("zhResult",result).putLong("zhTime",System.currentTimeMillis()).apply();
        a.syncState(why.isEmpty()?(failed==0?"":"待重试 "+failed+" 条"):why);
        if(changed)a.refreshSyncShelf();
        if(manual||added>0||failed>0)a.note("知乎导入 · "+result);
        if(!a.isDestroyed()&&a.active)a.screen.post(a::schedulePending);
    }
}

