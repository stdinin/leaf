package studio.leaf.reader;

import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Build;
import android.text.TextUtils;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.*;
import org.json.*;

/** Distraction-free X (Twitter) Likes & Bookmarks portal using Desktop UA at phone viewport width. */
final class XFocus {
    static final String LIKES_URL="https://x.com/i/history/likes";
    static final String BOOKMARKS_URL="https://x.com/i/bookmarks";
    static final String LOGIN_URL="https://x.com/i/jf/onboarding/web?redirect_after_login=%2Fi%2Fhistory%2Flikes&mode=login";
    final Main a;
    WebView view;
    TextView titleView,modeBtn;
    boolean unlocked;
    boolean wasLoginPage;
    long lastToast;
    String lastAppliedUrl="";
    View customView;
    WebChromeClient.CustomViewCallback customCallback;
    FrameLayout videoOverlay;

    XFocus(Main owner){this.a=owner;}

    static boolean isAuthUrl(String url){
        if(url==null||!url.startsWith("https://"))return false;
        try{
            java.net.URI u=new java.net.URI(url);
            String host=u.getHost();
            if(host==null)return false;
            String h=host.toLowerCase(Locale.ROOT);
            String p=u.getRawPath()==null?"":u.getRawPath().replaceFirst("/+$","");
            if(h.equals("jf.x.com"))return p.equals("/onboarding")||p.startsWith("/onboarding/");
            if(!h.equals("x.com")&&!h.equals("www.x.com")&&!h.equals("twitter.com")&&!h.equals("www.twitter.com"))return false;
            return p.equals("/login")||p.equals("/logout")||p.startsWith("/account/")
                ||p.equals("/i/flow")||p.startsWith("/i/flow/")
                ||p.equals("/i/jf/onboarding")||p.startsWith("/i/jf/onboarding/")
                ||p.startsWith("/i/oauth")||p.startsWith("/i/sso")
                ||p.startsWith("/i/arkose")||p.startsWith("/i/bounce");
        }catch(Exception ignored){return false;}
    }

    static boolean isDetailUrl(String url){
        if(url==null||!url.startsWith("https://"))return false;
        try{
            java.net.URI u=new java.net.URI(url);
            String p=u.getRawPath()==null?"":u.getRawPath().replaceFirst("/+$","");
            return p.matches("/[A-Za-z0-9_]{1,30}/status/[0-9]+(?:/(?:photo|video)/[0-9]+)?")
                ||p.matches("/i/web/status/[0-9]+")
                ||p.matches("/[A-Za-z0-9_]{1,30}/article/[0-9]+")
                ||p.matches("/i/articles/[0-9]+");
        }catch(Exception ignored){return false;}
    }

    /** Pure URL allowlist for native WebViewClient navigation interception (also JVM-testable). */
    static boolean allowedUrl(String url,boolean unlocked){
        if(url==null||!url.startsWith("https://"))return false;
        try{
            java.net.URI u=new java.net.URI(url);
            String host=u.getHost();
            if(host==null||u.getPort()!=-1)return false;
            String h=host.toLowerCase(Locale.ROOT);
            if(unlocked){
                return h.equals("x.com")||h.endsWith(".x.com")
                    ||h.equals("twitter.com")||h.endsWith(".twitter.com")
                    ||h.equals("accounts.google.com")||h.equals("appleid.apple.com");
            }
            if(isAuthUrl(url))return true;
            if(!h.equals("x.com")&&!h.equals("www.x.com")&&!h.equals("twitter.com")&&!h.equals("www.twitter.com"))return false;
            String p=u.getRawPath()==null?"":u.getRawPath().replaceFirst("/+$","");
            if(p.equals("/i/history")||p.equals("/i/history/likes")||p.equals("/i/history/bookmarks"))return true;
            if(p.equals("/i/bookmarks")||p.startsWith("/i/bookmarks/"))return true;
            if(p.matches("/[A-Za-z0-9_]{1,30}/likes"))return true;
            if(isDetailUrl(url))return true;
            return false;
        }catch(Exception ignored){return false;}
    }

