package studio.leaf.reader;

import android.net.Uri;
import android.view.*;
import android.webkit.*;
import java.io.File;
import java.util.*;
import org.json.*;

/** One foreground pass. Only dequeue after a durable save or a verified local copy. */
final class PendingImport {
    final Main a;
    final ArrayDeque<String> todo;
    final Set<String> saved=new HashSet<>(),limited=new HashSet<>();
    WebView browser;
    int count,total,added,failed,networkErrors;
    volatile boolean stopped;
    PendingImport(Main owner,List<String> urls){
        a=owner;todo=new ArrayDeque<>(urls);total=urls.size();
    }
    boolean live(){return !stopped&&a.pendingJob==this&&a.active&&!a.isDestroyed();}
    void start(){
        a.worker.execute(()->{
            for(File f:a.items())try{
                if(stopped)return;
                JSONObject meta=new JSONObject(Main.read(new File(f,"meta")));
                if(!meta.optBoolean(ManduMarks.EXCERPTS)&&new File(f,"body").length()>0)saved.add(a.linkKey(meta.getString("url")));
            }catch(Exception ignored){}
            a.runOnUiThread(this::next);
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
        a.syncState("待读 "+(++count)+"/"+total);
        if(!a.links().contains(url)){a.screen.post(this::next);return;}
        if(saved.contains(a.linkKey(url))){finish(url,null);return;}
        String host=Uri.parse(url).getHost();
        if(!a.reviewable(url)){finish(url,"请打开确认正文");return;}
        if(limited.contains(host)){finish(url,"请在网页确认登录或访问权限");return;}
        WebView w=browser=new WebView(a);
        WebSettings s=w.getSettings();
        s.setAllowFileAccess(false);s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        a.cookies.setAcceptThirdPartyCookies(w,a.prefs.getBoolean("third:"+host,a.flag("third","")));
        w.setFocusable(false);w.setEnabled(false);w.setAlpha(0);w.setTranslationX(-5000);
        w.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        a.addContentView(w,new ViewGroup.LayoutParams(a.screen.getWidth()>0?a.screen.getWidth():900,1200));
        w.setWebViewClient(new WebViewClient(){
            boolean same(String u){
                return Main.valid(u)&&host.equals(Uri.parse(u).getHost())&&Uri.parse(u).getPort()==-1;
            }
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
                if(code==429||code==401||code==403)limited.add(host);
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
                networkErrors=0;int token=++generation;
                a.screen.postDelayed(()->inspect(token,u,0),700);
            }
            void inspect(int token,String u,int attempts){
                if(!current()||token!=generation||!Objects.equals(u,w.getUrl()))return;
                w.evaluateJavascript(a.asset("pending.js")+"("+a.extractor(0,url)+")",raw->{
                    if(!current()||token!=generation||!Objects.equals(u,w.getUrl()))return;
                    try{
                        JSONObject obj=new JSONObject(raw);
                        String issue=obj.optString("blocked",obj.optString("warning")).trim();
                        if(!issue.isEmpty()){
                            if(attempts<3){a.screen.postDelayed(()->inspect(token,u,attempts+1),800);return;}
                            fail(issue);return;
                        }
                        obj.put("url",url);
                        String ua=w.getSettings().getUserAgentString();
                        browser=null;destroy(w);
                        if(!a.links().contains(url)){next();return;}
                        a.worker.execute(()->{
                            boolean ok=false;
                            try{if(!stopped)ok=a.autoArchive(null,obj,ua,"");}catch(Exception ignored){}
                            boolean success=ok;
                            a.runOnUiThread(()->{if(live()){if(success)added++;finish(url,success?null:"保存失败");}});
                        });
                    }catch(Exception ex){fail("未识别到正文");}
                });
            }
        });
        a.screen.postDelayed(()->{if(live()&&browser==w)finish(url,"网页加载超时");},20000);
        w.loadUrl(url);
    }
    void finish(String url,String reason){
        if(browser!=null){WebView w=browser;browser=null;destroy(w);}
        ArrayList<String> links=a.links();
        if(links.contains(url)){
            if(reason==null){
                links.remove(url);a.storeLinks(links);a.prefs.edit().remove(a.reviewKey(url)).apply();
            }else{
                failed++;a.prefs.edit().putString(a.reviewKey(url),"待处理 · "+reason).apply();
            }
        }
        a.screen.postDelayed(this::next,reason==null?100:25);
    }
    void destroy(WebView w){
        if(w.getParent() instanceof ViewGroup)((ViewGroup)w.getParent()).removeView(w);
        w.destroy();
    }
    void close(){
        stopped=true;
        if(browser!=null){destroy(browser);browser=null;}
        if(a.pendingJob==this){a.pendingJob=null;a.syncState("");}
    }
}
