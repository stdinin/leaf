package studio.leaf.reader;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.text.TextUtils;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.*;
import org.json.*;

/** Distraction-free Xiaohongshu Collections portal using Desktop UA at phone viewport width. */
final class XhsFocus {
    static final String PREF_UID="xhsUid";
    static final String HOME="https://www.xiaohongshu.com/explore";
    final Main a;
    WebView view;
    TextView titleView,rawBtn;
    boolean rawMode;
    boolean bootstrapping;
    long lastToast;
    String lastAppliedUrl="";
    View customView;
    WebChromeClient.CustomViewCallback customCallback;
    FrameLayout videoOverlay;

    XhsFocus(Main owner){this.a=owner;}

    static String favUrl(String uid){
        return "https://www.xiaohongshu.com/user/profile/"+uid+"?tab=fav&subTab=note";
    }

    static boolean validUid(String uid){
        return uid!=null&&uid.matches("[0-9a-fA-F]{16,32}");
    }

    /** Pure URL allowlist for native WebViewClient navigation interception (also JVM-testable via URI). */
    static boolean allowedUrl(String url,String ownUid,boolean rawMode){
        if(url==null||!url.startsWith("https://"))return false;
        try{
            java.net.URI u=new java.net.URI(url);
            String host=u.getHost();
            if(host==null||u.getPort()!=-1)return false;
            if(rawMode)return true;
            String h=host.toLowerCase(Locale.ROOT);
            if(!validUid(ownUid)){
                return h.equals("xiaohongshu.com")||h.endsWith(".xiaohongshu.com")
                    ||h.equals("xhslink.com")||h.endsWith(".xhslink.com");
            }
            String p=u.getRawPath()==null?"":u.getRawPath().replaceFirst("/+$","");
            if(h.endsWith(".xiaohongshu.com")&&p.startsWith("/website-login"))return true;
            if(!h.equals("www.xiaohongshu.com")&&!h.equals("xiaohongshu.com"))return false;
            if(p.matches("/(?:website-login|captcha|security|verify)(?:/.*)?"))return true;
            if(p.equals("/user/profile/"+ownUid)){
                String q=u.getRawQuery();
                if(q==null||q.isEmpty())return true;
                for(String part:q.split("&")){
                    String[] kv=part.split("=",2);
                    if(kv.length==2&&"tab".equals(kv[0]))return "fav".equals(kv[1]);
                }
                return true;
            }
            if(p.startsWith("/user/profile/"+ownUid+"/")){
                String rest=p.substring(("/user/profile/"+ownUid+"/").length());
                return rest.matches("[0-9a-zA-Z_-]+");
            }
            if(p.matches("/explore/[0-9a-zA-Z_-]+"))return true;
            if(p.matches("/discovery/item/[0-9a-zA-Z_-]+"))return true;
            if(p.matches("/board/[0-9a-zA-Z_-]+"))return true;
            return false;
        }catch(Exception ignored){return false;}
    }

    String uid(){return a.field(PREF_UID,"");}