    void open(){
        unlocked=false;
        wasLoginPage=false;
        WebView v=view=a.makeWeb();
        WebSettings s=v.getSettings();
        // Desktop UA prevents app-launch walls; loadWithOverviewMode(false) lets X responsive CSS render cleanly at ~390px.
        s.setUserAgentString(PendingImport.DESKTOP_UA);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setSupportMultipleWindows(false);
        s.setDomStorageEnabled(true);
        s.setJavaScriptEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        a.cookies.setAcceptThirdPartyCookies(v,true);
        v.addJavascriptInterface(new Bridge(),"LeafX");

        LinearLayout top=a.stack(true);a.pad(top,3,2);
        top.addView(a.button("back","返回书架",()->{if(!a.saving)a.home();}));
        titleView=a.action("推特点赞",()->{
            if(a.saving)return;
            unlocked=false;updateHeader(false);
            v.loadUrl(LIKES_URL);
        });
        titleView.setTextSize(15);titleView.setSingleLine();titleView.setEllipsize(TextUtils.TruncateAt.END);
        a.stretch(top,titleView);
        modeBtn=a.action("选项",this::showMenu);
        a.pad(modeBtn,5,8);modeBtn.setTextSize(13);
        top.addView(modeBtn);
        a.save=a.action("保存",()->{
            if(a.saving){a.cancel=true;return;}
            a.sourceURL=v.getUrl()==null?"":v.getUrl();
            a.extract(v);
        });
        top.addView(a.save);
        a.screen.addView(top);
        ProgressBar progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        a.screen.addView(progress,Main.MATCH,a.dp(3));
        a.stretch(a.screen,v);

        v.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView w,int n){
                progress.setProgress(n);progress.setVisibility(n>=100?View.INVISIBLE:View.VISIBLE);
                if(w==view&&n>=40){
                    String cur=w.getUrl();
                    if(cur!=null&&!cur.equals(lastAppliedUrl)){
                        lastAppliedUrl=cur;
                        applyGuard();
                    }
                }
            }
            @Override public void onShowCustomView(View full,CustomViewCallback cb){
                if(customView!=null){cb.onCustomViewHidden();return;}
                customView=full;customCallback=cb;
                videoOverlay=new FrameLayout(a);videoOverlay.setBackgroundColor(Color.BLACK);
                videoOverlay.addView(full,new FrameLayout.LayoutParams(Main.MATCH,Main.MATCH));
                a.addContentView(videoOverlay,new ViewGroup.LayoutParams(Main.MATCH,Main.MATCH));
                a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                setVideoFullscreenBars(true);
            }
            @Override public void onHideCustomView(){exitVideo();}
        });

        v.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                if(!r.isForMainFrame())return false;
                String target=r.getUrl().toString();
                if(!target.startsWith("https://")){
                    // Swallow twitter://, x://, intent:// app redirects
                    return true;
                }
                if(!allowedUrl(target,unlocked)){
                    if(wasLoginPage&&(target.equals("https://x.com/home")||target.equals("https://x.com/"))){
                        wasLoginPage=false;
                        w.loadUrl(LIKES_URL);
                        a.note("已登录，正在进入推特点赞");
                        return true;
                    }
                    toastBlocked("专注模式：仅限浏览推特点赞与书签");
                    return true;
                }
                return false;
            }
            @Override public void onPageStarted(WebView w,String u,Bitmap icon){
                if(w!=view)return;
                lastAppliedUrl="";
                if(isAuthUrl(u)){
                    wasLoginPage=true;
                    a.sourceURL=u;
                    updateHeader(true);
                    return;
                }
                if(!unlocked&&!allowedUrl(u,false)){
                    if(wasLoginPage){
                        wasLoginPage=false;
                        a.note("已登录，正在进入推特点赞");
                    }else{
                        toastBlocked("专注模式：已返回推特点赞");
                    }
                    w.stopLoading();
                    w.loadUrl(LIKES_URL);
                    return;
                }
                wasLoginPage=false;
                a.sourceURL=u;
                updateHeader(false);
            }
            @Override public void onPageFinished(WebView w,String u){
                if(w!=view)return;
                a.cookies.flush();
                a.sourceURL=u;
                lastAppliedUrl=u==null?"":u;
                updateHeader(isAuthUrl(u));
                applyGuard();
            }
            @Override public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError e){
                if(r.isForMainFrame()&&w==view)a.note("X 页面加载失败，请检查网络或代理");
            }
        });

        a.sourceURL=LIKES_URL;
        v.loadUrl(LIKES_URL);
    }

    void applyGuard(){
        if(view==null||a.web!=view)return;
        try{
            JSONObject cfg=new JSONObject().put("unlocked",unlocked);
            view.evaluateJavascript(a.asset("x_focus.js")+"\nwindow.__leafXApply("+cfg+");",null);
        }catch(Exception ignored){}
    }

    void updateHeader(boolean needLogin){
        if(titleView==null)return;
        if(needLogin)titleView.setText("推特 · 请先登录");
        else if(unlocked)titleView.setText("推特 · 登录模式");
        else titleView.setText("推特点赞");
    }

    void showMenu(){
        String[] opts={
            "回到推特点赞",
            "切换到推特书签",
            "刷新当前页",
            unlocked?"恢复专注模式锁定":"登录 / 切换账号（临时解锁）",
            "打开 X 登录页"
        };
        a.menu("推特点赞",opts,i->{
            if(view==null)return;
            if(i==0){
                unlocked=false;updateHeader(false);
                view.loadUrl(LIKES_URL);
            }else if(i==1){
                unlocked=false;updateHeader(false);
                view.loadUrl(BOOKMARKS_URL);
            }else if(i==2){
                view.reload();
            }else if(i==3){
                unlocked=!unlocked;updateHeader(false);
                if(unlocked){a.note("已临时解锁以便登录或验证，完成后点回到点赞即可恢复锁定");applyGuard();}
                else view.loadUrl(LIKES_URL);
            }else if(i==4){
                unlocked=false;wasLoginPage=true;updateHeader(true);
                view.loadUrl(LOGIN_URL);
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
        target.evaluateJavascript("window.__leafXBack&&window.__leafXBack()",val->{
            if(view!=target||a.isDestroyed())return;
            if("true".equals(val))return;
            String cur=target.getUrl();
            if(isDetailUrl(cur)){
                if(target.canGoBack())target.goBack();
                else target.loadUrl(LIKES_URL);
                return;
            }
            a.home();
        });
    }

    void setVideoFullscreenBars(boolean hide){
        Window w=a.getWindow();
        if(w==null)return;
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController ctl=w.getInsetsController();
            if(ctl!=null){
                if(hide)ctl.hide(WindowInsets.Type.statusBars()|WindowInsets.Type.navigationBars());
                else a.immersive(w);
            }
        }else if(!hide){
            a.immersive(w);
        }
    }

    void exitVideo(){
        if(videoOverlay!=null&&videoOverlay.getParent() instanceof ViewGroup){
            ((ViewGroup)videoOverlay.getParent()).removeView(videoOverlay);
        }
        videoOverlay=null;customView=null;
        if(customCallback!=null){try{customCallback.onCustomViewHidden();}catch(Exception ignored){}customCallback=null;}
        a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        setVideoFullscreenBars(false);
    }

    void close(){
        exitVideo();
        view=null;titleView=null;modeBtn=null;
    }

    final class Bridge {
        @JavascriptInterface public void blocked(String msg){
            a.runOnUiThread(()->{if(a.xFocus==XFocus.this&&!a.isDestroyed())toastBlocked(msg);});
        }
        @JavascriptInterface public void loginNeeded(){
            a.runOnUiThread(()->{
                if(a.xFocus!=XFocus.this||a.isDestroyed())return;
                wasLoginPage=true;
                updateHeader(true);
                toastBlocked("请先登录 X，登录后自动进入推特点赞");
            });
        }
        @JavascriptInterface public void onReady(){
            a.runOnUiThread(()->{
                if(a.xFocus!=XFocus.this||a.isDestroyed())return;
                updateHeader(false);
            });
        }
    }
}
