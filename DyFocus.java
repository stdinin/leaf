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

/** Distraction-free Douyin Collections portal using Desktop UA with mobile-width reflow & bottom-sheet comments. */
final class DyFocus {
    static final String FAV_URL="https://www.douyin.com/user/self?showTab=favorite_collection";
    static final String FOLDER_URL="https://www.douyin.com/user/self?showSubTab=favorite_folder&showTab=favorite_collection";
    final Main a;
    WebView view;
    TextView titleView,rawBtn,modeBtn;
    boolean rawMode;
    long lastToast;
    String lastAppliedUrl="";
    View customView;
    WebChromeClient.CustomViewCallback customCallback;
    FrameLayout videoOverlay;

    DyFocus(Main owner){this.a=owner;}

    static boolean isAuthUrl(String url){
        if(url==null||!url.startsWith("https://"))return false;
        try{
            java.net.URI u=new java.net.URI(url);
            String host=u.getHost();
            if(host==null)return false;
            String h=host.toLowerCase(Locale.ROOT);
            if(h.equals("sso.douyin.com")||h.equals("passport.douyin.com")||h.equals("open.douyin.com")
                ||h.equals("verify.snssdk.com")||h.equals("rmc.bytedance.com"))return true;
            if(!h.equals("www.douyin.com")&&!h.equals("douyin.com"))return false;
            String p=u.getRawPath()==null?"":u.getRawPath().replaceFirst("/+$","");
            return p.startsWith("/passport")||p.startsWith("/login")||p.startsWith("/verify")||p.startsWith("/captcha");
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
            if(!h.equals("www.douyin.com")&&!h.equals("douyin.com"))return false;
            String p=u.getRawPath()==null?"":u.getRawPath().replaceFirst("/+$","");
            if(p.equals("/user/self")){
                String q=u.getRawQuery();
                if(q==null||q.isEmpty())return true;
                for(String part:q.split("&")){
                    String[] kv=part.split("=",2);
                    if(kv.length==2&&"showTab".equals(kv[0]))return "favorite_collection".equals(kv[1]);
                }
                return true;
            }
            if(p.matches("/video/[0-9]+")||p.matches("/note/[0-9]+"))return true;
            return false;
        }catch(Exception ignored){return false;}
    }

    static boolean isDetailUrl(String url){
        if(url==null||!url.startsWith("https://"))return false;
        try{
            java.net.URI u=new java.net.URI(url);
            String p=u.getRawPath()==null?"":u.getRawPath().replaceFirst("/+$","");
            return p.matches("/video/[0-9]+")||p.matches("/note/[0-9]+");
        }catch(Exception ignored){return false;}
    }