    void open(){
        String savedUid=uid();
        rawMode=false;
        bootstrapping=true;
        WebView v=view=a.makeWeb();
        WebSettings s=v.getSettings();
        // Desktop UA prevents mobile app-redirect walls; loadWithOverviewMode(false) keeps phone CSS width (~390px).
        s.setUserAgentString(PendingImport.DESKTOP_UA);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setSupportMultipleWindows(false);
        s.setDomStorageEnabled(true);
        s.setJavaScriptEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        a.cookies.setAcceptThirdPartyCookies(v,true);
        v.addJavascriptInterface(new Bridge(),"LeafXhs");

        LinearLayout top=a.stack(true);
        top.addView(a.portalBack());
        titleView=a.focusTitle(top,validUid(savedUid)?"小红书收藏":"小红书 · 请先登录",()->{
            if(a.saving)return;
            if(rawMode)toggleRawMode(false);
            else goFav();
        });
        rawBtn=a.action("原网页",()->{if(!a.saving)toggleRawMode(!rawMode);});
        a.portalAction(top,rawBtn);
        a.save=a.action("保存",()->{
            if(a.saving){a.cancel=true;return;}
            a.sourceURL=v.getUrl()==null?"":v.getUrl();
            a.extract(v);
        });
        a.save.setOnLongClickListener(b->{a.extractionMenu(v);return true;});
        a.portalAction(top,a.save);
        a.portalMenu(top,this::showMenu);
        a.screen.addView(top);
        ProgressBar progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        a.screen.addView(progress,Main.MATCH,a.dp(2));
        a.stretch(a.screen,v);

        v.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView w,int n){
                progress.setProgress(n);progress.setVisibility(n>=100?View.INVISIBLE:View.VISIBLE);
            }
            @Override public void onShowCustomView(View full,CustomViewCallback cb){
                if(customView!=null){cb.onCustomViewHidden();return;}
                customView=full;customCallback=cb;
                videoOverlay=new FrameLayout(a);videoOverlay.setBackgroundColor(Color.BLACK);
                videoOverlay.addView(full,new FrameLayout.LayoutParams(Main.MATCH,Main.MATCH));
                a.addContentView(videoOverlay,new ViewGroup.LayoutParams(Main.MATCH,Main.MATCH));
            }
            @Override public void onHideCustomView(){exitVideo();}
        });

        v.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                if(!r.isForMainFrame())return false;
                String target=r.getUrl().toString();
                if(!target.startsWith("https://")){
                    // Swallow app-scheme redirects (xhsdiscover://, intent://, etc.)
                    return true;
                }
                if(bootstrapping&&isExploreHome(target))return false;
                if(!allowedUrl(target,uid(),rawMode)){
                    toastBlocked("专注收藏模式：仅限浏览小红书收藏");
                    return true;
                }
                return false;
            }
            @Override public void onPageStarted(WebView w,String u,Bitmap icon){
                if(w!=view)return;
                lastAppliedUrl="";
                if(!rawMode&&!(bootstrapping&&isExploreHome(u))&&validUid(uid())&&!allowedUrl(u,uid(),false)){
                    toastBlocked("专注收藏模式：已返回我的收藏");
                    w.stopLoading();
                    bootstrapping=true;
                    w.loadUrl(HOME);
                    return;
                }
                a.sourceURL=u;
            }
            @Override public void onPageFinished(WebView w,String u){
                if(w!=view)return;
                a.cookies.flush();
                a.sourceURL=u;
                lastAppliedUrl=u==null?"":u;
                applyGuard();
            }
            @Override public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError e){
                if(r.isForMainFrame()&&w==view)a.portalError(w,"小红书");
            }
        });

        // Always bootstrap through /explore and transition into profile->收藏 via SPA click
        // to avoid Xiaohongshu's server-side "risk pass" WAF on cold direct /user/profile GETs.
        a.sourceURL=HOME;
        v.loadUrl(HOME);
        if(!validUid(savedUid))a.note("请先登录小红书，若卡住可点顶部「原网页」");
    }

    static boolean isExploreHome(String url){
        if(url==null)return false;
        try{
            java.net.URI u=new java.net.URI(url);
            String h=u.getHost()==null?"":u.getHost().toLowerCase(Locale.ROOT);
            String p=u.getRawPath()==null?"":u.getRawPath().replaceFirst("/+$","");
            return (h.equals("www.xiaohongshu.com")||h.equals("xiaohongshu.com"))&&(p.equals("/explore")||p.isEmpty());
        }catch(Exception ignored){return false;}
    }

    void goFav(){
        if(view==null)return;
        rawMode=false;
        view.getSettings().setLoadWithOverviewMode(false);
        updateHeader();
        view.evaluateJavascript("window.__leafXhsGoFav&&window.__leafXhsGoFav()",val->{
            if(view==null||a.isDestroyed())return;
            if(!"true".equals(val)){
                bootstrapping=true;
                view.loadUrl(HOME);
            }
        });
    }

    void toggleRawMode(boolean enable){
        if(view==null)return;
        rawMode=enable;
        lastAppliedUrl="";
        view.getSettings().setLoadWithOverviewMode(rawMode);
        updateHeader();
        if(rawMode){
            bootstrapping=false;
            a.note("已切换为原网页（关闭净化与拦截），登录或验证完成后点「专注」恢复");
            view.reload();
        }else{
            String id=uid();
            String cur=view.getUrl();
            if(validUid(id)&&allowedUrl(cur,id,false)&&cur!=null&&!cur.contains("/website-login")){
                bootstrapping=false;
                view.reload();
            }else{
                bootstrapping=true;
                view.loadUrl(HOME);
            }
        }
    }

    void applyGuard(){
        if(rawMode||view==null||a.web!=view)return;
        try{
            JSONObject cfg=new JSONObject().put("uid",uid()).put("unlocked",!validUid(uid())).put("bootstrap",bootstrapping);
            view.evaluateJavascript(a.asset("xhs_focus.js")+"\nwindow.__leafXhsApply("+cfg+");",null);
        }catch(Exception ignored){}
    }

    void updateHeader(){
        if(rawBtn!=null)rawBtn.setText(rawMode?"专注":"原网页");
        if(titleView==null)return;
        if(rawMode)titleView.setText("小红书 · 原网页");
        else if(!validUid(uid()))titleView.setText("小红书 · 请先登录");
        else titleView.setText("小红书收藏");
    }

    void showMenu(){
        boolean hasId=validUid(uid());
        ArrayList<String> opts=new ArrayList<>();
        opts.add(rawMode?"恢复专注收藏模式":"显示原网页");
        opts.add("回到我的收藏");
        opts.add("刷新当前页");
        if(hasId)opts.add("重新识别小红书账号");
        a.menu("小红书收藏",opts.toArray(new String[0]),i->{
            if(view==null)return;
            if(i==0){
                toggleRawMode(!rawMode);
            }else if(i==1){
                goFav();
            }else if(i==2){
                view.reload();
            }else if(i==3){
                a.prefs.edit().remove(PREF_UID).apply();
                rawMode=false;bootstrapping=true;view.getSettings().setLoadWithOverviewMode(false);updateHeader();
                view.loadUrl(HOME);
                a.note("已清除记录，进入个人页后将自动重新识别账号");
            }
        });
    }

    void toastBlocked(String msg){
        long now=System.currentTimeMillis();
        if(now-lastToast<1800)return;
        lastToast=now;
        a.note(msg);
    }

    void handleBack(){
        if(customView!=null){exitVideo();return;}
        WebView target=view;
        if(target==null){a.home();return;}
        if(rawMode){
            if(target.canGoBack())target.goBack();
            else a.home();
            return;
        }
        target.evaluateJavascript("window.__leafXhsBack&&window.__leafXhsBack()",val->{
            if(view!=target||a.isDestroyed())return;
            if("true".equals(val))return;
            String cur=target.getUrl(), id=uid();
            if(validUid(id)&&cur!=null&&allowedUrl(cur,id,false)){
                String path=java.net.URI.create(cur).getRawPath().replaceFirst("/+$","");
                if(path.startsWith("/explore/")||path.startsWith("/discovery/item/")||path.startsWith("/board/")||path.startsWith("/user/profile/"+id+"/")){
                    if(!Main.backTo(target,u->allowedUrl(u,id,false)&&java.net.URI.create(u).getRawPath().replaceFirst("/+$","").equals("/user/profile/"+id)))goFav();
                    return;
                }
            }
            a.home();
        });
    }

    void exitVideo(){
        if(videoOverlay!=null&&videoOverlay.getParent() instanceof ViewGroup){
            ((ViewGroup)videoOverlay.getParent()).removeView(videoOverlay);
        }
        videoOverlay=null;customView=null;
        if(customCallback!=null){try{customCallback.onCustomViewHidden();}catch(Exception ignored){}customCallback=null;}
    }

    void close(){
        exitVideo();
        view=null;titleView=null;rawBtn=null;
    }

    final class Bridge {
        @JavascriptInterface public void onUid(String found){
            if(!validUid(found))return;
            a.runOnUiThread(()->{
                if(view==null||a.xhsFocus!=XhsFocus.this||a.isDestroyed()||rawMode)return;
                String prev=uid();
                a.prefs.edit().putString(PREF_UID,found).apply();
                updateHeader();
                if(!found.equals(prev))a.note("已识别账号并进入专注收藏模式");
                applyGuard();
            });
        }
        @JavascriptInterface public void onInFav(){
            a.runOnUiThread(()->{
                if(a.xhsFocus==XhsFocus.this&&!a.isDestroyed())bootstrapping=false;
            });
        }
        @JavascriptInterface public void blocked(String msg){
            a.runOnUiThread(()->{if(a.xhsFocus==XhsFocus.this&&!a.isDestroyed()&&!rawMode)toastBlocked(msg);});
        }
        @JavascriptInterface public void loginNeeded(){
            a.runOnUiThread(()->{
                if(a.xhsFocus!=XhsFocus.this||a.isDestroyed()||rawMode)return;
                updateHeader();
                toastBlocked("请先登录或完成验证，若页面卡住可点顶部「原网页」");
            });
        }
    }
}
