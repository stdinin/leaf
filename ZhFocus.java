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

/** Distraction-free online Zhihu Collections portal using Desktop UA with phone-width CSS reflow. */
final class ZhFocus {
    static final String MINE_URL="https://www.zhihu.com/collections/mine";
    static final String LOGIN_URL="https://www.zhihu.com/signin?next=%2Fcollections%2Fmine";
    final Main a;
    WebView view;
    TextView titleView,rawBtn,modeBtn;
    boolean rawMode;
    boolean wasLoginPage;
    long lastToast;
    String lastAppliedUrl="";
    View customView;
    WebChromeClient.CustomViewCallback customCallback;
    FrameLayout videoOverlay;

    ZhFocus(Main owner){this.a=owner;}

    static boolean isAuthUrl(String url){
        if(url==null||!url.startsWith("https://"))return false;
        try{
            java.net.URI u=new java.net.URI(url);
            String host=u.getHost();
            if(host==null)return false;
            String h=host.toLowerCase(Locale.ROOT);
            if(h.equals("account.zhihu.com")||h.equals("passport.zhihu.com")||h.equals("captcha.zhihu.com"))return true;
            if(!h.equals("www.zhihu.com")&&!h.equals("zhihu.com"))return false;
            String p=u.getRawPath()==null?"":u.getRawPath().replaceFirst("/+$","");
            return p.equals("/signin")||p.equals("/login")||p.startsWith("/account/")
                ||p.startsWith("/captcha")||p.startsWith("/security")||p.startsWith("/unhuman");
        }catch(Exception ignored){return false;}
    }

    static boolean isDetailUrl(String url){
        if(url==null||!url.startsWith("https://"))return false;
        try{
            java.net.URI u=new java.net.URI(url);
            String host=u.getHost();
            if(host==null)return false;
            String h=host.toLowerCase(Locale.ROOT);
            String p=u.getRawPath()==null?"":u.getRawPath().replaceFirst("/+$","");
            if(h.equals("zhuanlan.zhihu.com"))return p.matches("/p/[0-9]+");
            if(!h.equals("www.zhihu.com")&&!h.equals("zhihu.com"))return false;
            return p.matches("/question/[0-9]+(?:/answer/[0-9]+)?")
                ||p.matches("/pin/[0-9]+")||p.matches("/zvideo/[0-9]+")
                ||p.matches("/p/[0-9]+")||p.matches("/tardis/zm/art/[0-9]+");
        }catch(Exception ignored){return false;}
    }

    static boolean isFolderUrl(String url){
        if(url==null||!url.startsWith("https://"))return false;
        try{
            java.net.URI u=new java.net.URI(url);
            String p=u.getRawPath()==null?"":u.getRawPath().replaceFirst("/+$","");
            return p.matches("/collection/[0-9]+");
        }catch(Exception ignored){return false;}
    }

    /** Pure URL allowlist for native WebViewClient navigation interception (also JVM-testable). */
    static boolean allowedUrl(String url,boolean rawMode){
        if(url==null||!url.startsWith("https://"))return false;
        try{
            java.net.URI u=new java.net.URI(url);
            String host=u.getHost();
            if(host==null||u.getPort()!=-1)return false;
            if(rawMode)return true;
            if(isAuthUrl(url))return true;
            String h=host.toLowerCase(Locale.ROOT);
            String p=u.getRawPath()==null?"":u.getRawPath().replaceFirst("/+$","");
            if(h.equals("zhuanlan.zhihu.com"))return p.matches("/p/[0-9]+");
            if(!h.equals("www.zhihu.com")&&!h.equals("zhihu.com"))return false;
            if(p.equals("/collections")||p.equals("/collections/mine"))return true;
            if(p.matches("/collection/[0-9]+"))return true;
            if(isDetailUrl(url))return true;
            return false;
        }catch(Exception ignored){return false;}
    }

