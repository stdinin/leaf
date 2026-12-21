package studio.leaf.reader;

import android.net.Uri;
import android.view.*;
import android.webkit.*;
import java.io.File;
import java.util.*;
import org.json.*;

/** One foreground pass. Only dequeue after a durable save or a verified local copy. */
final class PendingImport {
    static final long COOLDOWN_MS=120_000L;
    static final String DESKTOP_UA="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    static final String DEAD_ISSUE="(?s).*(?:仅支持在小红书\\s*APP|已删除|不存在|页面不见).*";
    static final String SKIP_EXT=".*\\.(?:pdf|zip|rar|7z|tar|gz|bz2|xz|apk|exe|dmg|iso|msi|deb|rpm|png|jpe?g|gif|webp|svg|ico|bmp|avif|mp[34]|m4[av]|mov|avi|mkv|webm|wav|flac|ogg|docx?|xlsx?|pptx?|epub|mobi|ttf|otf|woff2?|css|js|json|xml|rss|atom)";
    static final String SKIP_PATH="/(?:signin|sign-in|login|log-in|signup|sign-up|register|logout|oauth2?|auth|captcha|security|unhuman|passport|search|video|videos|watch|live|shorts|reel|reels|bangumi|play|settings|notifications|cart|checkout|download)(?:/.*)?|/account/(?:login|signin|register|security)(?:/.*)?";
    final Main a;
    final ArrayDeque<String> todo;
    final Set<String> saved=new HashSet<>();
    final Map<String,Long> cooldownUntil=new HashMap<>();
    final Map<String,Integer> forbiddenStreak=new HashMap<>();
    WebView browser;
    int count,total,added,failed,networkErrors;
    volatile boolean stopped,paused;
    boolean scanned;
    String inFlightUrl;
    static boolean hostIs(String host,String domain){
        return host.equals(domain)||host.endsWith("."+domain);
    }
    static String stripPrefix(String host){
        String h=host.toLowerCase(Locale.ROOT);
        if(h.startsWith("www."))return h.substring(4);
        if(h.startsWith("m."))return h.substring(2);
        return h;
    }
    static boolean isSpaHost(String host){
        if(host==null)return false;
        String h=host.toLowerCase(Locale.ROOT);
        return hostIs(h,"x.com")||hostIs(h,"twitter.com")||hostIs(h,"xiaohongshu.com")||
            hostIs(h,"notion.site")||hostIs(h,"feishu.cn")||hostIs(h,"larkoffice.com")||hostIs(h,"yuque.com");
    }
    static boolean isPermanentFailure(String status){
        if(status==null)return false;
        return status.contains("失效 · ")||status.contains("仅支持在小红书 APP")||status.contains("HTTP 404")||status.contains("HTTP 410");
    }
    static boolean sameSite(String fromHost,String toUrl){
        if(fromHost==null||!Main.valid(toUrl))return false;
        Uri u=Uri.parse(toUrl);
        String toHost=u.getHost();
        if(toHost==null||u.getPort()!=-1)return false;
        if(fromHost.equalsIgnoreCase(toHost))return true;
        String fh=fromHost.toLowerCase(Locale.ROOT),th=toHost.toLowerCase(Locale.ROOT);
        if(hostIs(fh,"xhslink.com")&&hostIs(th,"xiaohongshu.com"))return true;
        String a=stripPrefix(fh),b=stripPrefix(th);
        return a.equals(b)&&a.contains(".")&&!a.matches("(?:co|com|net|org|gov|edu|ac)\\.[a-z]{2}");
    }
    static boolean supported(String url){
        if(url==null||!Main.valid(url))return false;
        Uri u=Uri.parse(url);
        String host=u.getHost(),path=u.getPath();
        if(host==null||u.getPort()!=-1||path==null||path.contains(".."))return false;
        String h=host.toLowerCase(Locale.ROOT);
        if(!h.contains(".")||h.matches("[0-9.]+")||h.startsWith("["))return false;
        String p=path.replaceFirst("/+$","");
        if(p.isEmpty())return false;
        String lp=p.toLowerCase(Locale.ROOT);
        if(lp.matches(SKIP_EXT)||lp.matches(SKIP_PATH))return false;
        if(h.equals("youtu.be")||h.equals("v.qq.com")||hostIs(h,"youtube.com")||hostIs(h,"douyin.com")||
            hostIs(h,"tiktok.com")||hostIs(h,"youku.com")||hostIs(h,"iqiyi.com")||hostIs(h,"vimeo.com")||hostIs(h,"twitch.tv"))return false;
        if(hostIs(h,"baidu.com")&&lp.equals("/s"))return false;
        if(hostIs(h,"zhihu.com"))return p.matches("/(question/\\d+(/answer/\\d+)?|pin/\\d+|p/\\d+|tardis/zm/art/\\d+)");
        if(h.equals("mp.weixin.qq.com"))return p.matches("/s(/[\\w-]+)?");
        if(hostIs(h,"bilibili.com"))return p.matches("/(read/(?:cv|mobile/)[0-9]+|opus/[0-9]+)");
        if(hostIs(h,"x.com")||hostIs(h,"twitter.com"))return p.matches("/[\\w.-]+/status/\\d+");
        if(hostIs(h,"xiaohongshu.com"))return p.matches("/(discovery/item|explore)/[\\w-]+");
        if(hostIs(h,"linux.do"))return p.matches("/t/[^/]+/\\d+(/\\d+)?");
        if(hostIs(h,"wikipedia.org"))return p.startsWith("/wiki/")&&!p.startsWith("/wiki/Special:");
        if(h.equals("developer.mozilla.org"))return p.contains("/docs/");
        if(h.equals("stackoverflow.com"))return p.startsWith("/questions/");
        if(h.equals("github.com")){
            if(lp.matches("/(?:settings|login|topics|explore|trending|search|orgs|sponsors|marketplace|features|pricing|about)(?:/.*)?"))return false;
            return p.matches("/[\\w.-]+/[\\w.-]+(?:/(?:tree|blob|wiki|discussions|issues|pull)/.+)?");
        }
        return true;
    }
    PendingImport(Main owner,List<String> urls){
        a=owner;todo=new ArrayDeque<>(urls);total=urls.size();
    }
    boolean live(){return !stopped&&!paused&&a.pendingJob==this&&a.active&&!a.isDestroyed();}
    boolean isPaused(){return paused;}
    void pause(){
        if(stopped||paused)return;
        paused=true;
        if(browser!=null){destroy(browser);browser=null;}
        if(inFlightUrl!=null){todo.addFirst(inFlightUrl);inFlightUrl=null;if(count>0)count--;}
        if(a.pendingJob==this)a.syncState("待读已暂停 "+count+"/"+total);
    }
    void resume(){
        if(stopped||!paused||a.pendingJob!=this||!a.active||a.isDestroyed())return;
        paused=false;
        if(scanned)next();
    }
    void start(){
        a.worker.execute(()->{
            for(File f:a.items())try{
                if(stopped)return;
                JSONObject meta=new JSONObject(Main.read(new File(f,"meta")));
                if(!meta.optBoolean(ManduMarks.EXCERPTS)&&new File(f,"body").length()>0)saved.add(a.linkKey(meta.getString("url")));
            }catch(Exception ignored){}
            a.runOnUiThread(()->{
                if(stopped)return;
                Set<String> seen=new HashSet<>();
                ArrayDeque<String> dedup=new ArrayDeque<>();
                for(String u:todo)if(seen.add(a.linkKey(u)))dedup.add(u);
                todo.clear();todo.addAll(dedup);total=todo.size();
                scanned=true;next();
            });
        });
    }
    void next(){
        if(!live())return;
        if(a.busy){close();a.schedulePending();return;}
        if(todo.isEmpty()){
            close();
            if(added>0)a.refreshSyncShelf();
            if(added+failed>0)a.note("待读已存 "+added+" 篇"+(failed>0?"，待手动处理 "+failed+" 条":""));
            a.schedulePending();return;
        }
        String url=todo.remove();
        String host=Uri.parse(url).getHost();
        a.syncState("待读 "+(++count)+"/"+total+(host==null||host.isEmpty()?"":" · "+host));
        if(!a.links().contains(url)){a.screen.post(this::next);return;}
        if(saved.contains(a.linkKey(url))){finish(url,null);return;}
        if(!supported(url)&&!a.reviewable(url)){finish(url,"请打开确认正文");return;}
        String hostKey=host==null?"":host.toLowerCase(Locale.ROOT);
        Long until=cooldownUntil.get(hostKey);
        if(until!=null){
            if(System.currentTimeMillis()<until){finish(url,"请在网页确认登录或访问权限");return;}
            cooldownUntil.remove(hostKey);
        }
        inFlightUrl=url;
        WebView w=browser=new WebView(a);
        WebSettings s=w.getSettings();
        s.setAllowFileAccess(false);s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        boolean desktopXhs=hostIs(hostKey,"xiaohongshu.com")||hostIs(hostKey,"xhslink.com");
        if(desktopXhs){
            s.setUserAgentString(DESKTOP_UA);
            s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);
        }
        // Images are downloaded separately after archiving; skip them in the hidden WebView.
        s.setLoadsImagesAutomatically(false);s.setBlockNetworkImage(true);
        a.cookies.setAcceptThirdPartyCookies(w,a.prefs.getBoolean("third:"+host,a.flag("third","")));
        w.setFocusable(false);w.setEnabled(false);w.setAlpha(0);w.setTranslationX(-5000);
        w.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        int width=desktopXhs?Math.max(a.screen.getWidth(),1130):(a.screen.getWidth()>0?a.screen.getWidth():900);
        a.addContentView(w,new ViewGroup.LayoutParams(width,1200));
        w.setWebViewClient(new WebViewClient(){
            boolean same(String u){return sameSite(host,u);}
            boolean current(){return live()&&w==browser;}
            void fail(String why){
                if(current()){browser=null;a.screen.post(()->{destroy(w);if(live())finish(url,why);});}
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){
                if(!req.isForMainFrame())return false;
                if(same(req.getUrl().toString()))return false;
                fail("跨站跳转，请确认");return true;
            }
            @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse res){
                if(!current()||!r.isForMainFrame())return;
                int code=res.getStatusCode();
                if(code==404||code==410){fail("失效 · HTTP "+code);return;}
                if(code==429||code==401)cooldownUntil.put(hostKey,System.currentTimeMillis()+COOLDOWN_MS);
                else if(code==403){
                    int streak=(forbiddenStreak.containsKey(hostKey)?forbiddenStreak.get(hostKey):0)+1;
                    forbiddenStreak.put(hostKey,streak);
                    if(streak>=2)cooldownUntil.put(hostKey,System.currentTimeMillis()+COOLDOWN_MS);
                }
                fail("HTTP "+code);
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError err){
                if(!current()||!r.isForMainFrame())return;
                if(err.getErrorCode()==ERROR_CONNECT||err.getErrorCode()==ERROR_HOST_LOOKUP){
                    if(++networkErrors>=3){
                        a.screen.post(()->{if(current()){close();a.note("网络异常，待读进度已保留");}});
                        return;
                    }
                }
                fail("加载失败");
            }
            @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail info){
                fail("网页进程退出");return true;
            }
            int generation;
            @Override public void onPageFinished(WebView view,String u){
                if(!current()||!Objects.equals(u,w.getUrl()))return;
                if(!same(u)){fail("需确认跳转");return;}
                networkErrors=0;forbiddenStreak.remove(hostKey);int token=++generation;
                a.screen.postDelayed(()->inspect(token,u,0),700);
            }
            void inspect(int token,String u,int attempts){
                if(!current()||token!=generation||!Objects.equals(u,w.getUrl()))return;
                String loadedHost=Uri.parse(u).getHost();
                String lh=loadedHost==null?"":loadedHost.toLowerCase(Locale.ROOT);
                String extractor=a.extractor(0,url);
                if(hostIs(hostKey,"x.com")||hostIs(hostKey,"twitter.com")||hostIs(lh,"x.com")||hostIs(lh,"twitter.com")){
                    extractor=extractor.replace("const autoExpand=false","const autoExpand=true");
                }
                boolean spa=isSpaHost(hostKey)||isSpaHost(lh);
                int maxAttempts=spa?8:3;
                long delay=spa?900L:800L;
                w.evaluateJavascript(a.asset("pending.js")+"("+extractor+")",raw->{
                    if(!current()||token!=generation||!Objects.equals(u,w.getUrl()))return;
                    try{
                        JSONObject obj=new JSONObject(raw);
                        String issue=obj.optString("blocked").trim();
                        if(!issue.isEmpty()){
                            boolean dead=issue.matches(DEAD_ISSUE);
                            if(attempts<(dead?1:maxAttempts)){a.screen.postDelayed(()->inspect(token,u,attempts+1),delay);return;}
                            fail(dead?"失效 · "+issue:issue);return;
                        }
                        obj.put("url",url);
                        String ua=w.getSettings().getUserAgentString();
                        inFlightUrl=null;browser=null;destroy(w);
                        if(!a.links().contains(url)){next();return;}
                        a.worker.execute(()->{
                            boolean ok=false;
                            try{if(!stopped)ok=a.autoArchive(null,obj,ua,"");}catch(Exception ignored){}
                            boolean success=ok;
                            a.runOnUiThread(()->{
                                if(stopped||a.isDestroyed())return;
                                if(success){added++;saved.add(a.linkKey(url));}
                                if(live())finish(url,success?null:"保存失败");
                                else if(success){
                                    ArrayList<String> links=a.links();
                                    if(links.remove(url)){a.storeLinks(links);a.prefs.edit().remove(a.reviewKey(url)).apply();}
                                }else if(paused){
                                    todo.addFirst(url);if(count>0)count--;
                                }
                            });
                        });
                    }catch(Exception ex){fail("未识别到正文");}
                });
            }
        });
        a.screen.postDelayed(()->{if(live()&&browser==w)finish(url,"网页加载超时");},isSpaHost(hostKey)||desktopXhs?25000:20000);
        w.loadUrl(url);
    }
    void finish(String url,String reason){
        inFlightUrl=null;
        if(browser!=null){WebView w=browser;browser=null;destroy(w);}
        ArrayList<String> links=a.links();
        if(links.contains(url)){
            if(reason==null){
                links.remove(url);a.storeLinks(links);a.prefs.edit().remove(a.reviewKey(url)).apply();
            }else{
                failed++;
                String status=reason.startsWith("失效 · ")?reason:"待处理 · "+reason;
                a.prefs.edit().putString(a.reviewKey(url),status).apply();
            }
        }
        if(live())a.screen.postDelayed(this::next,reason==null?100:25);
    }
    void destroy(WebView w){
        if(w.getParent() instanceof ViewGroup)((ViewGroup)w.getParent()).removeView(w);
        w.destroy();
    }
    void close(){
        stopped=true;paused=false;inFlightUrl=null;
        if(browser!=null){destroy(browser);browser=null;}
        if(a.pendingJob==this){a.pendingJob=null;a.syncState("");}
    }
}