    void open(){
        rawMode=false;
        WebView v=view=a.makeWeb();
        WebSettings s=v.getSettings();
        // Desktop UA prevents m.douyin.com / App launch walls; loadWithOverviewMode(false) keeps phone CSS width.
        s.setUserAgentString(PendingImport.DESKTOP_UA);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setSupportMultipleWindows(false);
        s.setDomStorageEnabled(true);
        s.setJavaScriptEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        a.cookies.setAcceptThirdPartyCookies(v,true);
        v.addJavascriptInterface(new Bridge(),"LeafDy");

        LinearLayout top=a.stack(true);a.pad(top,3,2);
        top.addView(a.button("back","返回书架",()->a.home()));
        titleView=a.action("抖音收藏",()->{
            if(rawMode)toggleRawMode(false);
            else v.loadUrl(FAV_URL);
        });
        titleView.setTextSize(15);titleView.setSingleLine();titleView.setEllipsize(TextUtils.TruncateAt.END);
        a.stretch(top,titleView);
        rawBtn=a.action("原网页",()->toggleRawMode(!rawMode));
        a.pad(rawBtn,4,8);rawBtn.setTextSize(13);
        top.addView(rawBtn);
        modeBtn=a.action("选项",this::showMenu);
        a.pad(modeBtn,4,8);modeBtn.setTextSize(13);
        top.addView(modeBtn);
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
                    // Swallow snssdk1128://, aweme://, douyin://, intent:// app redirects
                    return true;
                }
                if(!allowedUrl(target,rawMode)){
                    toastBlocked("专注模式：仅限浏览抖音收藏");
                    return true;
                }
                return false;
            }
            @Override public void onPageStarted(WebView w,String u,Bitmap icon){
                if(w!=view)return;
                lastAppliedUrl="";
                if(!rawMode&&!allowedUrl(u,false)){
                    toastBlocked("专注模式：已返回抖音收藏");
                    w.stopLoading();
                    w.loadUrl(FAV_URL);
                    return;
                }
                a.sourceURL=u;
                updateHeader(isAuthUrl(u));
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
                if(r.isForMainFrame()&&w==view)a.note("抖音页面加载失败，请检查网络");
            }
        });

        a.sourceURL=FAV_URL;
        v.loadUrl(FAV_URL);
    }

    void toggleRawMode(boolean enable){
        if(view==null)return;
        rawMode=enable;
        lastAppliedUrl="";
        view.getSettings().setLoadWithOverviewMode(rawMode);
        updateHeader(false);
        if(rawMode){
            a.note("已切换为原网页（关闭重排与拦截），登录或验证完成后点「专注」恢复");
            view.reload();
        }else{
            String cur=view.getUrl();
            if(allowedUrl(cur,false)&&!isAuthUrl(cur))view.reload();
            else view.loadUrl(FAV_URL);
        }
    }

    void applyGuard(){
        if(rawMode||view==null||a.web!=view)return;
        try{
            JSONObject cfg=new JSONObject().put("unlocked",false);
            view.evaluateJavascript(a.asset("dy_focus.js")+"\nwindow.__leafDyApply("+cfg+");",null);
        }catch(Exception ignored){}
    }

    void updateHeader(boolean needLogin){
        if(rawBtn!=null)rawBtn.setText(rawMode?"专注":"原网页");
        if(titleView==null)return;
        if(rawMode)titleView.setText("抖音 · 原网页");
        else if(needLogin)titleView.setText("抖音 · 请先登录");
        else titleView.setText("抖音收藏");
    }

    void showMenu(){
        String[] opts={
            rawMode?"恢复专注收藏模式":"当前显示原网页（关闭重排与拦截）",
            "回到收藏视频",
            "打开我的收藏夹",
            "刷新当前页"
        };
        a.menu("抖音收藏",opts,i->{
            if(view==null)return;
            if(i==0){
                toggleRawMode(!rawMode);
            }else if(i==1){
                rawMode=false;view.getSettings().setLoadWithOverviewMode(false);updateHeader(false);
                view.loadUrl(FAV_URL);
            }else if(i==2){
                rawMode=false;view.getSettings().setLoadWithOverviewMode(false);updateHeader(false);
                view.loadUrl(FOLDER_URL);
            }else if(i==3){
                view.reload();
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
        target.evaluateJavascript("window.__leafDyBack&&window.__leafDyBack()",val->{
            if(view!=target||a.isDestroyed())return;
            if("true".equals(val))return;
            String cur=target.getUrl();
            if(isDetailUrl(cur)){
                target.loadUrl(FAV_URL);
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
            a.runOnUiThread(()->{if(a.dyFocus==DyFocus.this&&!a.isDestroyed()&&!rawMode)toastBlocked(msg);});
        }
        @JavascriptInterface public void loginNeeded(){
            a.runOnUiThread(()->{
                if(a.dyFocus!=DyFocus.this||a.isDestroyed()||rawMode)return;
                updateHeader(true);
                toastBlocked("请先登录抖音，若页面卡住可点顶部「原网页」");
            });
        }
        @JavascriptInterface public void onReady(){
            a.runOnUiThread(()->{
                if(a.dyFocus!=DyFocus.this||a.isDestroyed()||rawMode)return;
                updateHeader(false);
            });
        }
    }
}