    void open(){
        rawMode=false;
        wasLoginPage=false;
        WebView v=view=a.makeWeb();
        WebSettings s=v.getSettings();
        // Desktop UA avoids m.zhihu.com app-redirect banners; loadWithOverviewMode(false) keeps phone CSS width.
        s.setUserAgentString(PendingImport.DESKTOP_UA);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setSupportMultipleWindows(false);
        s.setDomStorageEnabled(true);
        s.setJavaScriptEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        a.cookies.setAcceptThirdPartyCookies(v,true);
        v.addJavascriptInterface(new Bridge(),"LeafZh");

        LinearLayout top=a.stack(true);
        top.addView(a.button("back","返回书架",()->{if(!a.saving)a.home();}));
        titleView=a.focusTitle(top,"知乎原网页",()->{
            if(a.saving)return;
            if(rawMode)toggleRawMode(false);
            else v.loadUrl(MINE_URL);
        });
        rawBtn=a.action("原网页",()->{if(!a.saving)toggleRawMode(!rawMode);});
        a.pad(rawBtn,4,8);rawBtn.setTextSize(13);rawBtn.setMinHeight(a.dp(40));
        top.addView(rawBtn);
        modeBtn=a.action("选项",this::showMenu);
        a.pad(modeBtn,4,8);modeBtn.setTextSize(13);modeBtn.setMinHeight(a.dp(40));
        top.addView(modeBtn);
        a.save=a.action("保存",()->{
            if(a.saving){a.cancel=true;return;}
            a.sourceURL=v.getUrl()==null?"":v.getUrl();
            a.extract(v);
        });
        a.pad(a.save,6,8);a.save.setTextSize(13);a.save.setMinHeight(a.dp(40));
        top.addView(a.save);
        a.screen.addView(top);
        ProgressBar progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        a.screen.addView(progress,Main.MATCH,a.dp(3));
        a.stretch(a.screen,v);

        v.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView w,int n){
                progress.setProgress(n);progress.setVisibility(n>=100?View.INVISIBLE:View.VISIBLE);
                if(w==view&&!rawMode&&n>=45){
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
                    // Swallow zhihu://, intent:// app redirects
                    return true;
                }
                if(!allowedUrl(target,rawMode)){
                    if(wasLoginPage&&(target.equals("https://www.zhihu.com/")||target.equals("https://www.zhihu.com"))){
                        wasLoginPage=false;
                        w.loadUrl(MINE_URL);
                        a.note("已登录，正在进入我的收藏");
                        return true;
                    }
                    toastBlocked("专注模式：仅限浏览知乎收藏");
                    return true;
                }
                return false;
            }
            @Override public void onPageStarted(WebView w,String u,Bitmap icon){
                if(w!=view)return;
                lastAppliedUrl="";
                if(rawMode){a.sourceURL=u;updateHeader(false);return;}
                if(isAuthUrl(u)){
                    wasLoginPage=true;
                    a.sourceURL=u;
                    updateHeader(true);
                    return;
                }
                if(!allowedUrl(u,false)){
                    if(wasLoginPage){
                        wasLoginPage=false;
                        a.note("已登录，正在进入我的收藏");
                    }else{
                        toastBlocked("专注模式：已返回知乎收藏");
                    }
                    w.stopLoading();
                    w.loadUrl(MINE_URL);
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
                if(r.isForMainFrame()&&w==view)a.note("知乎页面加载失败，请检查网络");
            }
        });

        a.sourceURL=MINE_URL;
        v.loadUrl(MINE_URL);
    }

    void toggleRawMode(boolean enable){
        if(view==null)return;
        rawMode=enable;
        lastAppliedUrl="";
        view.getSettings().setLoadWithOverviewMode(rawMode);
        updateHeader(false);
        if(rawMode){
            a.note("已切换为原网页（关闭重排与拦截），完成后点「专注」恢复");
            view.reload();
        }else{
            String cur=view.getUrl();
            if(allowedUrl(cur,false)&&!isAuthUrl(cur))view.reload();
            else view.loadUrl(MINE_URL);
        }
    }

    void applyGuard(){
        if(rawMode||view==null||a.web!=view)return;
        try{
            JSONObject cfg=new JSONObject().put("unlocked",false);
            view.evaluateJavascript(a.asset("zh_focus.js")+"\nwindow.__leafZhApply("+cfg+");",null);
        }catch(Exception ignored){}
    }

    void updateHeader(boolean needLogin){
        if(rawBtn!=null)rawBtn.setText(rawMode?"专注":"原网页");
        if(titleView==null)return;
        if(rawMode)titleView.setText("知乎 · 原网页");
        else if(needLogin)titleView.setText("知乎 · 请先登录");
        else titleView.setText("知乎原网页");
    }

    void showMenu(){
        String[] opts={
            rawMode?"恢复专注收藏模式":"当前显示原网页（关闭重排与拦截）",
            "回到我的收藏",
            "刷新当前页",
            "打开知乎登录页"
        };
        a.menu("知乎原网页",opts,i->{
            if(view==null)return;
            if(i==0){
                toggleRawMode(!rawMode);
            }else if(i==1){
                rawMode=false;view.getSettings().setLoadWithOverviewMode(false);updateHeader(false);
                view.loadUrl(MINE_URL);
            }else if(i==2){
                view.reload();
            }else if(i==3){
                rawMode=false;wasLoginPage=true;view.getSettings().setLoadWithOverviewMode(false);updateHeader(true);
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
        if(rawMode){
            if(target.canGoBack())target.goBack();
            else a.home();
            return;
        }
        target.evaluateJavascript("window.__leafZhBack&&window.__leafZhBack()",val->{
            if(view!=target||a.isDestroyed())return;
            if("true".equals(val))return;
            String cur=target.getUrl();
            if(isDetailUrl(cur)){
                if(target.canGoBack())target.goBack();
                else target.loadUrl(MINE_URL);
                return;
            }
            if(isFolderUrl(cur)){
                target.loadUrl(MINE_URL);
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
        view=null;titleView=null;rawBtn=null;modeBtn=null;
    }

    final class Bridge {
        @JavascriptInterface public void blocked(String msg){
            a.runOnUiThread(()->{if(a.zhFocus==ZhFocus.this&&!a.isDestroyed()&&!rawMode)toastBlocked(msg);});
        }
        @JavascriptInterface public void loginNeeded(){
            a.runOnUiThread(()->{
                if(a.zhFocus!=ZhFocus.this||a.isDestroyed()||rawMode)return;
                wasLoginPage=true;
                updateHeader(true);
                toastBlocked("请先登录知乎，若页面卡住可点顶部「原网页」");
            });
        }
        @JavascriptInterface public void onReady(){
            a.runOnUiThread(()->{
                if(a.zhFocus!=ZhFocus.this||a.isDestroyed()||rawMode)return;
                updateHeader(false);
            });
        }
    }
}
