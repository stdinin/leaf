package studio.leaf.reader;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import org.json.*;

public class Main extends Activity {
    int PAPER=0xffffffff,INK=0xff080808,GREEN=0xff141414,MUTED=0xff797979;
    static final int MATCH=-1,WRAP=-2;
    static final String OFFLINE="https://leaf.invalid/";
    static final Pattern LINK=ZhLinks.TEXT_URL;
    LinearLayout screen;
    WebView web;
    SharedPreferences prefs;
    File shelf;
    String reading,query="";
    boolean saving;
    volatile boolean cancel;
    TextView save;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    final android.webkit.CookieManager cookies=android.webkit.CookieManager.getInstance();

    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    GradientDrawable shape(int color,int r){
        GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(r));return b;
    }
    // Touch feedback for tappable rows and text actions.
    void pressable(View v,int radius){pressable(v,radius,Color.TRANSPARENT);}
    void pressable(View v,int radius,int content){
        v.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(dark?0x22ffffff:0x14000000),
            content==Color.TRANSPARENT?null:shape(content,radius),shape(Color.WHITE,radius)));
    }
    LinearLayout stack(boolean horizontal){
        LinearLayout l=new LinearLayout(this);l.setOrientation(horizontal?0:1);
        l.setGravity(horizontal?Gravity.CENTER_VERTICAL:Gravity.TOP);return l;
    }
    TextView label(String s,int sp,int color,boolean bold){
        TextView v=new TextView(this);v.setText(s);v.setTextSize(sp);v.setTextColor(color);
        v.setIncludeFontPadding(false);
        v.setTypeface(prefs.getBoolean("system",false)?(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT):(bold?this.bold:regular));
        return v;
    }
    TextView action(String s,Runnable run){
        TextView a=label(s,15,GREEN,true);pad(a,11,12);a.setGravity(Gravity.CENTER);
        pressable(a,10);
        a.setOnClickListener(v->run.run());a.setMinHeight(dp(46));return a;
    }
    void stretch(LinearLayout l,View v){
        l.addView(v,l.getOrientation()==0?new LinearLayout.LayoutParams(0,WRAP,1):new LinearLayout.LayoutParams(MATCH,0,1));
    }
    void note(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    String asset(String name){
        try(InputStream in=getAssets().open(name);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;
            while((n=in.read(b))!=-1)out.write(b,0,n);
            return out.toString("UTF-8");
        }catch(IOException ex){throw new IllegalStateException(ex);}
    }
    static String read(File f)throws IOException{return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);}
    static void write(File f,String s)throws IOException{Files.write(f.toPath(),s.getBytes(StandardCharsets.UTF_8));}
    static void remove(File file){Archive.deleteTree(file);}
    void flush(){
        cookies.flush();
        if(web!=null&&reading!=null&&!reviewingNote)prefs.edit().putInt("scroll"+reading,web.getScrollY()).apply();
    }
    XhsFocus xhsFocus;
    BiliFocus biliFocus;
    XFocus xFocus;
    DyFocus dyFocus;
    ZhFocus zhFocus;
    boolean inFocusPortal(){return xhsFocus!=null||biliFocus!=null||xFocus!=null||dyFocus!=null||zhFocus!=null;}
    boolean fullScreenMode(){return reading!=null||inFocusPortal();}
    Typeface bundled(String file,Typeface fallback){
        try{return Typeface.createFromAsset(getAssets(),file);}catch(RuntimeException missing){return fallback;}
    }
    ImageView portalBack(){
        ImageView arrow=button("back","返回上一级，长按回到收藏",this::onBackPressed);
        arrow.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));
        pad(arrow,13,13);
        arrow.setOnLongClickListener(v->{if(!saving)home();return true;});
        return arrow;
    }
    TextView focusTitle(LinearLayout top,String label,Runnable click){
        TextView t=action(label,click);
        t.setTextSize(15);t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        t.setPadding(0,dp(8),dp(4),dp(8));t.setMinHeight(dp(48));
        t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);
        stretch(top,t);return t;
    }
    void portalAction(LinearLayout top,TextView t){
        t.setMinWidth(dp(48));t.setMinHeight(dp(48));t.setMaxWidth(dp(80));
        t.setTextSize(14);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);
        pad(t,6,8);
        t.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(dark?0x22ffffff:0x17000000),null,shape(Color.WHITE,8)));
        top.addView(t);
    }
    void portalMenu(LinearLayout top,Runnable menu){
        ImageView b=button("dots","更多选项",()->{if(!saving)menu.run();});
        top.addView(b,dp(48),dp(48));
    }
    void portalError(WebView owner,String platform){
        if(owner!=web||isFinishing()||isDestroyed())return;
        dialogBuilder().setTitle(platform+"暂时无法打开").setMessage("检查网络后可以重试，也可以先读本地文章。")
            .setPositiveButton("重试",(d,k)->{if(web==owner)owner.reload();})
            .setNeutralButton("回到收藏",(d,k)->{if(web==owner)home();})
            .setNegativeButton("取消",null).show();
    }
    static boolean backTo(WebView target,java.util.function.Predicate<String> allowed){
        WebBackForwardList list=target.copyBackForwardList();
        int now=list.getCurrentIndex();
        for(int i=now-1;i>=0;i--){
            WebHistoryItem page=list.getItemAtIndex(i);
            if(page!=null&&allowed.test(page.getUrl())&&target.canGoBackOrForward(i-now)){
                target.goBackOrForward(i-now);return true;
            }
        }
        return false;
    }
    void extractionMenu(WebView v){
        if(saving||v!=web)return;
        menu("提取方式",new String[]{"智能提取","按通用规则重新提取","整页正文","滚动加载后提取"},i->{
            if(web!=v||saving)return;
            if(i==3)loadMore(v,0,0);else extractWith(v,i);
        });
    }
    void openXhsFocus(){hub=true;marked=false;pauseSync();reset();xhsFocus=new XhsFocus(this);immersive(getWindow());screen.requestApplyInsets();xhsFocus.open();}
    void openBiliFocus(){hub=true;marked=false;pauseSync();reset();biliFocus=new BiliFocus(this);immersive(getWindow());screen.requestApplyInsets();biliFocus.open();}
    void openXFocus(){hub=true;marked=false;pauseSync();reset();xFocus=new XFocus(this);immersive(getWindow());screen.requestApplyInsets();xFocus.open();}
    void openDyFocus(){hub=true;marked=false;pauseSync();reset();dyFocus=new DyFocus(this);immersive(getWindow());screen.requestApplyInsets();dyFocus.open();}
    void openZhFocus(){hub=true;marked=false;pauseSync();reset();zhFocus=new ZhFocus(this);immersive(getWindow());screen.requestApplyInsets();zhFocus.open();}
    ScrollView hubList;
    int hubScroll;
    TextView hubSync,hubQueue;
    final BrowsePlace shelfPlace=new BrowsePlace(), marksPlace=new BrowsePlace();
    static class BrowsePlace {
        String scope="",id="";
        int index,top;
        static String id(Object item){
            if(item instanceof File)return ((File)item).getName();
            if(item instanceof Clip){
                Clip c=(Clip)item;
                return c.file.getName()+"/"+c.n.optString("id",Integer.toString(c.rawIndex));
            }
            return "";
        }
        void capture(ListView view,String filter){
            if(view.getChildCount()==0||view.getAdapter()==null)return;
            index=view.getFirstVisiblePosition();
            if(index<0||index>=view.getCount())return;
            id=id(view.getItemAtPosition(index));scope=filter;
            top=view.getChildAt(0).getTop()-view.getListPaddingTop();
        }
        void restore(ListView view,String filter){
            if(!filter.equals(scope)||id.isEmpty())return;
            int n=view.getCount(), where=Math.min(index,n-1);
            if(where<0)return;
            if(!id.equals(id(view.getItemAtPosition(where))))
                for(int i=0;i<n;i++)if(id.equals(id(view.getItemAtPosition(i)))){where=i;break;}
            view.setSelectionFromTop(where,top);
        }
    }
    BrowsePlace shownPlace;
    String shownScope="";
    void rememberList(){
        if(hubList!=null)hubScroll=hubList.getScrollY();
        if(listing!=null&&shownPlace!=null)shownPlace.capture(listing,shownScope);
    }
    void reset(){
        rememberList();shownPlace=null;hubList=null;hubSync=hubQueue=null;
        flush();
        if(xhsFocus!=null){xhsFocus.close();xhsFocus=null;}
        if(biliFocus!=null){biliFocus.close();biliFocus=null;}
        if(xFocus!=null){xFocus.close();xFocus=null;}
        if(dyFocus!=null){dyFocus.close();dyFocus=null;}
        if(zhFocus!=null){zhFocus.close();zhFocus=null;}
        if(web!=null){if(web.getParent() instanceof ViewGroup)((ViewGroup)web.getParent()).removeView(web);web.stopLoading();web.destroy();web=null;}
        if(readerListDlg!=null){if(readerListDlg.isShowing())readerListDlg.dismiss();readerListDlg=null;}
        reading=null;screen.removeAllViews();listing=null;zhStatus=null;readerBottom=null;readingFrame=null;sidePanel=null;
        expanded=false;stopVoice();immersive(getWindow());screen.requestApplyInsets();
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences("leaf",0);palette();
        regular=bundled("Regular.ttf",Typeface.SERIF);bold=bundled("Bold.ttf",Typeface.create(Typeface.SERIF,Typeface.BOLD));
        sort=prefs.getInt("sort",0);
        shelf=new File(getFilesDir(),"articles");shelf.mkdirs();ArticleSwap.recover(shelf);
        cookies.setAcceptCookie(true);
        screen=stack(false);screen.setBackgroundColor(PAPER);setContentView(screen);immersive(getWindow());
        screen.setOnApplyWindowInsetsListener((view,insets)->{
            int left=0,top=0,right=0,bottom=0;
            if(android.os.Build.VERSION.SDK_INT>=28&&insets.getDisplayCutout()!=null){
                DisplayCutout cutout=insets.getDisplayCutout();
                left=cutout.getSafeInsetLeft();top=cutout.getSafeInsetTop();
                right=cutout.getSafeInsetRight();bottom=cutout.getSafeInsetBottom();
            }
            if(android.os.Build.VERSION.SDK_INT>=30){
                top=Math.max(top,insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top);
                Insets keyboard=insets.getInsets(WindowInsets.Type.ime());
                bottom=Math.max(bottom,keyboard.bottom);
            }else if(insets.getSystemWindowInsetBottom()>dp(88)){
                bottom=Math.max(bottom,insets.getSystemWindowInsetBottom());
            }
            if(android.os.Build.VERSION.SDK_INT<30)top=Math.max(top,insets.getSystemWindowInsetTop());
            // Keep controls below actual notches without reserving a hidden status bar.
            int safeTop=android.os.Build.VERSION.SDK_INT>=28&&insets.getDisplayCutout()!=null?insets.getDisplayCutout().getSafeInsetTop():0;
            cutoutTopPx=safeTop;
            view.setPadding(left,fullScreenMode()?(inFocusPortal()?safeTop:0):top,right,bottom);
            return insets;
        });
        screen.requestApplyInsets();
        if(!flag("init020","")){
            if(items().length==0)prefs.edit().putBoolean("zhChecked07",true).apply();
            if(items().length==0||new File(shelf,"1").exists())sample();
            prefs.edit().putBoolean("init020",true).apply();
        }
        if(Intent.ACTION_MAIN.equals(getIntent().getAction())){
            mode=prefs.getInt("launchMode",0);
            if(mode<0||mode>=filters.length)mode=0;
            category=field("launch.","cat");tag=field("launch.","tag");
        }
        home();autoBackup();
        if(state!=null){exportId=state.getString("exp","");photo=state.getString("pic","");}
        if(state!=null&&state.getString("id")!=null)open(new File(shelf,state.getString("id")));
        else if(Intent.ACTION_SEND.equals(getIntent().getAction())){
            String text=getIntent().getStringExtra(Intent.EXTRA_TEXT);
            ArrayList<String> urls=urlsIn(text);
            if(!urls.isEmpty()&&urls.stream().allMatch(u->Zhihu.canonical(u)!=null))screen.post(()->startDirect(urls));
            else input(text);
        }
    }
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);state.putString("id",reading);state.putString("exp",exportId);state.putString("pic",photo);}
    @Override protected void onPause(){stopReview();screen.removeCallbacks(clock);flush();super.onPause();}
    @Override protected void onDestroy(){pauseSync();cancel=true;imageWorker.shutdownNow();worker.shutdownNow();reset();super.onDestroy();}
    @Override public void onBackPressed(){
        if(review!=null){stopReview();home();pending();return;}
        if(expanded){expanded=false;readerActions();return;}
        if(saving){cancel=true;note("正在停止保存");return;}
        if(xhsFocus!=null){xhsFocus.handleBack();return;}
        if(biliFocus!=null){biliFocus.handleBack();return;}
        if(xFocus!=null){xFocus.handleBack();return;}
        if(dyFocus!=null){dyFocus.handleBack();return;}
        if(zhFocus!=null){zhFocus.handleBack();return;}
        if(web==null){if(!query.isEmpty()||marked||hub||mode!=0||!category.isEmpty()||!tag.isEmpty()){choose(0);}else super.onBackPressed();}
        else if(reading!=null){WebView saved=web;web.evaluateJavascript("window.closePanel&&window.closePanel()",value->{if(saved==web&&!"true".equals(value))home();});}
        else if(syncOnReturn&&Zhihu.site(web.getUrl()))home();
        else if(web.canGoBack())web.goBack();
        else home();
    }
    Typeface regular,bold;
    int mode=0;
    String category="",tag="";
    boolean marked=false,hub=false;
    int sort=0,offset=0;
    ListView listing;
    int GRAY=0xff969696,LINE,SURFACE;
    boolean dark,expanded;
    int appearance(){return prefs.getInt("appearance",0);}
    boolean wantsDark(){
        switch(appearance()){
            case 1:return false;
            case 2:return true;
            case 3:int hour=Calendar.getInstance().get(Calendar.HOUR_OF_DAY);return hour>=22||hour<7;
            default:return (getResources().getConfiguration().uiMode&48)==32;
        }
    }
    void palette(){
        dark=wantsDark();
        getTheme().setTo(getResources().newTheme());
        setTheme(getResources().getIdentifier(dark?"LeafDark":"LeafTheme","style",getPackageName()));
        getTheme().applyStyle(getResources().getIdentifier(dark?"LeafDark":"LeafTheme","style",getPackageName()),true);
        PAPER=dark?0xff141414:Color.WHITE;INK=dark?0xffd8d8d8:0xff080808;
        GREEN=dark?0xffdddddd:0xff141414;MUTED=dark?0xff999999:0xff797979;
        GRAY=dark?0xff898989:0xff969696;LINE=dark?0xff292929:0xffeeeeee;
        SURFACE=dark?0xff292929:0xfff2f2f2;
    }
    void immersive(Window w){
        if(w==null)return;
        boolean hideStatus=fullScreenMode();
        if(android.os.Build.VERSION.SDK_INT>=28&&w==getWindow()){
            WindowManager.LayoutParams lp=w.getAttributes();
            int mode=android.os.Build.VERSION.SDK_INT>=30?WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS:WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            if(lp.layoutInDisplayCutoutMode!=mode){lp.layoutInDisplayCutoutMode=mode;w.setAttributes(lp);}
        }
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if(android.os.Build.VERSION.SDK_INT>=30){
            w.setDecorFitsSystemWindows(false);
            WindowInsetsController ctl=w.getInsetsController();
            if(ctl!=null){
                ctl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                ctl.hide(WindowInsets.Type.navigationBars());
                if(hideStatus)ctl.hide(WindowInsets.Type.statusBars());
                else ctl.show(WindowInsets.Type.statusBars());
                int light=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ctl.setSystemBarsAppearance(dark?0:light,light);
            }
        }else{
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                |View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                |(hideStatus?View.SYSTEM_UI_FLAG_FULLSCREEN:0)|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                |View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
        }
    }
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)immersive(getWindow());}
    void repaint(){
        if(screen==null||wantsDark()==dark)return;
        palette();screen.setBackgroundColor(PAPER);immersive(getWindow());
        if(web==null){if(listing!=null)offset=listing.getFirstVisiblePosition();home();}
        else if(reading!=null){
            theme(web);if(sidePanel!=null){sidePanel.removeAllViews();tabletList(sidePanel,web);}
        }else{
            for(int i=0;i<2&&i<screen.getChildCount();i++){
                if(!(screen.getChildAt(i) instanceof LinearLayout))continue;
                LinearLayout row=(LinearLayout)screen.getChildAt(i);
                row.setBackgroundColor(i==0?PAPER:SURFACE);
                for(int j=0;j<row.getChildCount();j++){
                    View child=row.getChildAt(j);
                    if(child instanceof TextView)((TextView)child).setTextColor(INK);
                    if(child instanceof ImageView)((ImageView)child).setColorFilter(INK);
                }
            }
        }
    }
    final Runnable clock=new Runnable(){public void run(){repaint();screen.postDelayed(this,30000);}};
    @Override protected void onResume(){super.onResume();screen.removeCallbacks(clock);clock.run();}
    void appearanceMenu(){
        String[] a={"跟随系统","始终浅色","始终深色","定时夜间（22:00 至 07:00）"};
        dialogBuilder().setTitle("颜色主题").setSingleChoiceItems(a,appearance(),(dlg,k)->{
            dlg.dismiss();prefs.edit().putInt("appearance",k).apply();repaint();
        }).show();
    }
    View rule(){
        View line=new View(this);line.setBackgroundColor(LINE);line.setMinimumHeight(1);return line;
    }
    ImageView icon(String name,String desc,int size,int tint,Runnable click){
        ImageView im=new ImageView(this);im.setImageResource(getResources().getIdentifier("ic_"+name,"drawable",getPackageName()));
        im.setScaleType(ImageView.ScaleType.FIT_CENTER);im.setColorFilter(tint);im.setContentDescription(desc);
        im.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));
        if(click!=null){
            im.setOnClickListener(x->click.run());
            im.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x19000000),null,shape(Color.WHITE,40)));
        }
        return im;
    }
    ImageView button(String icon,String desc,Runnable fn){
        ImageView v=icon(icon,desc,44,INK,fn);pad(v,11,11);return v;
    }
    void barItem(LinearLayout row,String key,String name,boolean active,Runnable fn){
        barItem(row,key,name,active,active?INK:(dark?0xff888888:0xff8a8a8a),fn);
    }
    void barItem(LinearLayout row,String key,String name,boolean active,int ink,Runnable fn){
        LinearLayout cell=stack(false);cell.setGravity(Gravity.CENTER);cell.setOnClickListener(v->fn.run());
        pressable(cell,14);
        int px=dp(reading==null?14:4);
        LinearLayout pill=stack(false);pill.setGravity(Gravity.CENTER);pill.setPadding(px,dp(4),px,dp(4));
        if(active&&reading==null)pill.setBackground(shape(SURFACE,16));
        LinearLayout.LayoutParams iconParams=new LinearLayout.LayoutParams(dp(reading==null?19:21),dp(reading==null?19:21));
        iconParams.gravity=Gravity.CENTER_HORIZONTAL;
        pill.addView(icon(key,name,reading==null?19:21,ink,null),iconParams);
        TextView l=label(name,reading==null?12:8,ink,active&&reading==null);l.setGravity(Gravity.CENTER);l.setSingleLine();l.setEllipsize(TextUtils.TruncateAt.END);l.setPadding(0,dp(2),0,0);pill.addView(l);
        cell.addView(pill);
        row.addView(cell,new LinearLayout.LayoutParams(0,MATCH,1));
    }
    void overlay(FrameLayout parent,View child,int w,int h,int gravity,int x,int y){
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(dp(w),dp(h),gravity);
        if((gravity&Gravity.HORIZONTAL_GRAVITY_MASK)==Gravity.RIGHT)p.rightMargin=dp(x);else p.leftMargin=dp(x);
        if((gravity&Gravity.VERTICAL_GRAVITY_MASK)==Gravity.BOTTOM)p.bottomMargin=dp(y);else p.topMargin=dp(y);
        parent.addView(child,p);
    }
    AlertDialog.Builder dialogBuilder(){
        return new AlertDialog.Builder(this,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert){
            @Override public AlertDialog create(){
                AlertDialog d=super.create();Window w=d.getWindow();
                w.getDecorView().post(()->{if(d.isShowing())immersive(w);});
                return d;
            }
        };
    }
    void menu(String title,String[] entries,java.util.function.IntConsumer fn){
        dialogBuilder().setTitle(title).setItems(entries,(x,k)->fn.accept(k)).show();
    }
    void edit(String caption,String value,String hint,boolean single,java.util.function.Consumer<String> fn){
        EditText e=new EditText(this);e.setSingleLine(single);e.setHint(hint);e.setText(value);e.setSelection(value.length());e.setTypeface(regular);e.setTextSize(16);
        LinearLayout box=stack(false);pad(box,18,8);box.addView(e);
        AlertDialog dlg=dialogBuilder().setTitle(caption).setView(box).setPositiveButton("确定",(a,k)->fn.accept(e.getText().toString().trim())).setNegativeButton("取消",null).create();
        dlg.getWindow().setSoftInputMode(5);dlg.show();e.requestFocus();
        if(single)e.setOnEditorActionListener((v,k,ev)->{dlg.getButton(-1).performClick();return true;});
    }
    String field(String key,String id){
        if(ShelfIndex.HEAVY.contains(key))return ShelfIndex.readState(shelf,key,id,prefs.getString(key+id,""));
        return prefs.getString(key+id,"");
    }
    boolean putHeavy(String key,String id,String value){
        if(!ShelfIndex.writeState(shelf,key,id,value))return false;
        if(prefs.contains(key+id))prefs.edit().remove(key+id).apply();
        return true;
    }
    boolean flag(String key,String id){return prefs.getBoolean(key+id,false);}
    void flip(String key,String id){
        prefs.edit().putBoolean(key+id,!flag(key,id)).apply();refresh();
    }
    void refresh(){if(reading==null)home();else if(readerBottom!=null)readerActions();}
    String title(JSONObject m,String id){
        String t=field("name",id);return t.isEmpty()?m.optString("title"):t;
    }
    String preview(File d,JSONObject m){
        String s=field("summary",d.getName());if(!s.isEmpty())return s;
        s=m.optString("preview");if(!s.isEmpty())return s;
        try{return Html.fromHtml(read(new File(d,"body")).replaceAll("(?i)<img[^>]*>",""),0).toString().trim().replaceAll("\\s+"," ");}catch(Exception e){return "";}
    }
    String[] filters={"全部","待读","已读","收藏","最近阅读","问题文章","未整理收藏","未收藏","包含标注"};
    String[] sorts={"按收藏／导入时间","按阅读时间","按文章标题","按文章字数"};
    File[] items(){File[] ds=shelf.listFiles(f->f.getName().matches("[0-9]+"));return ds==null?new File[0]:ds;}
    void choose(int i){mode=i;offset=0;tag="";category="";query="";marked=false;hub=false;home();}
    void chooseCategory(String name){mode=0;marked=false;hub=false;offset=0;query="";tag="";category=name;home();}
    void chooseTag(String name){mode=0;marked=false;hub=false;offset=0;query="";category="";tag=name;home();}
    boolean matchesMode(int m,String id,JSONObject meta,String marks){
        switch(m){
            case 1:return !flag("done",id);
            case 2:return flag("done",id);
            case 3:return flag("star",id);
            case 4:return prefs.contains("seen"+id);
            case 5:return meta!=null&&(meta.optInt("missing")>0||meta.optBoolean(ManduMarks.EXCERPTS)||meta.optBoolean("syncVariant"));
            case 6:return flag("star",id)&&field("cat",id).trim().isEmpty();
            case 7:return !flag("star",id);
            case 8:return ListPicker.hasActiveMarks(marks);
            default:return true;
        }
    }
    void types(String k){
        Set<String> values=new TreeSet<>(ListPicker.customValues(prefs,k.equals("tag")?ListPicker.PREF_CUSTOM_TAGS:ListPicker.PREF_CUSTOM_CATS));
        for(File d:items())for(String s:field(k,d.getName()).split("[，,]"))if(!s.trim().isEmpty())values.add(s.trim());
        ArrayList<String> list=new ArrayList<>(values);list.add(0,k.equals("tag")?"无标签":"未分类");
        menu(k.equals("tag")?"标签":"分类",list.toArray(new String[0]),i->{
            if(k.equals("tag"))chooseTag(list.get(i));else chooseCategory(list.get(i));
        });
    }
    boolean contains(String key,String id,String value){
        if(value.isEmpty())return true;
        String text=field(key,id);if(text.isEmpty())return value.equals("未分类")||value.equals("无标签");
        for(String x:text.split("[，,]"))if(x.trim().equals(value))return true;return false;
    }
    void drawer(){
        Dialog dlg=new Dialog(this,dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout col=stack(false);col.setBackgroundColor(PAPER);
        TextView name=label("拾页",22,INK,true);pad(name,22,23);col.addView(name);col.addView(rule(),MATCH,1);
        String[] entries={"文章","选择列表","默认打开","标注","知乎离线同步","待读链接","批量整理","回收站","列表设置","颜色主题 · 夜间模式","网站与登录","备份与导出","局域网同步","阅读示例"};
        String[] keys={"inbox","switch","grid","list","bookmark","time","check","trash","tune","moon","globe","archive","offline","file"};
        for(int i=0;i<entries.length;i++){
            int idx=i;if(i==4||i==8)col.addView(rule(),MATCH,1);
            LinearLayout r=stack(true);pad(r,22,0);
            r.addView(icon(keys[i],entries[i],20,INK,null));TextView t=label(entries[i],15,INK,false);pad(t,18,0);r.addView(t);
            boolean current=i==0&&!hub&&!marked||i==3&&marked;
            if(current){
                LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(MATCH,dp(48));
                rp.setMargins(dp(10),0,dp(10),0);r.setLayoutParams(rp);r.setPadding(dp(12),0,dp(12),0);
                r.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(dark?0x22ffffff:0x14000000),shape(SURFACE,12),shape(Color.WHITE,12)));
            }else pressable(r,0);
            r.setOnClickListener(v->{dlg.dismiss();
                if(idx==0)choose(0);else if(idx==1)ListPicker.show(this);else if(idx==2)launchOptions();else if(idx==3){hub=false;marked=true;offset=0;home();}
                else if(idx==4)zhMenu();else if(idx==5)pending();else if(idx==6)batch();else if(idx==7)trashMenu();
                else if(idx==8)listOptions();else if(idx==9)appearanceMenu();else if(idx==10)settings();else if(idx==11)storageMenu();
                else if(idx==12)lanMenu();else sample();
            });col.addView(r,MATCH,dp(48));
        }
        ScrollView sc=new ScrollView(this);sc.addView(col);dlg.setContentView(sc);
        Window w=dlg.getWindow();w.setGravity(Gravity.LEFT);w.setBackgroundDrawable(shape(Color.TRANSPARENT,0));w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);w.setDimAmount(.32f);
        dlg.setCanceledOnTouchOutside(true);dlg.show();immersive(w);w.setLayout(Math.min(dp(290),(int)(getResources().getDisplayMetrics().widthPixels*.8)),MATCH);
    }
    String scopeName(int index,String catName,String tagName){
        if(!catName.isEmpty())return "分类 · "+catName;
        if(!tagName.isEmpty())return "标签 · "+tagName;
        return index>0&&index<filters.length?filters[index]:"全部文章";
    }
    void launchOptions(){
        String saved=scopeName(prefs.getInt("launchMode",0),field("launch.","cat"),field("launch.","tag"));
        String current=scopeName(mode,category,tag);
        dialogBuilder().setTitle("默认打开 · "+saved)
            .setMessage("当前列表为「"+current+"」。设为启动页后，下次打开拾页时直接进入。搜索词不会保存。")
            .setPositiveButton("设为当前列表",(d,k)->saveLaunch(mode,category,tag))
            .setNeutralButton("恢复全部",(d,k)->saveLaunch(0,"",""))
            .setNegativeButton("选择列表",(d,k)->ListPicker.show(this)).show();
    }
    void saveLaunch(int index,String catName,String tagName){
        prefs.edit().putInt("launchMode",index).putString("launch.cat",catName).putString("launch.tag",tagName).apply();
        note("启动时打开"+scopeName(index,catName,tagName));
    }
    void listOptions(){
        String[] opts={"紧凑列表","显示来源和字数","显示阅读进度","使用系统字体"};
        String[] keys={"compact","details","progress","system"};
        boolean[] vals=new boolean[4];for(int i=0;i<4;i++)vals[i]=flag(keys[i],"");
        dialogBuilder().setTitle("列表设置").setMultiChoiceItems(opts,vals,(a,i,b)->prefs.edit().putBoolean(keys[i],b).apply())
            .setPositiveButton("完成",null).setOnDismissListener(d->home()).show();
    }
    PendingImport pendingJob;
    boolean checkQueuedZh;
    void schedulePending(){
        screen.removeCallbacks(drainLinks);
        screen.postDelayed(drainLinks,350);
    }
    final Runnable drainLinks=()->drainPending();
    void drainPending(){
        if(!active||isDestroyed()||isFinishing()||pendingJob!=null||sync!=null||saving||review!=null||web!=null&&reading==null)return;
        if(busy||importing){schedulePending();return;}
        ArrayList<String> queued=links();
        if(queued.isEmpty())return;
        if(checkQueuedZh){
            checkQueuedZh=false;
            ArrayList<String> zh=new ArrayList<>();
            if(queued.removeIf(u->{
                String link=Zhihu.canonical(u);
                if(link==null)return false;
                String key=Zhihu.identity(link);
                if(flag("zhSeen",key))return true;
                if(!flag("zhFailed",key))zh.add(link);
                return false;
            }))storeLinks(queued);
            if(!zh.isEmpty()){
                LinkedHashMap<String,String> batch=syncQueue();
                for(String link:zh)batch.putIfAbsent(link,"");
                saveSyncQueue(batch);prefs.edit().putBoolean("zhResume",true).apply();
                startSync(false,Zhihu.DIRECT);return;
            }
        }
        ArrayList<String> todo=new ArrayList<>();
        for(String u:queued){
            String st=checkStatus(u);
            if(Zhihu.canonical(u)==null&&!st.startsWith("待处理 · ")&&!PendingImport.isPermanentFailure(st))todo.add(u);
        }
        if(!todo.isEmpty()){pendingJob=new PendingImport(this,todo);pendingJob.start();}
    }
    String replaceId="";
    void home(){
        replaceId="";
        if(marked)hub=false;
        schedulePending();
        stopReview();reset();reading=null;
        if(syncOnReturn&&active){syncOnReturn=false;screen.post(()->startSync(false,flag("zhResume","")?Zhihu.DIRECT:Zhihu.ROOT));}
        FrameLayout head=new FrameLayout(this);LinearLayout top=stack(true);
        top.addView(button("menu","菜单",this::drawer));stretch(top,new View(this));
        if(hub){
            top.addView(action("管理",()->FocusHub.edit(this)));
        }else{
            top.addView(button("search","搜索",this::search));
            top.addView(button("offline","离线状态",this::offlineInfo));
        }
        head.addView(top,MATCH,MATCH);
        String heading=hub?"收藏":!query.isEmpty()?"搜索结果":!tag.isEmpty()?"# "+tag:!category.isEmpty()?category:
            marked?"标注":mode==0?"":filters[mode];
        final TextView headingView=!heading.isEmpty()?label(heading,17,INK,true):null;
        if(headingView!=null){
            headingView.setGravity(Gravity.CENTER);headingView.setSingleLine();headingView.setEllipsize(TextUtils.TruncateAt.END);
            headingView.setOnClickListener(v->{if(listing!=null)listing.setSelection(0);});
            FrameLayout.LayoutParams nameParams=new FrameLayout.LayoutParams(MATCH,MATCH);
            nameParams.setMargins(dp(90),0,dp(90),0);head.addView(headingView,nameParams);
        }
        screen.addView(head,MATCH,dp(44));head.setBackgroundColor(PAPER);
        if(!hub){
            LinearLayout filter=stack(true);pad(filter,11,0);
            boolean scoped=mode!=0||!tag.isEmpty()||!category.isEmpty();
            String resetLabel=!query.isEmpty()?(scoped?"×  "+query+"（仅当前筛选 · 点此搜全部）":"×  "+query):scoped?"×  清除筛选":"";
            TextView reset=label(resetLabel,13,MUTED,false);
            reset.setSingleLine();reset.setEllipsize(TextUtils.TruncateAt.END);
            reset.setOnClickListener(v->{if(!query.isEmpty()&&scoped){mode=0;tag="";category="";offset=0;home();}else choose(0);});
            stretch(filter,reset);
            zhStatus=label("",12,MUTED,false);zhStatus.setSingleLine();zhStatus.setEllipsize(TextUtils.TruncateAt.END);
            zhStatus.setMaxWidth(dp(166));zhStatus.setOnClickListener(z->{if(pendingJob!=null)pending();else if(sync!=null||!stateLabel.isEmpty())zhMenu();else allZh();});syncState(stateLabel);
            filter.addView(zhStatus);
            if(marked){
                if(markFilter!=0)filter.addView(label(markFilters[markFilter],13,MUTED,false));
                filter.addView(button("add","导入慢读标注",()->filePicker(MANDU_MARKS,"","*/*")),dp(38),dp(37));
                ImageView funnel=button("filter","筛选标注",this::filterMarks);filter.addView(funnel,dp(40),dp(38));
                filter.setOnClickListener(v->filterMarks());
            }else{
            TextView order=label(sorts[sort],14,INK,true);pad(order,5,0);filter.addView(order);
            filter.addView(icon("order","排序",18,INK,null));filter.setOnClickListener(v->menu("排序方式",new String[]{sorts[0],sorts[1],sorts[2],sorts[3],flag("asc","")?"切换为降序":"切换为升序"},i->{
                if(i==4)prefs.edit().putBoolean("asc",!flag("asc","")).apply();else{sort=i;prefs.edit().putInt("sort",i).apply();}offset=0;home();
            }));
            }
            screen.addView(filter,MATCH,dp(37));
        }
        screen.addView(rule(),MATCH,1);
        FrameLayout body=new FrameLayout(this);stretch(screen,body);
        FrameLayout.LayoutParams sp=new FrameLayout.LayoutParams(MATCH,MATCH);sp.bottomMargin=dp(60);
        ListView sc=null;
        if(hub){
            ScrollView scroll=hubList=FocusHub.build(this);
            body.addView(scroll,sp);
            int y=hubScroll;
            scroll.post(()->{if(hubList==scroll)scroll.scrollTo(0,y);});
        }else{
            shownPlace=marked?marksPlace:shelfPlace;
            shownScope=new JSONArray(Arrays.asList(mode,category,tag,query,marked?markFilter:sort,flag("asc",""))).toString();
            sc=new ListView(this);listing=sc;sc.setDivider(null);sc.setCacheColorHint(Color.TRANSPARENT);
            sc.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            sc.setVerticalScrollBarEnabled(false);
            if(android.os.Build.VERSION.SDK_INT>=29)sc.setEdgeEffectColor(dark?0xff555555:0xffbbbbbb);
            body.addView(sc,sp);
        }
        LinearLayout foot=stack(true);foot.setBackgroundColor(PAPER);foot.setElevation(dp(2));
        ImageView sw=button("switch","切换列表",()->ListPicker.show(this));pad(sw,14,14);foot.addView(sw,dp(52),dp(52));
        barItem(foot,"inbox","文章",!hub&&!marked,()->{
            if(hub||marked){hub=false;marked=false;offset=0;home();}
            else if(mode!=0||!category.isEmpty()||!tag.isEmpty()||!query.isEmpty())choose(0);
            else if(listing!=null)listing.setSelection(0);
        });
        barItem(foot,"list","标注",marked,()->{if(marked&&listing!=null){listing.smoothScrollToPosition(0);return;}hub=false;marked=true;offset=0;home();});
        body.addView(foot,new FrameLayout.LayoutParams(MATCH,dp(60),Gravity.BOTTOM));
        ImageView add=button("add","添加文章",this::addSheet);add.setOnLongClickListener(x->{input("");return true;});pad(add,14,14);
        foot.addView(add,dp(52),dp(52));
        if(hub)return;
        if(marked){markFeed(sc);return;}
        final ListView listRef=sc;
        final int filterMode=mode;
        final String filterCategory=category, filterTag=tag;
        final boolean ascending=flag("asc","");
        final int orderMode=sort;final String activeQuery=query;final List<String> qTerms=Search.terms(activeQuery);
        worker.execute(()->{
            Map<File,JSONObject> metas=new HashMap<>();
            List<File> dirs=filteredShelf(metas,true,filterMode,filterCategory,filterTag,activeQuery,orderMode,ascending);
            runOnUiThread(()->{
                if(listing!=listRef||web!=null||isDestroyed())return;
                if(headingView!=null&&!qTerms.isEmpty())headingView.setText("搜索结果 · "+dirs.size());
                LinearLayout list=stack(false);
                if(dirs.isEmpty()){
                    TextView glyph=label("拾",44,GRAY,true);
                    glyph.setGravity(Gravity.CENTER);glyph.setPadding(0,dp(96),0,dp(10));list.addView(glyph);
                    TextView empty=label(marked?"暂无标注":mode!=0||!query.isEmpty()||!category.isEmpty()||!tag.isEmpty()?"没有匹配的文章":"暂无文章",16,INK,true);
                    empty.setGravity(Gravity.CENTER);empty.setPadding(0,0,0,dp(6));list.addView(empty);
                    TextView hint=label(marked?"在正文中选中文字即可高亮、划线或写笔记"
                        :mode!=0||!query.isEmpty()||!category.isEmpty()||!tag.isEmpty()?"换个关键词，或清除当前筛选再看看"
                        :"点右下角加号添加文章，或从其他应用分享链接到拾页",13,MUTED,false);
                    hint.setGravity(Gravity.CENTER);hint.setPadding(dp(36),0,dp(36),dp(8));list.addView(hint);
                    if(!marked&&mode==0&&query.isEmpty()&&category.isEmpty()&&tag.isEmpty())list.addView(action("阅读示例文章",this::sample));
                }
                listRef.setAdapter(new BaseAdapter(){
                    public int getCount(){return Math.max(1,dirs.size());}
                    public Object getItem(int pos){return dirs.isEmpty()?null:dirs.get(pos);}
                    public long getItemId(int pos){return pos;}
                    public View getView(int pos,View old,ViewGroup par){
                        if(dirs.isEmpty())return list;
                        LinearLayout row=old instanceof LinearLayout?(LinearLayout)old:stack(false);
                        row.removeAllViews();File f=dirs.get(pos);addRow(row,f,metas.get(f));return row;
                    }
                });
                shelfPlace.restore(listRef,shownScope);
            });
        });
    }
    List<File> filteredShelf(Map<File,JSONObject> metas,boolean withSnippets,int filterMode,String filterCategory,String filterTag,String activeQuery,int orderMode,boolean ascending){
        List<File> dirs=new ArrayList<>();
        List<String> qTerms=Search.terms(activeQuery);
        File[] all=items();Set<String> hit=Search.find(this,all,activeQuery);
        for(File d:all)try{
            String id=d.getName();ShelfIndex.MetaCache.Entry cached=metaCache.get(d);JSONObject m=cached.meta();
            if(!contains("cat",id,filterCategory)||!contains("tag",id,filterTag))continue;
            String marks=(filterMode==8||!qTerms.isEmpty())?field("marks",id):"";
            if(!matchesMode(filterMode,id,m,marks))continue;
            if(!qTerms.isEmpty()&&!hit.contains(id)&&!Search.matchesAll(title(m,id)+" "+m.optString("source")+" "+field("summary",id)+" "+field("cat",id)+" "+field("tag",id)+" "+markText(marks),qTerms))continue;
            if(withSnippets){
                String snip;
                if(!qTerms.isEmpty()){
                    String sourceText=hit.contains(id)?read(new File(d,"body")):field("summary",id)+" "+markText(marks)+" "+cached.preview;
                    snip=Search.snippet(sourceText,activeQuery,120);
                    if(snip.isEmpty())snip=field("summary",id).isEmpty()?cached.preview:field("summary",id);
                }else snip=field("summary",id).isEmpty()?cached.preview:field("summary",id);
                m.put("snippet",snip);
            }
            dirs.add(d);metas.put(d,m);
        }catch(Exception ignored){}
        dirs.sort((x,y)->{
            String a=x.getName(),b=y.getName();JSONObject l=metas.get(x),r=metas.get(y);
            int result=filterMode==4||orderMode==1?Long.compare(prefs.getLong("seen"+b,0),prefs.getLong("seen"+a,0)):orderMode==2?title(l,a).compareToIgnoreCase(title(r,b)):orderMode==3?Integer.compare(r.optInt("length"),l.optInt("length")):Long.compare(articleTime(y,r),articleTime(x,l));
            return ascending?-result:result;
        });
        return dirs;
    }
    String markText(String raw){
        if(raw.isEmpty())return "";
        StringBuilder b=new StringBuilder();
        try{JSONArray a=new JSONArray(raw);for(int i=0;i<a.length();i++){JSONObject n=a.getJSONObject(i);if(n.optBoolean("deleted"))continue;b.append(n.optString("text")).append(' ').append(n.optString("memo")).append(' ');}}catch(Exception ignored){}
        return b.toString();
    }
    CharSequence highlightTerms(String text,List<String> terms){
        if(terms.isEmpty()||text==null||text.isEmpty())return text;
        SpannableString span=new SpannableString(text);
        String low=text.toLowerCase(Locale.ROOT);
        int bg=dark?0xff5c4b14:0xffffe885;
        for(String t:terms){
            if(t.isEmpty())continue;
            for(int at=low.indexOf(t);at>=0;at=low.indexOf(t,at+t.length()))
                span.setSpan(new android.text.style.BackgroundColorSpan(bg),at,at+t.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return span;
    }
    static String formatArticleTime(long date,String format){
        SimpleDateFormat formatter=new SimpleDateFormat(format,Locale.CHINA);
        formatter.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        return formatter.format(new Date(date));
    }
    long articleTime(File dir,JSONObject data){
        long date=prefs.getLong("collectAt"+dir.getName(),0);
        if(date>0)return date;
        long imported=data.optLong("importedAt",0);
        if(imported>0)return imported;
        return dir.getName().equals("1")?dir.lastModified():Long.parseLong(dir.getName());
    }
    void addRow(LinearLayout list,File d,JSONObject m){
        String id=d.getName();
        LinearLayout row=stack(false);row.setPadding(dp(16),dp(9),dp(16),dp(11));
        pressable(row,0);
        long collected=prefs.getLong("collectAt"+id,0);
        boolean approx=collected>0&&flag("collectApprox",id);
        boolean dayOnly=collected>0&&!approx&&flag("collectDay",id);
        long shownTime=approx?(m.optLong("importedAt",0)>0?m.optLong("importedAt",0):(id.equals("1")?d.lastModified():Long.parseLong(id))):articleTime(d,m);
        String when=formatArticleTime(shownTime,dayOnly?"MM-dd":"MM-dd HH:mm");
        if(Zhihu.canonical(m.optString("url"))!=null)when=(collected>0&&!approx?"收藏 ":"导入 ")+when;
        LinearLayout meta=stack(true);
        String extra=flag("star",id)?"★  ":"";
        if(m.optBoolean(ManduMarks.EXCERPTS))extra+="仅批注  ";
        if(m.optBoolean("syncVariant")){
            long syncAt=m.optLong("syncAt",0);
            extra+=(syncAt>0?"同步版本 "+formatArticleTime(syncAt,"MM-dd HH:mm"):"同步版本")+"  ";
        }
        if(!field("cat",id).isEmpty())extra+=field("cat",id)+"  ";
        if(!field("tag",id).isEmpty())extra+="#"+field("tag",id)+"  ";
        if(m.optInt("missing")>0)extra+="缺图 "+m.optInt("missing");
        if(flag("progress",""))extra+="  "+prefs.getInt("pct"+id,0)+"%";
        TextView tags=label(extra,12,MUTED,false);tags.setSingleLine();tags.setEllipsize(TextUtils.TruncateAt.END);stretch(meta,tags);
        if(!flag("done",id)){
            final float pct=Math.max(0,Math.min(100,prefs.getInt("pct"+id,0)));
            View dot=new View(this){
                final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(Canvas c){
                    float w=getWidth(),h=getHeight(),in=dp(1)+.5f;
                    paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setColor(dark?0xff3a3a3a:0xffe2e2e2);
                    c.drawArc(in,in,w-in,h-in,0,360,false,paint);
                    if(pct>0){
                        paint.setColor(INK);
                        c.drawArc(in,in,w-in,h-in,-90,pct*3.6f,false,paint);
                    }
                }
            };
            dot.setContentDescription("已读 "+(int)pct+"%");
            LinearLayout.LayoutParams dotParams=new LinearLayout.LayoutParams(dp(14),dp(14));
            dotParams.gravity=Gravity.CENTER_VERTICAL;meta.addView(dot,dotParams);
        }
        meta.addView(label(" "+when,14,GRAY,false));row.addView(meta);
        List<String> qTerms=Search.terms(query);
        boolean done=flag("done",id);
        TextView t=label(title(m,id),16,done?MUTED:INK,true);t.setMaxLines(3);t.setEllipsize(TextUtils.TruncateAt.END);
        t.setLineSpacing(0,1.25f);t.setPadding(0,dp(3),0,0);
        if(!qTerms.isEmpty())t.setText(highlightTerms(title(m,id),qTerms));
        row.addView(t);
        String snippet=m.optString("snippet",m.optString("preview"));
        if(!snippet.isEmpty()&&(!flag("compact","")||marked)){
            TextView p=label(snippet,14,done?GRAY:(dark?0xffbbbbbb:0xff3d3d3d),false);p.setMaxLines(marked?4:2);p.setEllipsize(TextUtils.TruncateAt.END);
            p.setLineSpacing(0,1.45f);
            if(!qTerms.isEmpty())p.setText(highlightTerms(snippet,qTerms));
            p.setPadding(0,dp(5),0,0);row.addView(p);
        }
        if(flag("details",""))row.addView(label(m.optString("source")+"  ·  "+m.optInt("length")+" 字",12,MUTED,false));
        row.setOnClickListener(v->{offset=listing.getFirstVisiblePosition();open(d);});
        row.setOnLongClickListener(v->{offset=listing.getFirstVisiblePosition();options(d,m);return true;});
        list.addView(row);list.addView(rule(),MATCH,1);
    }
    void offlineInfo(){
        worker.execute(()->{
            int ok=0,missing=0,excerpts=0,conflicts=0;
            for(File d:items())try{
                JSONObject m=metaCache.get(d).meta();
                if(m.optInt("missing")>0)missing++;else ok++;
                if(m.optBoolean(ManduMarks.EXCERPTS))excerpts++;
                if(m.optBoolean("syncVariant"))conflicts++;
            }catch(Exception ignored){}
            final int total=ok+missing,miss=missing,ex=excerpts,conf=conflicts,issues=miss+ex+conf;
            runOnUiThread(()->{
                if(isDestroyed())return;
                StringBuilder msg=new StringBuilder("已保存 "+total+" 篇文章，"+miss+" 篇有图片缺失");
                if(ex>0)msg.append("，").append(ex).append(" 篇仅批注占位");
                if(conf>0)msg.append("，").append(conf).append(" 篇同步冲突副本");
                msg.append("。\n\n网页登录信息保存在此设备。");
                AlertDialog.Builder b=dialogBuilder().setTitle("本地离线状态").setMessage(msg.toString())
                    .setNeutralButton("局域网同步",(d,k)->lanMenu()).setPositiveButton("完成",null);
                if(miss>0)b.setNegativeButton("一键补图（"+miss+" 篇）",(d,k)->retryAllMissingImages());
                else if(issues>0)b.setNegativeButton("查看问题文章",(d,k)->choose(5));
                b.show();
            });
        });
    }
    void search(){edit("全文搜索",query,"标题、正文、标签、摘要或标注",true,s->{offset=0;query=s;home();});}
    void changeTitle(File d,JSONObject m){
        String id=d.getName();
        edit("修改标题",title(m,id),"填写标题",true,s->{
            if(s.isEmpty())return;prefs.edit().putString("name"+id,s).apply();
            if(reading!=null)web.evaluateJavascript("document.getElementById('headline').textContent="+JSONObject.quote(s),null);
            else home();
        });
    }
    void options(File d,JSONObject m){
        String id=d.getName(),url=m.optString("url");
        ArrayList<String> actionList=new ArrayList<>(Arrays.asList(flag("star",id)?"取消收藏":"收藏",flag("done",id)?"标为待读":"标为已读","分类","标签","撰写摘要","修改标题","原网页","复制链接","分享文章","阅读设置","移入回收站","导出文章和标注","重试缺失图片","恢复编辑前原文"));
        final int repickIdx=!url.isEmpty()?actionList.size():-1;
        if(repickIdx>=0)actionList.add("打开原网页重新选区替换");
        final int zhRepairIdx=Zhihu.repairable(url)?actionList.size():-1;
        if(zhRepairIdx>=0)actionList.add("重新提取知乎正文");
        final int keepVariantIdx=m.optBoolean("syncVariant")?actionList.size():-1;
        if(keepVariantIdx>=0)actionList.add("确认保留此版（取消同步标记）");
        menu(title(m,id),actionList.toArray(new String[0]),w->{
            if(w==repickIdx){replaceId=id;browse(url);note("选区或点保存将原位替换正文，保留原标注与标签");return;}
            if(w==zhRepairIdx){repairZh(d,true);return;}
            if(w==keepVariantIdx){
                try{
                    JSONObject latest=new JSONObject(read(new File(d,"meta")));
                    latest.remove("syncVariant");latest.remove("syncAt");
                    atomic(d,"meta",latest.toString());metaCache.invalidate(id);
                    note("已保留当前版本");refresh();
                }catch(Exception ex){note("更新失败");}
                return;
            }
            if(w==0)flip("star",id);
            if(w==1)flip("done",id);
            if(w>=2&&w<=4){
                String key=w==2?"cat":w==3?"tag":"summary";
                edit(w==2?"分类":w==3?"标签":"撰写摘要",field(key,id),w==4?"输入摘要":"多个名称用逗号分隔",w!=4,s->{prefs.edit().putString(key+id,s).apply();refresh();});
            }
            if(w==5)changeTitle(d,m);
            if(w>=6&&w<=8){
                if(url.isEmpty()){note("本地示例没有原文链接");return;}
                if(w==6)browse(url);
                if(w==7){((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("原文",url));note("已复制链接");}
                if(w==8)startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,title(m,id)+"\n"+url),"分享文章"));
            }
            if(w==9)typography();
            if(w==10)dialogBuilder().setMessage("移入回收站？可在侧栏恢复。").setNegativeButton("取消",null).setPositiveButton("移入",(x,y)->{reset();trash(d);home();}).show();
            if(w==11)exportMenu(d,m);
            if(w==12)retryImages(d,m);
            if(w==13){
                File original=new File(d,"original");
                if(!original.exists()){note("没有本地编辑记录");return;}
                dialogBuilder().setMessage("恢复至首次编辑前的正文？后续修改会被替换。").setPositiveButton("恢复",(a,k)->{
                    restoreOriginal(d);
                }).setNegativeButton("取消",null).show();
            }
        });
    }
    void sample(){
        try{
            File d=new File(shelf,"1");
            if(flag("init020","")&&new File(d,"body").isFile()){open(d);return;}
            if(new File(shelf,"trash-1").isDirectory()){note("示例在回收站，可从侧栏恢复");return;}
            d.mkdirs();
            String html=asset("sample.html");
            write(new File(d,"body"),html);
            write(new File(d,"meta"),new JSONObject().put("title","初次见面，请多关照").put("source","拾页").put("date","使用指南").put("length",Html.fromHtml(html,0).length()).toString());
            if(flag("init020",""))open(d);
        }catch(Exception ex){note("示例打开失败");}
    }
    Zhihu sync;
    boolean syncOnReturn;
    volatile boolean active;
    final ExecutorService imageWorker=Executors.newFixedThreadPool(5);
    final Set<String> inFlight=Collections.synchronizedSet(new HashSet<>());
    boolean importing;
    int pendingZhCount=-1;
    int pendingZh(){
        if(pendingZhCount<0){
            pendingZhCount=0;for(String s:links())if(Zhihu.canonical(s)!=null)pendingZhCount++;
        }
        return pendingZhCount;
    }
    void startDirect(Collection<String> source){
        if(saving){note("正在保存，请稍后重试");return;}
        startDirect(new ZhLinks.Batch(source,key->flag("zhSeen",key)));
    }
    void startDirect(ZhLinks.Batch batch){
        if(saving){note("正在保存，请稍后重试");return;}
        LinkedHashMap<String,String> selected=batch.selected;
        Set<String> duplicates=batch.duplicates;
        if(!duplicates.isEmpty()){
            ArrayList<String> pending=links();
            if(pending.removeIf(link->{
                String url=Zhihu.canonical(link);
                return url!=null&&duplicates.contains(Zhihu.identity(url));
            }))storeLinks(pending);
            if(selected.isEmpty()&&syncQueue().isEmpty()){note("已全部导入，共 "+duplicates.size()+" 条");return;}
        }
        if(selected.isEmpty()&&syncQueue().isEmpty()){note("没有需要导入的知乎链接");return;}
        pauseSync();stopReview();syncOnReturn=false;
        selected.putAll(syncQueue());saveSyncQueue(selected);
        prefs.edit().putBoolean("zhResume",true).apply();
        if(web!=null||marked||hub||!query.isEmpty())choose(0);
        startSync(true,Zhihu.DIRECT);
    }
    void allZh(){
        if(sync!=null){zhMenu();return;}
        if(pendingZh()>0||!syncQueue().isEmpty())startDirect(links());
        else startSync(true,Zhihu.ROOT);
    }
    void routeLinks(List<String> urls){
        routeLinks(new ZhLinks.Batch(urls,key->flag("zhSeen",key)));
    }
    void routeLinks(ZhLinks.Batch batch){
        if(!batch.other.isEmpty())enqueue(batch.other);
        if(!batch.selected.isEmpty()||!batch.duplicates.isEmpty())startDirect(batch);
    }
    ArrayList<String> urlsIn(String text){
        ArrayList<String> rows=new ArrayList<>();Matcher m=LINK.matcher(ZhLinks.separate(text==null?"":text));
        while(m.find()&&rows.size()<10000)rows.add(normalize(m.group()));
        return rows;
    }
    void openOrImport(String url){
        if(Zhihu.canonical(url)!=null)startDirect(Collections.singletonList(url));
        else if(Zhihu.site(url)&&Uri.parse(url).getPath().matches("/collections(/mine)?/?")){
            pauseSync();syncOnReturn=false;if(web!=null)home();startSync(true,Zhihu.ROOT);
        }
        else if(url.matches("https://www\\.zhihu\\.com/collection/[0-9]+/?([?#].*)?")){
            pauseSync();syncOnReturn=false;if(web!=null)home();
            startSync(true,"https://www.zhihu.com"+Uri.parse(url).getPath().replaceFirst("/+$",""));
        }else browse(url);
    }
    TextView zhStatus;
    String stateLabel="";
    void syncState(String message){
        stateLabel=message;
        if(hubSync!=null)hubSync.setText(FocusHub.syncText(this));
        if(hubQueue!=null){
            int count=links().size();
            hubQueue.setText(pendingJob!=null&&!message.isEmpty()?message:(count==0?"添加链接":count+" 条"));
        }
        if(zhStatus!=null){
            String display=message;
            if(display.isEmpty()&&sync==null){
                if(!field("zhQueue","").isEmpty()&&!field("zhQueue","").equals("[]"))display="继续导入";
                else if(pendingZh()>0)display="批量导入 "+pendingZh()+" 条";
            }
            zhStatus.setText(display.isEmpty()?"":(pendingJob!=null?"":"知乎 · ")+display);
            zhStatus.setVisibility(display.isEmpty()?View.GONE:View.VISIBLE);
        }
    }
    @Override protected void onStart(){
        super.onStart();active=true;
        final String ua=WebSettings.getDefaultUserAgent(this);
        worker.execute(()->{for(File d:items())if(new File(d,"auto-images").isFile())queuePictures(d,ua);});
        checkQueuedZh=!flag("zhAuto","")&&!flag("zhResume","")&&!Zhihu.isPaused(prefs);
        schedulePending();
        autoBackup();
        if(!flag("zhChecked07","")&&web==null&&!flag("zhResume","")&&!Zhihu.isPaused(prefs)&&items().length>0){
            screen.post(()->{if(!importing&&sync==null&&active&&web==null)repairZh(null,false);});
            return;
        }
        if((flag("zhResume","")||flag("zhAuto",""))&&!Zhihu.isPaused(prefs)){
            if(web!=null&&reading==null)syncOnReturn=true;
            else screen.post(()->{if(!importing)startSync(false,flag("zhResume","")?Zhihu.DIRECT:Zhihu.ROOT);});
        }
    }
    @Override protected void onStop(){
        active=false;stopVoice();if(nearby!=null)nearby.stop();pauseSync();
        LanSync job=lanJob;
        if(job!=null&&!job.isApplying())job.close();
        super.onStop();
    }
    void pauseSync(){
        if(pendingJob!=null)pendingJob.close();
        syncState("");
        if(sync!=null){
            boolean maintenance=sync.repairOnly||sync.datesOnly;
            sync.close();sync=null;syncState("");
            if(maintenance)return;
            prefs.edit().putString("zhResult","已暂停，下次从已保存进度继续").apply();
        }
    }
    void refreshSyncShelf(){
        if(web!=null||listing==null||marked||!active||!query.isEmpty())return;
        offset=listing.getFirstVisiblePosition();
        home();
    }
    void startSync(boolean manual,String start){startSync(manual,start,false);}
    void startSync(boolean manual,String start,boolean fullScan){
        if(manual)Zhihu.setPaused(prefs,false);
        else if(Zhihu.isPaused(prefs))return;
        if(!manual&&prefs.getLong("zhRetryAfter",0)>System.currentTimeMillis()){syncState("请求过多，稍后再试");return;}
        if(!active||isDestroyed()||sync!=null||saving||busy||lanJob!=null||!manual&&!flag("zhAuto","")&&!flag("zhResume",""))return;
        if(!start.equals(Zhihu.DIRECT)&&!start.equals(Zhihu.ROOT)&&!start.matches("https://www\\.zhihu\\.com/collection/\\d+"))return;
        if(web!=null&&reading==null){syncOnReturn=true;return;}
        if(pendingJob!=null)pendingJob.close();
        checkQueuedZh=false;syncOnReturn=false;cancel=false;
        sync=new Zhihu(this,manual);sync.fullScan=fullScan;sync.start(start);
    }
    LinkedHashMap<String,String> syncQueue(){
        LinkedHashMap<String,String> rows=new LinkedHashMap<>();
        try{
            JSONArray list=new JSONArray(field("zhQueue",""));
            for(int i=0;i<list.length();i++){
                JSONArray pair=list.getJSONArray(i);String link=Zhihu.canonical(pair.getString(0));
                if(link!=null)rows.put(link,pair.optString(1));
            }
        }catch(Exception ignored){}
        return rows;
    }
    void saveSyncQueue(Map<String,String> batch){
        JSONArray list=new JSONArray();
        for(Map.Entry<String,String> e:batch.entrySet())list.put(new JSONArray().put(e.getKey()).put(e.getValue()));
        prefs.edit().putString("zhQueue",list.toString()).apply();
    }
    // Transfer the already authenticated page, including its DOM and pagination state.
    void importVisible(WebView v,String start){
        if(v!=web||!active||saving||busy||sync!=null||!Zhihu.site(v.getUrl()))return;
        String path=Uri.parse(v.getUrl()).getPath().replaceFirst("/+$","");
        String article=Zhihu.canonical(v.getUrl());
        boolean same=start.equals(Zhihu.DIRECT)?article!=null:Uri.parse(start).getPath().equals(path)||start.equals(Zhihu.ROOT)&&path.equals("/collections");
        syncOnReturn=false;
        if(!same){home();startSync(true,start);return;}
        if(start.equals(Zhihu.DIRECT)){
            LinkedHashMap<String,String> queue=new LinkedHashMap<>();
            queue.put(article,"");queue.putAll(syncQueue());saveSyncQueue(queue);
        }
        checkQueuedZh=false;
        cookies.flush();
        ((ViewGroup)v.getParent()).removeView(v);
        v.setWebChromeClient(null);v.setOnTouchListener(null);web=null;
        home();cancel=false;
        sync=new Zhihu(this,true,v);sync.start(start);
    }
    boolean zhPendingAuto;
    void zhLogin(){
        zhPendingAuto=true;
        Zhihu.setPaused(prefs,false);
        syncOnReturn=true;
        browse("https://www.zhihu.com/signin?next=%2Fcollections%2Fmine");
    }
    void repairZh(File selected,boolean manual){
        if(!active||isDestroyed()||saving||sync!=null){if(manual)note("请等当前任务结束，或先暂停导入");return;}
        if(web!=null&&reading==null){if(manual)note("请回到书架后重试");return;}
        if(pendingJob!=null)pendingJob.close();
        sync=new Zhihu(this,manual);sync.selectedRepair=selected;sync.start(Zhihu.REPAIR);
    }
    void repairZhDates(){
        if(!active||isDestroyed()||saving||sync!=null){note("请等当前任务结束，或先暂停导入");return;}
        if(web!=null&&reading==null){note("请回到书架后重试");return;}
        if(pendingJob!=null)pendingJob.close();
        sync=new Zhihu(this,true);sync.start(Zhihu.DATES);
    }
    void zhMenu(){
        boolean auto=flag("zhAuto",""),desktop=prefs.getBoolean("zhDesktop",true);
        boolean running=sync!=null;
        String when=prefs.getLong("zhTime",0)==0?"":new SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(new Date(prefs.getLong("zhTime",0)))+"  ";
        String result=running?stateLabel:when+field("zhResult","");
        if(!running&&!field("zhRepairReport","").isEmpty())result+=(result.isEmpty()?"":"\n")+"正文核对 · "+field("zhRepairReport","");
        if(!running&&!field("zhDateReport","").isEmpty())result+=(result.isEmpty()?"":"\n")+"原文日期 · "+field("zhDateReport","");
        String[] labels={"登录知乎并开启自动导入",running?(sync.repairOnly?"暂停核对正文":sync.datesOnly?"暂停补全日期":"暂停本次导入"):Zhihu.isPaused(prefs)?"继续导入我的收藏":"立即导入我的收藏","每次打开自动导入　"+(auto?"已开启":"已关闭"),"知乎电脑模式　"+(desktop?"已开启":"已关闭"),"打开我的收藏夹","查看已导入文章","查看待读链接","批量导入待读知乎 · "+pendingZh()+" 条","重试未成功的知乎链接","按链接清单校准收藏顺序","重置知乎已导入记录"};
        LinearLayout panel=stack(false);pad(panel,20,8);
        TextView title=label("知乎收藏",19,INK,true);pad(title,2,8);panel.addView(title);
        if(!result.isEmpty()){TextView report=label(result,13,MUTED,false);pad(report,2,5);panel.addView(report);}
        TextView tip=label("在知乎官网登录。自动导入仅在前台运行，保存新文章和图片会使用流量。",13,MUTED,false);pad(tip,2,9);panel.addView(tip);
        ScrollView scroll=new ScrollView(this);scroll.addView(panel);
        AlertDialog d=dialogBuilder().setView(scroll).create();
        String blockedPage=field("zhBlockedPage","");
        if(!running&&Zhihu.site(blockedPage)){
            TextView retry=action("打开受限页，确认后点「导入」",()->{d.dismiss();syncOnReturn=false;browse(blockedPage);});
            panel.addView(retry,1);
        }
        for(int i=0;i<labels.length;i++){
            int k=i;panel.addView(rule(),MATCH,1);TextView row=action(labels[i],()->{
                d.dismiss();
                if(k==0)zhLogin();
                if(k==1){
                    if(running){
                        boolean repair=sync!=null&&sync.repairOnly;
                        boolean dates=sync!=null&&sync.datesOnly;
                        if(repair||dates){pauseSync();if(repair)prefs.edit().putBoolean("zhChecked07",true).apply();}
                        else{sync.pauseByUser();sync=null;syncState("");}
                        home();
                    }
                    else startSync(true,Zhihu.ROOT);
                }
                if(k==2){
                    prefs.edit().putBoolean("zhAuto",!auto).apply();syncOnReturn=false;zhPendingAuto=false;
                    if(auto){if(sync!=null&&!sync.repairOnly&&!sync.datesOnly){sync.pauseByUser();sync=null;syncState("");}else pauseSync();Zhihu.setPaused(prefs,false);prefs.edit().putBoolean("zhResume",false).apply();home();note("已关闭自动导入");}
                    else{Zhihu.setPaused(prefs,false);startSync(true,Zhihu.ROOT);}
                }
                if(k==3){prefs.edit().putBoolean("zhDesktop",!desktop).apply();zhMenu();}
                if(k==4){syncOnReturn=false;browse(Zhihu.ROOT);}
                if(k==5){mode=0;marked=false;hub=false;query=tag="";category=Zhihu.CATEGORY;offset=0;home();}
                if(k==6)pending();
                if(k==7){Zhihu.setPaused(prefs,false);if(sync!=null)startDirect(links());else allZh();}
                if(k==8){
                    List<String> failed=new ArrayList<>();
                    for(String u:links()){String x=Zhihu.canonical(u);if(x!=null&&flag("zhFailed",Zhihu.identity(x)))failed.add(x);}
                    if(failed.isEmpty())note("暂无失败记录");else{Zhihu.setPaused(prefs,false);startDirect(failed);}
                }
                if(k==9){
                    dialogBuilder().setTitle("按链接清单校准收藏顺序").setMessage("选择一个按收藏倒序排列（第 1 行最新、越往后越早）的 UTF-8 链接文本，拾页将按该顺序重排已匹配的书架文章，后续新收藏也会自动排在最前。").setPositiveButton("选择文本",(a,w)->filePicker(CALIBRATE_ORDER,"","*/*")).setNegativeButton("取消",null).show();
                }
                if(k==10){
                    dialogBuilder().setTitle("重置知乎已导入记录").setMessage("清空已导入的知乎去重记录，允许重新导入曾永久删除的文章。书架上已有文章仍会自动跳过，不会重复创建。").setPositiveButton("重置",(a,w)->{
                        int n=Zhihu.clearSeen(prefs);note("已重置 "+n+" 条知乎去重记录");
                    }).setNegativeButton("取消",null).show();
                }
            });row.setGravity(Gravity.CENTER_VERTICAL);pad(row,2,11);panel.addView(row);
            if(i==1&&!running){
                panel.addView(rule(),MATCH,1);
                TextView scan=action("完整检查所有收藏夹",()->{d.dismiss();startSync(true,Zhihu.ROOT,true);});
                scan.setGravity(Gravity.CENTER_VERTICAL);pad(scan,2,11);panel.addView(scan);
                panel.addView(rule(),MATCH,1);
                TextView fix=action("修复异常正文",()->{d.dismiss();repairZh(null,true);});
                fix.setGravity(Gravity.CENTER_VERTICAL);pad(fix,2,11);panel.addView(fix);
                panel.addView(rule(),MATCH,1);
                TextView fixDates=action("补全知乎原文日期",()->{d.dismiss();repairZhDates();});
                fixDates.setGravity(Gravity.CENTER_VERTICAL);pad(fixDates,2,11);panel.addView(fixDates);
            }
        }
        d.show();
    }
    void zhBrowser(WebView v){
        String currentUrl=v.getUrl();if(!Zhihu.site(currentUrl))return;
        String path=Uri.parse(currentUrl).getPath().replaceFirst("/+$","");
        boolean folder=path.matches("/collection/\\d+"),desktop=prefs.getBoolean("zhDesktop",true);
        ArrayList<String> rows=new ArrayList<>(Arrays.asList(desktop?"切换手机版":"切换电脑版","登录知乎并开启自动导入","我的收藏夹","立即导入我的收藏"));
        if(folder)rows.add("只导入当前收藏夹");
        if(Zhihu.canonical(currentUrl)!=null)rows.add("手动选区");
        menu("知乎网页",rows.toArray(new String[0]),k->{
            if(k==0){prefs.edit().putBoolean("zhDesktop",!desktop).apply();browse(currentUrl);}
            if(k==1)zhLogin();
            if(k==2){syncOnReturn=false;browse(Zhihu.ROOT);}
            if(k==4&&!folder){v.evaluateJavascript(asset("pick.js"),null);screen.getChildAt(1).setVisibility(View.VISIBLE);return;}
            if(k>=3){
                importVisible(v,k==4?"https://www.zhihu.com"+path:Zhihu.ROOT);
            }
        });
    }
    final ShelfIndex.MetaCache metaCache=new ShelfIndex.MetaCache();
    final ManduImport manduImport=new ManduImport(this);
    boolean autoArchive(Zhihu task,JSONObject data,String ua,String folder)throws Exception{
        String url=data.getString("url"),key=task==null?"":Zhihu.identity(url);
        if(task!=null&&flag("zhSeen",key))return false;
        if(task!=null&&task.stopped)throw new InterruptedException();
        String id=Long.toString(System.currentTimeMillis());
        File tmp=new File(shelf,"zh-tmp-"+UUID.randomUUID()),dest=new File(shelf,id);
        if(!tmp.mkdirs())throw new IOException();
        try{
            JSONArray images=data.getJSONArray("images");
            // Make the article durable first. Downloads never hold up the next page.
            int missing=images.length();
            if(missing>0)write(new File(tmp,"auto-images"),"1");
            if(task!=null&&task.stopped)throw new InterruptedException();
            if(missing>0)write(new File(tmp,"links"),images.toString());
            write(new File(tmp,"body"),data.getString("html"));
            data.remove("html");data.remove("images");
            data.put("missing",missing).put("date",new SimpleDateFormat("MM月dd日",Locale.CHINA).format(new Date()));
            write(new File(tmp,"meta"),data.toString());
            if((task!=null&&task.stopped)||dest.exists()||!tmp.renameTo(dest))throw new IOException();
            String tag=folder.replaceAll("[,，\\r\\n]"," ").trim();
            if(task!=null){
            SharedPreferences.Editor state=prefs.edit().putBoolean("zhSeen"+key,true).putString("cat"+id,Zhihu.CATEGORY)
                .putString("tag"+id,tag.substring(0,Math.min(tag.length(),120))).putBoolean("star"+id,true);
            long collected=prefs.getLong("zhCollectAt"+key,0);
            if(collected>0){
                state.putLong("collectAt"+id,collected).putBoolean("collectDay"+id,flag("zhCollectDay",key));
                if(flag("zhCollectApprox",key))state.putBoolean("collectApprox"+id,true);
                else state.remove("collectApprox"+id);
            }
            state.apply();
            }
            manduImport.attach(dest,url);
            metaCache.invalidate(id);
            data.put("localId",id);
            if(missing>0)queuePictures(dest,ua);
            return true;
        }finally{if(tmp.exists())remove(tmp);}
    }

    void queuePictures(File d,String ua){
        if(!active||imageWorker.isShutdown()||!inFlight.add(d.getName()))return;
        try{imageWorker.execute(()->{
            File temp=new File(d,".fetch");
            try{
                JSONArray urls=new JSONArray(read(new File(d,"links")));
                JSONObject article=new JSONObject(read(new File(d,"meta")));
                long budget=160L<<20;
                for(int i=0;i<urls.length();i++)budget-=new File(d,"i"+i).length();
                int missed=0;
                for(int i=0;i<urls.length();i++){
                    if(!active||lanJob!=null||Thread.currentThread().isInterrupted()||!d.isDirectory())return;
                    File image=new File(d,"i"+i);if(image.exists())continue;
                    if(i>=400||budget<=0){missed+=urls.length()-i;break;}
                    try{
                        downloadWithRetry(urls.getString(i),article.getString("url"),ua,temp,Math.min(16L<<20,budget));
                        if(lanJob!=null)return;
                        if(!temp.renameTo(image))throw new IOException();
                        budget-=image.length();
                    }catch(Exception e){temp.delete();missed++;}
                }
                int count=missed;
                runOnUiThread(()->{
                    if(isDestroyed()||lanJob!=null||!d.isDirectory())return;
                    try{
                        JSONObject latest=new JSONObject(read(new File(d,"meta")));
                        latest.put("missing",count);atomic(d,"meta",latest.toString());
                        new File(d,"auto-images").delete();
                        if(count==0&&lanJob==null)new File(d,"links").delete();
                        if(d.getName().equals(reading)&&web!=null){
                            meta.put("missing",count);
                            web.evaluateJavascript("document.querySelectorAll('#article img').forEach(i=>{if(!i.naturalWidth)i.src=i.src})",null);
                        }
                    }catch(Exception ignored){}
                });
            }catch(Exception ignored){}finally{temp.delete();inFlight.remove(d.getName());}
        });}catch(RejectedExecutionException ex){inFlight.remove(d.getName());}
    }
    void settings(){
        dialogBuilder().setTitle("网站与登录").setItems(new String[]{"知乎登录与收藏","打开微信公众平台","允许第三方 Cookie  "+(prefs.getBoolean("third",false)?"✓":"关闭"),"清除所有网站登录及缓存","关于拾页","已保存文章的网站"},(d,w)->{
            if(w==0)zhMenu();
            if(w==1)browse("https://mp.weixin.qq.com/");
            if(w==2)dialogBuilder().setMessage("部分跨站登录需要第三方 Cookie。开启后网站也可能用于跨站追踪。").setPositiveButton("开启",(x,k)->prefs.edit().putBoolean("third",true).apply()).setNegativeButton("关闭",(x,k)->prefs.edit().putBoolean("third",false).apply()).show();
            if(w==3)dialogBuilder().setMessage("所有外部网页将需要重新登录，并会重置知乎导入去重记录。已存文章与阅读排版设置会保留。").setPositiveButton("清除",(x,k)->{
                pauseSync();zhPendingAuto=false;Zhihu.clearAllState(prefs);
                WebStorage ws=WebStorage.getInstance();
                String keepOrigin=OFFLINE.substring(0,OFFLINE.length()-1);
                ws.getOrigins(origins->{if(origins!=null)for(Object o:origins.keySet()){String s=String.valueOf(o);if(!s.startsWith(keepOrigin))ws.deleteOrigin(s);}});
                WebView tmp=new WebView(this);tmp.clearCache(true);tmp.destroy();
                cookies.removeAllCookies(ok->{cookies.flush();note("已清除外部网站登录与缓存");});
            }).setNegativeButton("取消",null).show();
            if(w==5)siteMenu();
            if(w==4)dialogBuilder().setTitle("拾页  0.8.0").setMessage("网页通过系统 WebView 打开。请核对域名后再登录。网站决定登录有效期，登录信息不会从其他应用同步。\n\n文章和图片只保存在本机，卸载会清除。长按文章管理收藏或删除。").setPositiveButton("知道了",null).show();
        }).show();
    }
    void siteMenu(){
        worker.execute(()->{
            Set<String> sites=new TreeSet<>();
            for(File d:items())try{String u=metaCache.get(d).meta().optString("url");if(valid(u))sites.add(Uri.parse(u).getHost());}catch(Exception ignored){}
            final String[] list=sites.toArray(new String[0]);
            runOnUiThread(()->{
                if(isDestroyed())return;
                if(list.length==0){note("当前没有来自外部网站的文章");return;}
                menu("选择网站",list,i->{
                    String origin="https://"+list[i]+"/";
                    menu(list[i],new String[]{"打开网站","第三方 Cookie · "+(prefs.getBoolean("third:"+list[i],flag("third",""))?"允许":"关闭"),"清除此来源的网页存储（不含 Cookie）"},w->{
                        if(w==0)browse(origin);
                        if(w==1)prefs.edit().putBoolean("third:"+list[i],!prefs.getBoolean("third:"+list[i],flag("third",""))).apply();
                        if(w==2)WebStorage.getInstance().deleteOrigin(origin.substring(0,origin.length()-1));
                    });
                });
            });
        });
    }
    static boolean valid(String url){
        try{
            URI u=new URI(url);
            return "https".equalsIgnoreCase(u.getScheme())&&u.getHost()!=null&&u.getRawUserInfo()==null;
        }catch(Exception e){return false;}
    }
    static final int LINKS=88,SCAN=89,SCAN_LATER=90;
    String sourceURL="";
    String normalize(String url){
        return url.regionMatches(true,0,"http://",0,7)?"https://"+url.substring(7):url;
    }
    String linkKey(String address){
        String zh=Zhihu.canonical(address);if(zh!=null)return "zhihu"+Zhihu.identity(zh);
        Uri u=Uri.parse(address);
        String host=u.getHost();
        if(host==null)return address;
        String lowerHost=host.toLowerCase(Locale.ROOT);
        String path=u.getPath();
        if(lowerHost.equals("www.zhihu.com")||lowerHost.equals("zhuanlan.zhihu.com")){
            if(path!=null&&path.matches("/(question/[0-9]+(/answer/[0-9]+)?|pin/[0-9]+|p/[0-9]+|tardis/zm/art/[0-9]+)/?"))
                return lowerHost+path.replaceFirst("/$","");
        }
        if(PendingImport.hostIs(lowerHost,"xiaohongshu.com")&&path!=null){
            String p=path.replaceFirst("/+$","");
            if(p.matches("/(discovery/item|explore)/[\\w-]+"))return "xhs"+p.substring(p.lastIndexOf('/'));
        }
        return address;
    }
    ArrayList<String> links(){
        ArrayList<String> rows=new ArrayList<>();
        try{JSONArray a=new JSONArray(field("pending",""));for(int i=0;i<a.length();i++)rows.add(a.getString(i));}catch(Exception ignored){}
        return rows;
    }
    void storeLinks(Collection<String> rows){
        LinkedHashMap<String,String> dedup=new LinkedHashMap<>();
        for(String s:rows)if(s!=null&&!s.isEmpty())dedup.putIfAbsent(linkKey(s),s);
        pendingZhCount=-1;prefs.edit().putString("pending",new JSONArray(dedup.values()).toString()).apply();if(sync==null)syncState("");
    }
    void enqueue(List<String> input){
        LinkedHashMap<String,String> all=new LinkedHashMap<>();
        for(String s:links())all.put(linkKey(s),s);
        int old=all.size(),bad=0;
        for(String s:input){
            String normalized=normalize(s);
            if(!valid(normalized)){bad++;continue;}
            all.putIfAbsent(linkKey(normalized),normalized);
        }
        storeLinks(all.values());int added=all.size()-old;
        if(added>0){if(input.stream().anyMatch(u->Zhihu.canonical(normalize(u))!=null))checkQueuedZh=true;schedulePending();}
        note("加入 "+added+" 条待读链接，重复 "+(input.size()-added-bad)+" 条"+(bad>0?"，无效 "+bad+" 条":""));
    }
    // Foreground-only review. No background worker, synthetic clicks or automatic saving.
    ArrayDeque<String> review;
    int reviewTotal;
    String reviewKey(String url){return digest(linkKey(url));}
    static String digest(String text){
        try{
            byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return "result:"+android.util.Base64.encodeToString(hash,2);
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    String checkStatus(String url){return prefs.getString(reviewKey(url),"");}
    boolean reviewable(String url){return PendingImport.supported(url);}
    void startReview(List<String> urls){
        for(String u:urls)if(Zhihu.canonical(u)!=null){startDirect(urls);return;}
        ArrayDeque<String> todo=new ArrayDeque<>();Set<String> sites=new TreeSet<>();
        for(String url:urls)if(reviewable(url)&&checkStatus(url).isEmpty()){
            todo.add(url);sites.add(Uri.parse(url).getHost());
        }
        if(todo.isEmpty()){note("当前筛选下没有待检查的支持链接，可长按条目重置状态");pending();return;}
        dialogBuilder().setTitle("检查 "+todo.size()+" 条待读链接")
          .setMessage("仅在前台依次打开网页，使用本机登录状态，会产生流量和访问记录。仅记录字数、图片数和提示，不自动收藏。遇到登录或验证请手动处理。请确认链接来源可信。\n\n"+TextUtils.join(" · ",sites))
          .setPositiveButton("开始检查",(d,k)->{review=todo;reviewTotal=todo.size();browse(todo.remove());})
          .setNegativeButton("取消",(d,k)->pending()).show();
    }
    void stopReview(){review=null;if(reviewBar!=null)reviewBar.setVisibility(View.GONE);}
    TextView reviewBar;
    void reviewPage(WebView owner,String initial){
        if(owner!=web||review==null)return;
        String url=owner.getUrl();
        if(!valid(url)||!Objects.equals(Uri.parse(initial).getHost(),Uri.parse(url).getHost())){
            reviewed(owner,initial,"需确认跳转或登录",true);return;
        }
        owner.evaluateJavascript(extractor(0,initial),raw->{
            if(web!=owner||review==null||!url.equals(owner.getUrl()))return;
            try{
                JSONObject obj=new JSONObject(raw);
                int chars=obj.optInt("length");
                String warning=obj.optString("warning");
                if(obj.has("blocked")||warning.contains("验证")||warning.contains("登录")||obj.optString("preview").matches("(?s).*(登录后查看|请先登录|完成验证|安全检测|访问异常|操作频繁).*")){
                    reviewed(owner,initial,obj.optString("blocked","需登录或验证"),true);return;
                }
                int pics=obj.getJSONArray("images").length();
                boolean uncertain=chars<80||!warning.isEmpty()||"通用提取".equals(obj.optString("strategy"));
                reviewed(owner,initial,(uncertain?"需复核 · ":"已提取 · ")+chars+" 字 · "+pics+" 张图",chars<12&&pics==0);
            }catch(Exception e){reviewed(owner,initial,"未找到正文，请手动选择",true);}
        });
    }
    void reviewed(WebView owner,String url,String message,boolean halt){
        if(review==null||web!=owner)return;
        prefs.edit().putString(reviewKey(url),message).apply();
        ArrayDeque<String> batch=review;
        if(halt){stopReview();note("检查已暂停 · "+message);return;}
        if(batch.isEmpty()){stopReview();home();pending();note("检查完成，打开条目可预览保存");return;}
        reviewBar.setText(message+"　停止");
        owner.postDelayed(()->{if(owner==web&&review==batch)browse(batch.remove());},3500);
    }
    String extractor(int method,String url){
        return asset("extract.js").replace("const method=0","const method="+method).replace("const requested=null","const requested="+JSONObject.quote(Uri.parse(url).getPath()));
    }
    void pending(){
        ArrayList<String> all=links();
        if(all.isEmpty()){note("暂无待读链接，点加号可以导入 TXT");return;}
        LinearLayout body=stack(false);pad(body,15,5);
        EditText filter=new EditText(this);filter.setHint("筛选域名或网址");filter.setSingleLine();body.addView(filter);
        ListView list=new ListView(this);body.addView(list,MATCH,dp(365));
        ArrayList<String> shown=new ArrayList<>(all);
        int deadCount=0;
        for(String u:all)if(PendingImport.isPermanentFailure(checkStatus(u)))deadCount++;
        if(pendingJob!=null){
            TextView togglePending=action(pendingJob.isPaused()?"继续自动保存待读":"暂停自动保存待读",()->{
                if(pendingJob==null)return;
                if(pendingJob.isPaused())pendingJob.resume();else pendingJob.pause();
            });
            body.addView(togglePending,0);
        }
        final int deadTotal=deadCount;
        AlertDialog dlg=dialogBuilder().setNeutralButton("重试筛选项",(a,k)->{
            SharedPreferences.Editor edit=prefs.edit();
            for(String u:shown){edit.remove(reviewKey(u));String zh=Zhihu.canonical(u);if(zh!=null)edit.remove("zhFailed"+Zhihu.identity(zh));}
            edit.apply();Zhihu.setPaused(prefs,false);checkQueuedZh=true;
            if(pendingJob!=null&&pendingJob.isPaused())pendingJob.resume();else schedulePending();
        }).setTitle("待读链接 · "+all.size()).setView(body).setNegativeButton("关闭",null).setPositiveButton("导入 TXT",(a,k)->pickLinks()).create();
        if(deadTotal>0){
            TextView cleanDead=action("清理已失效条目（"+deadTotal+" 条）",()->dialogBuilder().setTitle("清理已失效待读").setMessage("将移除 "+deadTotal+" 条已确认失效（404 / 已删除 / 仅限 App 查看）的待读链接，不影响书架已存文章与批注。").setPositiveButton("清理",(a,k)->{
                SharedPreferences.Editor edit=prefs.edit();
                ArrayList<String> keep=new ArrayList<>();int removed=0;
                for(String u:links()){
                    if(PendingImport.isPermanentFailure(checkStatus(u))){
                        edit.remove(reviewKey(u));String zh=Zhihu.canonical(u);if(zh!=null)edit.remove("zhFailed"+Zhihu.identity(zh));removed++;
                    }else keep.add(u);
                }
                edit.apply();storeLinks(keep);note("已清理 "+removed+" 条失效链接");
                if(keep.isEmpty())dlg.dismiss();
            }).setNegativeButton("取消",null).show());
            body.addView(cleanDead,pendingJob!=null?1:0);
        }
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return shown.size();}
            public Object getItem(int i){return shown.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                Uri u=Uri.parse(shown.get(i));LinearLayout row=stack(false);pad(row,6,10);
                row.addView(label(u.getHost(),15,INK,true));TextView path=label(u.getPath(),13,MUTED,false);
                path.setSingleLine();path.setEllipsize(TextUtils.TruncateAt.MIDDLE);row.addView(path);String status=checkStatus(shown.get(i));if(!status.isEmpty())row.addView(label(status,12,MUTED,false));return row;
            }
        };
        list.setAdapter(adapter);
        filter.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){}
            public void onTextChanged(CharSequence s,int a,int b,int c){
                shown.clear();String q=s.toString().trim().toLowerCase(Locale.ROOT);
                for(String url:all)if(url.toLowerCase(Locale.ROOT).contains(q)||checkStatus(url).contains(q))shown.add(url);
                adapter.notifyDataSetChanged();dlg.setTitle("待读链接 · "+shown.size());
            }
        });
        SharedPreferences.OnSharedPreferenceChangeListener updates=(settings,key)->{
            if(!dlg.isShowing()||key==null)return;
            if(key.equals("pending")){
                all.clear();all.addAll(links());
                String q=filter.getText().toString().trim().toLowerCase(Locale.ROOT);
                shown.clear();for(String url:all)if(url.toLowerCase(Locale.ROOT).contains(q)||checkStatus(url).contains(q))shown.add(url);
                dlg.setTitle("待读链接 · "+shown.size());adapter.notifyDataSetChanged();
                if(all.isEmpty())dlg.dismiss();
            }else if(key.startsWith("result:"))adapter.notifyDataSetChanged();
        };
        prefs.registerOnSharedPreferenceChangeListener(updates);
        dlg.setOnDismissListener(d->prefs.unregisterOnSharedPreferenceChangeListener(updates));
        list.setOnItemClickListener((a,v,i,k)->{if(i>=shown.size())return;dlg.dismiss();String u=shown.get(i);if(!checkStatus(u).isEmpty())browse(u);else openOrImport(u);});
        list.setOnItemLongClickListener((a,v,i,k)->{
            String url=shown.get(i);
            menu("管理待读链接",new String[]{"修改并打开","重置检查状态","移出待读列表","查看原网页"},j->{
                if(j==3){dlg.dismiss();browse(url);}
                else if(j==0){dlg.dismiss();input(url);}
                else if(j==1){String zh=Zhihu.canonical(url);if(zh!=null){prefs.edit().remove("zhFailed"+Zhihu.identity(zh)).apply();checkQueuedZh=true;}prefs.edit().remove(reviewKey(url)).apply();schedulePending();adapter.notifyDataSetChanged();}
                else{prefs.edit().remove(reviewKey(url)).apply();all.remove(url);shown.remove(url);ArrayList<String> latest=links();latest.remove(url);storeLinks(latest);adapter.notifyDataSetChanged();dlg.setTitle("待读链接 · "+shown.size());}
            });return true;
        });dlg.show();
    }
    void pickLinks(){
        Intent in=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try{importing=true;startActivityForResult(in,LINKS);}catch(Exception e){importing=false;note("无法打开系统文件选择器");}
    }
    void importLinks(Uri uri){
        worker.execute(()->{
            try(BufferedReader r=new BufferedReader(new InputStreamReader(getContentResolver().openInputStream(uri),StandardCharsets.UTF_8))){
                ArrayList<String> urls=new ArrayList<>();int chars=0;
                for(String s;(s=r.readLine())!=null;){
                    chars+=s.length();if(chars>4000000)throw new IOException();
                    Matcher m=LINK.matcher(ZhLinks.separate(s));while(m.find()){if(urls.size()>=10000)throw new IOException();urls.add(normalize(m.group()));}
                }
                ZhLinks.Batch batch=new ZhLinks.Batch(urls,key->flag("zhSeen",key));
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    if(urls.isEmpty()){note("未找到网址，请选择 UTF-8 文本");return;}
                    routeLinks(batch);
                });
            }catch(Exception e){runOnUiThread(()->note("读取失败，请使用 4 MB 以内的 UTF-8 文本，最多 10000 条")); }
        });
    }
    void acceptLink(String text,boolean later){
        ArrayList<String> urls=urlsIn(text);
        if(urls.isEmpty()){note("没有找到可用的网址");return;}
        if(later)enqueue(urls);
        else if(urls.size()>1)routeLinks(urls);
        else openOrImport(urls.get(0));
    }
    void paste(boolean later){
        ClipData c=((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).getPrimaryClip();
        if(c==null||c.getItemCount()==0){note("剪贴板为空");return;}
        acceptLink(String.valueOf(c.getItemAt(0).coerceToText(this)),later);
    }
    void scan(boolean later){
        try{startActivityForResult(new Intent("com.google.zxing.client.android.SCAN").putExtra("SCAN_MODE","QR_CODE_MODE"),later?SCAN_LATER:SCAN);}
        catch(ActivityNotFoundException e){
            dialogBuilder().setTitle("未找到兼容的扫码应用").setMessage("可先用系统相机扫描二维码，再复制链接回到这里。")
                .setPositiveButton("从剪贴板读取",(a,k)->paste(later)).setNegativeButton("取消",null).show();
        }
    }
    void addSheet(){
        Dialog dlg=new Dialog(this,dark?android.R.style.Theme_Material_Dialog_NoActionBar:android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        Window w=dlg.getWindow();w.setBackgroundDrawable(shape(Color.TRANSPARENT,0));w.setGravity(Gravity.BOTTOM);w.setDimAmount(.35f);
        LinearLayout sheet=stack(false);GradientDrawable bg=shape(PAPER,0);
        float r=dp(19);bg.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});sheet.setBackground(bg);
        View grip=new View(this);grip.setBackground(shape(dark?0xff383838:0xffdddddd,5));
        LinearLayout.LayoutParams g=new LinearLayout.LayoutParams(dp(58),dp(5));g.gravity=Gravity.CENTER_HORIZONTAL;g.topMargin=dp(5);sheet.addView(grip,g);
        TextView heading=label("添加文章链接",16,INK,true);heading.setGravity(Gravity.CENTER);sheet.addView(heading,MATCH,dp(45));
        heading.setOnTouchListener(new View.OnTouchListener(){float start;
            public boolean onTouch(View v,MotionEvent ev){if(ev.getAction()==0)start=ev.getRawY();if(ev.getRawY()-start>dp(36))dlg.dismiss();return true;}});
        String[] icons={"clip","camera","share"},titles={"从剪贴板","从二维码","从其它 APP 分享"},sub={"知乎链接可多条直接导入","扫描二维码并添加文章","在其它 APP 中分享文章链接到「拾页」"};
        for(int i=0;i<3;i++){
            int k=i;sheet.addView(rule(),MATCH,1);
            LinearLayout row=stack(true),left=stack(true),txt=stack(false);
            ImageView icon=icon(icons[i],titles[i],24,INK,null);
            LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(24),dp(24));ip.setMargins(dp(20),0,dp(19),0);left.addView(icon,ip);
            txt.addView(label(titles[i],16,INK,true));txt.addView(label(sub[i],13,MUTED,false));stretch(left,txt);
            left.setOnClickListener(v->{dlg.dismiss();if(k==0)paste(false);else if(k==1)scan(false);else dialogBuilder().setTitle("从其它 APP 分享").setMessage("在浏览器或其它应用中选择分享，点「拾页」。若列表中没有拾页，请复制链接再从剪贴板打开。").setPositiveButton("知道了",null).show();});
            row.addView(left,new LinearLayout.LayoutParams(0,MATCH,1));
            if(k<2){
                row.addView(rule(),1,dp(50));LinearLayout later=stack(false);later.setGravity(Gravity.CENTER);
                later.addView(icon("queue","加入待读列表",24,INK,null));TextView laterText=label("加入待读列表",9,MUTED,false);laterText.setGravity(Gravity.CENTER);later.addView(laterText);row.addView(later,dp(98),MATCH);
                later.setOnClickListener(v->{dlg.dismiss();if(k==0)paste(true);else scan(true);});
            }
            sheet.addView(row,MATCH,dp(68));
        }
        sheet.addView(rule(),MATCH,1);LinearLayout last=stack(true);
        stretch(last,action("手动输入",()->{dlg.dismiss();input("");}));
        stretch(last,action("导入 TXT",()->{dlg.dismiss();pickLinks();}));
        stretch(last,action("待读链接",()->{dlg.dismiss();pending();}));
        sheet.addView(last,MATCH,dp(51));sheet.addView(rule(),MATCH,1);
        LinearLayout zhActions=stack(true);
        stretch(zhActions,action("批量导入知乎",()->{dlg.dismiss();allZh();}));
        zhActions.addView(rule(),1,dp(30));
        stretch(zhActions,action("知乎离线收藏",()->{dlg.dismiss();zhMenu();}));
        sheet.addView(zhActions,MATCH,dp(48));
        ScrollView sc=new ScrollView(this);sc.addView(sheet);dlg.setContentView(sc);dlg.setCanceledOnTouchOutside(true);dlg.show();
        immersive(w);w.setLayout(Math.min(dp(580),getResources().getDisplayMetrics().widthPixels),WRAP);
    }
    void input(String value){
        EditText field=new EditText(this);field.setHint("粘贴一条或多条链接");
        field.setSingleLine();field.setImeOptions(EditorInfo.IME_ACTION_GO);
        field.setText(value);field.selectAll();
        AlertDialog dialog=dialogBuilder().setTitle("添加文章").setView(field)
            .setPositiveButton("打开网页",null).setNeutralButton("自动抓取",null).setNegativeButton("取消",null).create();
        dialog.getWindow().setSoftInputMode(5);dialog.show();field.requestFocus();
        dialog.getButton(-1).setOnClickListener(v->{
            String s=field.getText().toString().trim();
            ArrayList<String> batch=urlsIn(s);if(batch.size()>1){dialog.dismiss();routeLinks(batch);return;}
            Matcher match=LINK.matcher(ZhLinks.separate(s));
            s=match.find()?match.group():s;
            s=s.replaceFirst("(?i)^http://","https://");
            if(!s.contains("://"))s="https://"+s;
            if(!valid(s)){field.setError("请输入有效的 HTTPS 网址");return;}
            dialog.dismiss();openOrImport(s);
        });
        dialog.getButton(-3).setOnClickListener(v->{
            String s=field.getText().toString().trim();
            ArrayList<String> batch=urlsIn(s);
            if(batch.isEmpty()){
                Matcher match=LINK.matcher(ZhLinks.separate(s));s=match.find()?match.group():s;
                s=s.replaceFirst("(?i)^http://","https://");if(!s.contains("://"))s="https://"+s;
                if(!valid(s)){field.setError("请输入有效的 HTTPS 网址");return;}
                batch.add(s);
            }
            dialog.dismiss();routeLinks(batch);
        });
        field.setOnEditorActionListener((v,k,event)->{dialog.getButton(-1).performClick();return true;});
    }
    WebView makeWeb(){
        WebView v=new WebView(this);web=v;
        WebSettings s=v.getSettings();
        s.setJavaScriptEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setBuiltInZoomControls(true);s.setDisplayZoomControls(false);
        return v;
    }
    void browse(String url){
        if(!valid(url)){note("仅支持 HTTPS 网页");return;}
        pauseSync();reset();sourceURL=url;reviewBar=null;
        WebView v=makeWeb();v.getSettings().setDomStorageEnabled(true);
        if(Zhihu.site(url)&&prefs.getBoolean("zhDesktop",true))Zhihu.desktop(v);
        else{
            String h=Uri.parse(url).getHost();
            if(h!=null&&(PendingImport.hostIs(h.toLowerCase(Locale.ROOT),"xiaohongshu.com")||PendingImport.hostIs(h.toLowerCase(Locale.ROOT),"xhslink.com"))){
                v.getSettings().setUserAgentString(PendingImport.DESKTOP_UA);
                v.getSettings().setUseWideViewPort(true);v.getSettings().setLoadWithOverviewMode(true);
            }
        }
        cookies.setAcceptThirdPartyCookies(v,prefs.getBoolean("third:"+Uri.parse(url).getHost(),flag("third","")));
        LinearLayout top=stack(true);pad(top,3,2);
        top.addView(button("back","返回列表",()->{if(!saving)home();}));
        TextView host=action((replaceId.isEmpty()?"":"替换正文 · ")+Uri.parse(url).getHost(),()->{if(!saving)input(v.getUrl());});
        host.setTextSize(13);host.setSingleLine();host.setEllipsize(TextUtils.TruncateAt.START);host.setTextColor(MUTED);
        stretch(top,host);
        LinearLayout tools=stack(true);
        TextView more=action("选区",()->{
            if(saving)return;
            if(tools.getVisibility()==View.VISIBLE){
                tools.setVisibility(View.GONE);
                v.evaluateJavascript("if(window.__leafArticleSelection)window.__leafArticleSelection.clear()",null);
            }else{
                v.evaluateJavascript(asset("pick.js"),null);tools.setVisibility(View.VISIBLE);
            }
        });
        host.setOnLongClickListener(x->{if(!saving)v.reload();return true;});
        TextView zhMode=action("知乎",()->{if(!saving)zhBrowser(v);});
        pad(zhMode,5,8);zhMode.setTextSize(13);zhMode.setVisibility(Zhihu.site(url)?View.VISIBLE:View.GONE);
        top.addView(zhMode);top.addView(more);
        more.setVisibility(Zhihu.site(url)?View.GONE:View.VISIBLE);
        tools.setBackgroundColor(SURFACE);
        TextView hint=label("点正文框选，选好后点保存",13,GREEN,false);pad(hint,10,4);stretch(tools,hint);
        tools.addView(action("扩大范围",()->v.evaluateJavascript("window.__leafArticleSelection.enlarge()",n->{
            if(n.matches("[0-9]+"))hint.setText("已选约 "+n+" 字，可继续扩大");
            else note("请先点一下正文");
        })));
        tools.addView(action("退出",()->more.performClick()));tools.setVisibility(View.GONE);
        save=action(Zhihu.site(url)?"导入":"保存",()->{
            if(saving){cancel=true;return;}
            String address=v.getUrl();
            if(tools.getVisibility()!=View.VISIBLE&&Zhihu.site(address)){
                if(Zhihu.canonical(address)!=null)importVisible(v,Zhihu.DIRECT);
                else if(Uri.parse(address).getPath().matches("/collection/[0-9]+/?"))importVisible(v,"https://www.zhihu.com"+Uri.parse(address).getPath().replaceFirst("/+$",""));
                else importVisible(v,Zhihu.ROOT);
            }else extract(v);
        });
        save.setOnLongClickListener(x->{if(!saving)menu("提取方式",new String[]{"智能提取","按通用规则重新提取","整页正文","滚动加载后提取"},i->{
            if(i==3)loadMore(v,0,0);else extractWith(v,i);
        });return true;});
        top.addView(save);screen.addView(top);screen.addView(tools);
        ProgressBar progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        screen.addView(progress,MATCH,dp(3));stretch(screen,v);
        if(review!=null){
            reviewBar=action("检查 "+(reviewTotal-review.size())+" / "+reviewTotal+"　点击停止",()->{stopReview();note("已停止，保留已检查的结果");});
            screen.addView(reviewBar,2,new LinearLayout.LayoutParams(MATCH,dp(49)));
            v.postDelayed(()->{if(web==v&&review!=null)reviewed(v,url,"加载超时，请手动检查",true);},45000);
            v.setOnTouchListener((view,ev)->{if(ev.getAction()==0&&review!=null)stopReview();return false;});
            for(int j=0;j<top.getChildCount();j++)top.getChildAt(j).setOnTouchListener((view,ev)->{if(ev.getAction()==0)stopReview();return false;});
        }
        v.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView w,int n){
                progress.setProgress(n);progress.setVisibility(n>=100?View.INVISIBLE:View.VISIBLE);
            }
        });
        v.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                if(web==w&&review!=null&&r.isForMainFrame()&&!Objects.equals(Uri.parse(url).getHost(),r.getUrl().getHost())){
                    reviewed(w,url,"跳转到其他网站，需手动确认",true);return true;
                }
                if(r.isForMainFrame()&&r.hasGesture()&&valid(r.getUrl().toString()))sourceURL=r.getUrl().toString();
                return !valid(r.getUrl().toString());
            }
            @Override public void onPageStarted(WebView w,String u,Bitmap icon){more.setVisibility(Zhihu.site(u)?View.GONE:View.VISIBLE);if(!saving)save.setText(Zhihu.site(u)?"导入":"保存");zhMode.setVisibility(Zhihu.site(u)?View.VISIBLE:View.GONE);tools.setVisibility(View.GONE);host.setText(Uri.parse(u).getHost());cookies.setAcceptThirdPartyCookies(w,prefs.getBoolean("third:"+Uri.parse(u).getHost(),flag("third","")));}
            int loadId;
            @Override public void onPageFinished(WebView w,String u){
                cookies.flush();int generation=++loadId;
                if(web==w&&syncOnReturn&&review==null&&Zhihu.site(u)&&Uri.parse(u).getPath().matches("/collections(/mine)?/?")){
                    w.postDelayed(()->{
                        if(w==web&&syncOnReturn&&Objects.equals(w.getUrl(),u))w.evaluateJavascript(asset("zhihu.js"),raw->{
                            if(w!=web||!active||!syncOnReturn||!Objects.equals(w.getUrl(),u))return;
                            try{
                                JSONObject found=new JSONObject(raw);
                                if(found.optBoolean("index")&&(found.getJSONArray("rows").length()>0||found.optBoolean("empty"))){
                                    if(zhPendingAuto){zhPendingAuto=false;prefs.edit().putBoolean("zhAuto",true).apply();}
                                    importVisible(w,Zhihu.ROOT);
                                }
                            }catch(Exception ignored){}
                        });
                    },2000);
                }
                if(web==w&&review!=null)w.postDelayed(()->{
                    if(loadId==generation&&w==web&&review!=null&&Objects.equals(u,w.getUrl()))reviewPage(w,url);
                },3000);
            }
            @Override public void onReceivedHttpError(WebView w,WebResourceRequest r,WebResourceResponse response){
                if(r.isForMainFrame()&&web==w&&review!=null)reviewed(w,url,"HTTP "+response.getStatusCode()+"，请手动检查",true);
            }
            @Override public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError e){
                if(r.isForMainFrame()&&web==w){if(review!=null)reviewed(w,url,"网页未能打开",true);else note("网页未能打开，请检查网络或网址");}
            }
        });
        v.loadUrl(url);
    }
    void loadMore(WebView v,int step,int y){
        if(web!=v||saving)return;
        if(step==0)y=v.getScrollY();
        final int initial=y;
        if(step==18||!v.canScrollVertically(1)){
            v.postDelayed(()->{if(web==v&&!saving){v.scrollTo(0,initial);extract(v);}},800);return;
        }
        v.scrollBy(0,(int)(v.getHeight()*.82f));
        v.postDelayed(()->loadMore(v,step+1,initial),350);
    }
    void extract(WebView v){extractWith(v,0);}
    void extractWith(WebView v,int method){
        String url=v.getUrl();
        stopReview();if(!valid(url)){note("请等待网页打开");return;}
        if(!valid(sourceURL))sourceURL=url;
        flush();
        v.evaluateJavascript(extractor(method,sourceURL),raw->{
            if(web!=v||saving||isFinishing()||!url.equals(v.getUrl()))return;
            try{
                JSONObject data=new JSONObject(raw);
                if(data.has("blocked")){note(data.optString("blocked"));return;}
                if(data.optInt("length")<12&&data.getJSONArray("images").length()==0)throw new JSONException("empty");
                data.put("url",url);
                String key=linkKey(url);
                if(!replaceId.isEmpty()){confirmCapture(v,data,null);return;}
                worker.execute(()->{
                    File found=null;
                    for(File d:items())try{
                        JSONObject m=metaCache.get(d).meta();
                        if(!m.optBoolean(ManduMarks.EXCERPTS)&&key.equals(linkKey(m.optString("url")))){found=d;break;}
                    }catch(Exception ignored){}
                    File duplicate=found;
                    runOnUiThread(()->{
                        if(web==v&&!saving&&!isDestroyed()&&!isFinishing()&&url.equals(v.getUrl()))confirmCapture(v,data,duplicate);
                    });
                });
            }catch(Exception ex){note("未识别到正文。请展开全文或长按保存切换提取方式。");}
        });
    }
    void confirmCapture(WebView owner,JSONObject data,File duplicate){
        if(web!=owner||saving||!data.optString("url").equals(owner.getUrl()))return;
        if(duplicate!=null&&duplicate.isDirectory()){
            dialogBuilder().setTitle("已在书架中").setMessage(data.optString("title"))
                .setPositiveButton("打开本地文章",(d,k)->{if(owner==web)open(duplicate);})
                .setNeutralButton("另存一份",(d,k)->confirmCapture(owner,data,null))
                .setNegativeButton("取消",null).show();
            return;
        }
        boolean replace=!replaceId.isEmpty();
        LinearLayout body=stack(false);pad(body,22,6);
        int images=data.optJSONArray("images").length();
        String detail=data.optString("source")+"   ·   "+data.optInt("length")+" 字"+(images>0?"   ·   "+images+" 张图":"");
        body.addView(label(detail,13,MUTED,false));
        String warning=data.optString("warning");
        if(!warning.isEmpty())body.addView(label(warning,14,INK,false));
        if(replace)body.addView(label("替换正文并保留标注。首次编辑前的原文可在本机恢复。",14,INK,false));
        TextView preview=label(data.optString("preview").trim(),15,INK,false);
        preview.setMaxLines(4);preview.setEllipsize(TextUtils.TruncateAt.END);preview.setLineSpacing(0,1.2f);
        pad(preview,0,12);body.addView(preview);
        CheckBox stay=new CheckBox(this);
        boolean portal=inFocusPortal()&&!replace;
        if(portal){
            stay.setText("保存后继续浏览");stay.setTextColor(INK);stay.setMinHeight(dp(48));
            stay.setChecked(prefs.getBoolean("keepBrowsing",true));body.addView(stay);
        }
        ScrollView scroll=new ScrollView(this);scroll.addView(body);
        android.content.DialogInterface.OnClickListener saveChoice=(dialog,button)->{
            if(web!=owner||!data.optString("url").equals(owner.getUrl())){note("网页已变化，请重新保存");return;}
            if(portal)prefs.edit().putBoolean("keepBrowsing",stay.isChecked()).apply();
            archive(data,button==android.content.DialogInterface.BUTTON_NEUTRAL,portal&&stay.isChecked());
        };
        AlertDialog.Builder builder=dialogBuilder().setTitle(data.optString("title")).setView(scroll)
            .setPositiveButton(replace?"确认替换":images>0?"保存图文":"保存",saveChoice).setNegativeButton("取消",null);
        if(images>0&&data.optInt("length")>=12)builder.setNeutralButton("仅文字",saveChoice);
        builder.show();
    }
    void archive(JSONObject data,boolean textOnly,boolean stay){
        if(saving||web==null)return;
        final String target=replaceId;
        boolean replace=!target.isEmpty();
        if(replace&&(!new File(shelf,target).isDirectory()||!inFlight.add(target))){
            note("文章已移除或正在补图，请稍后重试");return;
        }
        WebView owner=web;
        String ua=owner.getSettings().getUserAgentString(),requested=sourceURL;
        String previousLabel=save.getText().toString();
        pauseSync();saving=true;cancel=false;save.setText("停止");
        worker.execute(()->{
            File stage=null;
            try{
                stage=ArticleSwap.stage(shelf);
                String id=replace?target:Long.toString(System.currentTimeMillis());
                File dest=new File(shelf,id);
                String html=data.getString("html");
                JSONArray urls=data.getJSONArray("images");
                int count=textOnly?0:urls.length();
                if(textOnly)html=html.replaceAll("(?i)<img[^>]*>","");
                if(count>0){
                    write(new File(stage,"links"),urls.toString());
                    write(new File(stage,"auto-images"),"1");
                }
                data.remove("html");data.remove("images");
                data.put("missing",count).put("date",new SimpleDateFormat("MM月dd日",Locale.CHINA).format(new Date()));
                if(replace){
                    JSONObject oldMeta=new JSONObject(read(new File(dest,"meta")));
                    if(oldMeta.has("importedAt"))data.put("importedAt",oldMeta.getLong("importedAt"));
                }
                write(new File(stage,"body"),html);write(new File(stage,"meta"),data.toString());
                if(cancel||Thread.currentThread().isInterrupted())throw new InterruptedException();
                if(replace){
                    synchronized(Main.this){ArticleSwap.replace(dest,stage);}
                }else if(dest.exists()||!stage.renameTo(dest))throw new IOException();
                stage=null;
                metaCache.invalidate(id);
                manduImport.attach(dest,data.optString("url"),requested);
                String zh=Zhihu.canonical(data.optString("url"));
                if(zh!=null)prefs.edit().putBoolean("zhSeen"+Zhihu.identity(zh),true).apply();
                runOnUiThread(()->{
                    if(replace)inFlight.remove(id);
                    saving=false;replaceId="";
                    if(isDestroyed())return;
                    if(count>0)queuePictures(dest,ua);
                    ArrayList<String> pending=links();
                    if(pending.removeIf(s->linkKey(s).equals(linkKey(requested))||linkKey(s).equals(linkKey(data.optString("url"))))){
                        storeLinks(pending);
                        prefs.edit().remove(reviewKey(requested)).remove(reviewKey(data.optString("url"))).apply();
                    }
                    if(web==owner){
                        save.setText(previousLabel);
                        if(!stay){open(dest);schedulePending();}
                    }
                    String status=replace?"已替换正文，保留原标注":"已保存到文章";
                    note(count>0?status+"，正在补齐 "+count+" 张图片":status);
                });
            }catch(Exception ex){
                if(stage!=null)remove(stage);
                if(replace)inFlight.remove(target);
                runOnUiThread(()->{
                    saving=false;if(isDestroyed())return;
                    if(web==owner)save.setText(previousLabel);
                    note(cancel?"已停止保存":"未能保存，请检查可用空间后重试");
                });
            }
        });
    }
    void restoreOriginal(File dir){
        String id=dir.getName();
        if(!ArticleSwap.hasMediaHistory(dir)){
            try{if(!id.equals(reading))open(dir);saveEdited(id,read(new File(dir,"original")));}catch(Exception ex){note("恢复失败");}
            return;
        }
        if(busy||lanJob!=null||!inFlight.add(id)){note("文章正在处理，请稍后重试");return;}
        WebView owner=web;
        background(()->{
            File next=null;
            try{
                next=ArticleSwap.prepareRestore(dir);
                JSONObject m=new JSONObject(read(new File(next,"meta")));
                String plain=Html.fromHtml(read(new File(next,"body")),0).toString().trim();
                m.put("length",plain.length()).put("preview",plain.substring(0,Math.min(plain.length(),120)));
                write(new File(next,"meta"),m.toString());
                synchronized(Main.this){ArticleSwap.replace(dir,next);}
                metaCache.invalidate(id);
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    if(web==owner&&id.equals(reading))open(dir);
                    else if(web==null)home();
                });
                return "已恢复原文和本地图片";
            }finally{inFlight.remove(id);if(next!=null&&next.exists())remove(next);}
        },false);
    }
    static String imageMime(File f){
        if(f==null||!f.isFile()||f.length()==0)return null;
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeFile(f.getPath(),o);
        if(o.outWidth>0&&o.outHeight>0&&o.outMimeType!=null)return o.outMimeType;
        if(f.length()>(4L<<20))return null;
        try{
            String head=read(f).trim();
            if(head.startsWith("\uFEFF"))head=head.substring(1).trim();
            String low=head.toLowerCase(Locale.ROOT);
            int svg=low.indexOf("<svg");
            if(svg<0||svg>512||!low.contains("</svg>"))return null;
            if(low.contains("<script")||low.contains("javascript:")||low.contains("<!entity")
                ||Pattern.compile("\\son[a-z]+\\s*=").matcher(low).find())return null;
            return "image/svg+xml";
        }catch(Exception ignored){return null;}
    }
    void download(String address,String page,String ua,File output,long max)throws IOException{
        int hash=address.indexOf('#');if(hash>0)address=address.substring(0,hash);
        URL from=new URL(page),u=new URL(address);
        for(int tries=0;tries<5;tries++){
            if(!valid(u.toString()))throw new IOException();
            for(InetAddress a:InetAddress.getAllByName(u.getHost()))
                if(a.isLoopbackAddress()||a.isAnyLocalAddress()||a.isLinkLocalAddress()||a.isSiteLocalAddress()||a.isMulticastAddress())throw new IOException();
            HttpURLConnection c=(HttpURLConnection)u.openConnection();
            try{
                c.setInstanceFollowRedirects(false);c.setConnectTimeout(6500);c.setReadTimeout(8500);
                c.setRequestProperty("User-Agent",ua);c.setRequestProperty("Referer","https://"+from.getAuthority()+"/");
                c.setRequestProperty("Accept","image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8");
                if(u.getAuthority().equalsIgnoreCase(from.getAuthority())){
                    String cookie=cookies.getCookie(u.toString());if(cookie!=null)c.setRequestProperty("Cookie",cookie);
                }
                int code=c.getResponseCode();
                if(code>=300&&code<400&&c.getHeaderField("Location")!=null){
                    u=new URL(u,c.getHeaderField("Location"));continue;
                }
                if(code==404||code==410)throw new FileNotFoundException("HTTP "+code);
                if(code!=200||c.getContentLengthLong()>max)throw new IOException("HTTP "+code);
                try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(output)){
                    byte[] b=new byte[32768];int n;
                    while((n=in.read(b))!=-1){max-=n;if(cancel||Thread.currentThread().isInterrupted()||max<0)throw new IOException();out.write(b,0,n);}
                }
                if(imageMime(output)==null)throw new IOException();
                return;
            }finally{c.disconnect();}
        }
        throw new IOException();
    }
    void downloadWithRetry(String address,String page,String ua,File output,long max)throws IOException{
        IOException last=null;
        long[] waits={350,1100};
        for(int attempt=0;attempt<=waits.length;attempt++){
            try{download(address,page,ua,output,max);return;}
            catch(FileNotFoundException dead){
                // Zhihu CDN fallback: _r.jpg -> _1440w.jpg -> _720w.jpg
                if(address.contains("zhimg.com")&&address.contains("_r.")){
                    for(String alt:new String[]{"_1440w.","_720w."}){
                        try{download(address.replace("_r.",alt),page,ua,output,max);return;}catch(IOException ignored){}
                    }
                }
                throw dead;
            }catch(IOException err){
                last=err;
                if(cancel||Thread.currentThread().isInterrupted()||attempt==waits.length)throw err;
                try{Thread.sleep(waits[attempt]);}catch(InterruptedException ie){Thread.currentThread().interrupt();throw err;}
            }
        }
        if(last!=null)throw last;
    }
    static String tagSvgImages(File d,String html){
        Matcher m=Pattern.compile("<img\\b[^>]*\\bsrc=\"(i[0-9]+)\"[^>]*>",Pattern.CASE_INSENSITIVE).matcher(html);
        StringBuffer sb=new StringBuffer(html.length());
        while(m.find()){
            String tag=m.group(0),name=m.group(1);
            if("image/svg+xml".equals(imageMime(new File(d,name)))&&!tag.contains("leaf-svg")){
                tag=tag.replaceFirst("(?i)<img\\b","<img class=\"leaf-svg\"");
            }
            m.appendReplacement(sb,Matcher.quoteReplacement(tag));
        }
        m.appendTail(sb);
        return sb.toString();
    }
    static final Pattern EDIT_DATE_RE=Pattern.compile("(?:最后)?(?:编辑|修改|更新)(?:于|时间)?\\s*[:：]?\\s*(\\d{4})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?");
    static final Pattern PUB_DATE_RE=Pattern.compile("(?:发布|发表|创建|写|创作)(?:于|时间)?\\s*[:：]?\\s*(\\d{4})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?");
    static final Pattern YMD_RE=Pattern.compile("(\\d{4})[-/.年](\\d{1,2})[-/.月](\\d{1,2})日?");
    static String normYmd(String s){
        if(s==null||s.trim().isEmpty())return "";
        Matcher m=YMD_RE.matcher(s);
        if(!m.find())return "";
        int y=Integer.parseInt(m.group(1)),mo=Integer.parseInt(m.group(2)),da=Integer.parseInt(m.group(3));
        if(y<1995||y>2099||mo<1||mo>12||da<1||da>31)return "";
        return String.format(Locale.ROOT,"%04d-%02d-%02d",y,mo,da);
    }
    static String originalDate(JSONObject m,String bodyHtml){
        if(m!=null){
            String ed=normYmd(m.optString("edited"));
            if(!ed.isEmpty())return "编辑于 "+ed;
            String pub=normYmd(m.optString("published"));
            if(!pub.isEmpty())return "发布于 "+pub;
            if("使用指南".equals(m.optString("date")))return "使用指南";
        }
        if(bodyHtml!=null&&!bodyHtml.isEmpty()){
            String slice=bodyHtml.length()<=2400?bodyHtml:bodyHtml.substring(0,1200)+" "+bodyHtml.substring(bodyHtml.length()-1200);
            String plain=slice.replaceAll("<[^>]+>"," ");
            Matcher em=EDIT_DATE_RE.matcher(plain);
            if(em.find()){
                String d=normYmd(em.group(1)+"-"+em.group(2)+"-"+em.group(3));
                if(!d.isEmpty())return "编辑于 "+d;
            }
            Matcher pm=PUB_DATE_RE.matcher(plain);
            if(pm.find()){
                String d=normYmd(pm.group(1)+"-"+pm.group(2)+"-"+pm.group(3));
                if(!d.isEmpty())return "发布于 "+d;
            }
        }
        return "";
    }
    static String escape(String s){return TextUtils.htmlEncode(s);}
    void open(File d){
        try{
            JSONObject m=new JSONObject(read(new File(d,"meta")));
            String rawBody=read(new File(d,"body"));
            String origDate=originalDate(m,rawBody);
            String info=m.optString("source")+(origDate.isEmpty()?"":"   "+origDate);
            if(m.optInt("missing")>0)info+="  ·  "+m.optInt("missing")+" 张图未保存";
            String html=asset("read.html").replace("{{KEY}}",UUID.randomUUID().toString())
                .replace("{{JS}}",asset("outline.js")+"\n"+asset("notes.js")).replace("{{INFO}}",escape(info).replace("{","&#123;"))
                .replace("<article id=\"article\">",m.optBoolean(ManduMarks.EXCERPTS)?"<article id=\"article\" data-excerpt>":"<article id=\"article\">")
                .replace("{{TITLE}}",escape(title(m,d.getName())).replace("{","&#123;"))
                .replace("{{HTML}}",tagSvgImages(d,rawBody));
            byte[] page=html.getBytes(StandardCharsets.UTF_8);
            reset();reading=d.getName();immersive(getWindow());screen.requestApplyInsets();
            WebView v=makeWeb();
            boolean jumpFromMarks=jumpIndex>=0&&d.getName().equals(jumpId);
            reviewingNote=jumpFromMarks;
            if(!jumpFromMarks)prefs.edit().putLong("seen"+reading,System.currentTimeMillis()).apply();
            v.addJavascriptInterface(new NoteBridge(reading),"LeafNotes");
            v.getSettings().setDomStorageEnabled(true);v.getSettings().setTextZoom(100);
            v.getSettings().setBuiltInZoomControls(false);
            readerLayout(v,d,m);
            int pos=prefs.getInt("scroll"+reading,0);
            v.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest req){
                    String link=req.getUrl().toString();
                    if(req.isForMainFrame()&&valid(link)&&!link.startsWith(OFFLINE))w.post(()->{
                        if(web==w)dialogBuilder().setTitle("打开网页").setMessage(link).setPositiveButton("打开",(a,k)->browse(link)).setNegativeButton("取消",null).show();
                    });
                    return true;
                }
                @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest req){
                    String url=req.getUrl().toString();
                    if(url.equals(OFFLINE+"Regular.ttf")||url.equals(OFFLINE+"Bold.ttf")||url.equals(OFFLINE+"math.js")){
                        try{return new WebResourceResponse(url.endsWith("js")?"application/javascript":"font/ttf",null,getAssets().open(url.substring(OFFLINE.length())));}catch(Exception ignored){}
                    }
                    if(url.startsWith(OFFLINE+"custom-font/")){
                        String rest=url.substring((OFFLINE+"custom-font/").length());
                        int q=rest.indexOf('?');if(q>=0)rest=rest.substring(0,q);
                        String fname=Uri.decode(rest);
                        if(!fname.isEmpty()&&!fname.contains("/")&&!fname.contains("\\")&&!fname.contains("..")){
                            File ff=new File(fontsDir(),fname);
                            if(ff.isFile())try{return new WebResourceResponse(fontMime(fname),null,new FileInputStream(ff));}catch(IOException ignored){}
                        }
                    }
                    if(url.equals(OFFLINE))return new WebResourceResponse("text/html","UTF-8",new ByteArrayInputStream(page));
                    if(url.startsWith(OFFLINE)&&url.substring(OFFLINE.length()).matches("i[0-9]+")){
                        File f=new File(d,url.substring(OFFLINE.length()));
                        String mime=imageMime(f);
                        if(mime!=null)try{return new WebResourceResponse(mime,mime.contains("svg")?"UTF-8":null,new FileInputStream(f));}catch(IOException ignored){}
                    }
                    return new WebResourceResponse("text/plain","UTF-8",null);
                }
                @Override public void onPageFinished(WebView w,String url){
                    if(web!=w)return;
                    theme(w);w.evaluateJavascript("window.initNotes&&window.initNotes("+JSONObject.quote(field("marks",d.getName()))+")",null);
                    w.evaluateJavascript("window.initOutline("+JSONObject.quote(field("outline",d.getName()))+")",null);
                    if(jumpIndex>=0&&d.getName().equals(jumpId)){
                        int index=jumpIndex;jumpIndex=-1;
                        w.evaluateJavascript("window.focusNote("+index+")",null);
                        return;
                    }
                    if(m.optBoolean(ManduMarks.EXCERPTS))w.evaluateJavascript("window.showNotes()",null);
                    String spot=field("spot",d.getName());
                    if(!spot.isEmpty())w.evaluateJavascript("window.restoreSpot("+JSONObject.quote(spot)+")",null);
                    else if(pos>0)w.evaluateJavascript("if(window.restorePosition)restorePosition("+pos+", "+getResources().getDisplayMetrics().density+")",null);
                }
            });
            v.loadUrl(OFFLINE);
        }catch(Exception e){note("无法打开本地文章");home();}
    }
    File current;
    JSONObject meta;
    LinearLayout readerBottom;
    ImageView back;
    FrameLayout readingFrame;
    int markFilter=0,jumpIndex=-1;
    String jumpId="";
    boolean reviewingNote;
    final String[] markFilters={"全部标注","有笔记","高亮","划线","书签","黄色","绿色","蓝色","粉色","橙色","青色"};
    void filterMarks(){menu("筛选标注",markFilters,k->{markFilter=k;offset=0;home();});}
    static class Clip{
        File file;String title;JSONObject n;int index,rawIndex;long time;
    }
    void markFeed(ListView view){
        final int kind=markFilter, filterMode=mode;
        final String filterCategory=category,filterTag=tag;
        final List<String> qTerms=Search.terms(query);
        worker.execute(()->{
            List<Clip> clips=new ArrayList<>();
            for(File f:items())try{
                String id=f.getName();
                if(!contains("cat",id,filterCategory)||!contains("tag",id,filterTag))continue;
                String raw=field("marks",id);if(raw.isEmpty())continue;
                JSONObject metaObj=metaCache.get(f).meta();
                if(!matchesMode(filterMode,id,metaObj,raw))continue;
                JSONArray a=new JSONArray(raw);String title=title(metaObj,id);
                int activeIdx=0;
                for(int i=0;i<a.length();i++){
                    JSONObject n=a.optJSONObject(i);if(n==null||n.optBoolean("deleted"))continue;
                    int curActive=activeIdx++;
                    boolean book=n.optBoolean("bookmark"),line=n.optBoolean("under");
                    if(kind==1&&n.optString("memo").trim().isEmpty()||kind==2&&(line||book)||kind==3&&!line||kind==4&&!book||kind>=5&&(book||n.optInt("color")!=kind-5))continue;
                    if(!qTerms.isEmpty()&&!Search.matchesAll(title+" "+n.optString("text")+" "+n.optString("memo"),qTerms))continue;
                    Clip c=new Clip();c.file=f;c.title=title;c.index=curActive;c.rawIndex=i;c.n=n;c.time=n.optLong("time",f.lastModified());clips.add(c);
                }
            }catch(Exception ignored){}
            clips.sort((a,b)->Long.compare(b.time,a.time));
            runOnUiThread(()->{
                if(listing!=view||isDestroyed())return;
                view.setAdapter(new BaseAdapter(){
                    public int getCount(){return Math.max(1,clips.size());}
                    public Object getItem(int i){return clips.isEmpty()?null:clips.get(i);}
                    public long getItemId(int i){return i;}
                    public View getView(int i,View old,ViewGroup parent){
                        if(clips.isEmpty()){TextView t=label(kind==0&&qTerms.isEmpty()?"长按正文即可添加标注":"没有匹配的标注",15,MUTED,false);t.setGravity(Gravity.CENTER);pad(t,18,76);return t;}
                        return clipRow(clips.get(i));
                    }
                });marksPlace.restore(view,shownScope);
            });
        });
    }
    View clipRow(Clip c){
        LinearLayout wrap=stack(false),row=stack(false),head=stack(true);pad(row,16,13);
        pressable(row,0);
        JSONObject n=c.n;boolean book=n.optBoolean("bookmark");
        head.addView(icon(book?"bookmark":"file","来源",13,MUTED,null));
        TextView t=label(" "+c.title,13,MUTED,false);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);stretch(head,t);
        head.addView(label(" "+new SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(new Date(c.time)),12,MUTED,false));row.addView(head);
        int[] colors=dark?new int[]{0xff56511b,0xff1c4832,0xff203b56,0xff5d2a38,0xff603912,0xff18454b}:new int[]{0xfffff2aa,0xffc8efd8,0xffcfe5ff,0xffffd9e0,0xffffdfb8,0xffc4edf0};
        int color=colors[Math.max(0,Math.min(5,n.optInt("color")))];
        TextView quote=label(n.optString("text"),15,INK,false);quote.setLineSpacing(0,1.25f);pad(quote,8,8);
        String background=n.optString("bgColor"),foreground=n.optString("textColor");
        boolean bare=n.has("manduId")&&background.isEmpty()&&foreground.isEmpty()&&n.optString("sourceColor").isEmpty()&&!n.optBoolean("under");
        // 慢读 colours are chosen for white paper. At night the swatches of the theme stay readable.
        if(n.has("manduId")&&!dark){
            color=background.isEmpty()?(n.optString("sourceColor").isEmpty()||n.optBoolean("under")?SURFACE:color):rgba(background,color);
            quote.setTextColor(rgba(foreground,INK));
        }else if(bare)color=SURFACE;
        if(n.optBoolean("under")||bare)quote.setPaintFlags(quote.getPaintFlags()|Paint.UNDERLINE_TEXT_FLAG);
        quote.setBackground(shape(book?SURFACE:color,8));
        LinearLayout.LayoutParams qp=new LinearLayout.LayoutParams(MATCH,WRAP);qp.topMargin=dp(9);row.addView(quote,qp);
        String memo=n.optString("memo").trim();
        if(!memo.isEmpty()){
            LinearLayout box=stack(true);
            TextView m=label(memo,14,INK,false);pad(m,0,4);stretch(box,m);
            LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(MATCH,WRAP);mp.topMargin=dp(7);row.addView(box,mp);
        }
        row.setOnClickListener(v->{offset=listing.getFirstVisiblePosition();jumpId=c.file.getName();jumpIndex=c.index;open(c.file);});
        row.setOnLongClickListener(v->{menu("标注",new String[]{"复制摘录","编辑笔记","删除标注"},k->{
            if(k==0){((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("摘录",n.optString("text")));note("已复制");}
            if(k==1)edit("编辑笔记",memo,"写下想法",false,s->changeClip(c,s));
            if(k==2)dialogBuilder().setMessage("删除这条标注及笔记？").setPositiveButton("删除",(d,j)->changeClip(c,null)).setNegativeButton("取消",null).show();
        });return true;});
        wrap.addView(row);wrap.addView(rule(),MATCH,1);return wrap;
    }
    static int rgba(String hex,int fallback){
        if(!hex.matches("[a-fA-F0-9]{6}([a-fA-F0-9]{2})?"))return fallback;
        return Color.parseColor(hex.length()==6?"#"+hex:"#"+hex.substring(6)+hex.substring(0,6));
    }
    void changeClip(Clip c,String memo){
        if(lanJob!=null&&lanJob.isApplying()){note("正在合并同步结果，请稍候");return;}
        try{
            String id=c.file.getName();JSONArray a=new JSONArray(field("marks",id));
            JSONObject cur=a.getJSONObject(c.rawIndex);
            if(!cur.toString().equals(c.n.toString()))throw new JSONException("changed");
            long now=System.currentTimeMillis();
            if(memo==null){
                String noteId=cur.optString("id","");
                String manduId=cur.optString("manduId","");
                if(!noteId.isEmpty()||!manduId.isEmpty()){
                    JSONObject tomb=new JSONObject().put("id",noteId.isEmpty()?"m:"+manduId:noteId).put("deleted",true).put("deletedAt",now);
                    if(!manduId.isEmpty())tomb.put("manduId",manduId);
                    a.put(c.rawIndex,tomb);
                }else a.remove(c.rawIndex);
            }else{
                if(cur.optString("id","").isEmpty())cur.put("id","n"+Long.toString(now,36)+UUID.randomUUID().toString().substring(0,6));
                cur.put("memo",memo).put("updatedAt",now);
            }
            if(!putHeavy("marks",id,a.toString()))throw new IOException("save");
            offset=listing.getFirstVisiblePosition();home();
        }catch(Exception e){note("标注已变化或保存失败，请刷新后重试");}
    }
    android.speech.tts.TextToSpeech voice;
    void stopVoice(){
        if(voice!=null){voice.stop();voice.shutdown();voice=null;}
    }
    void readAloud(){
        if(voice!=null){stopVoice();readerActions();return;}
        final WebView owner=web;
        owner.evaluateJavascript("document.getElementById('article').innerText",raw->{
            if(owner!=web||voice!=null)return;
            try{
                String text=new JSONArray("["+raw+"]").getString(0);
                if(text.trim().isEmpty()){note("没有可朗读的正文");return;}
                final android.speech.tts.TextToSpeech[] ref=new android.speech.tts.TextToSpeech[1];
                ref[0]=voice=new android.speech.tts.TextToSpeech(this,status->screen.post(()->{
                    if(owner!=web||voice!=ref[0])return;
                    if(status!=0||voice.setLanguage(Locale.SIMPLIFIED_CHINESE)<0){stopVoice();readerActions();note("请在系统语音设置中安装中文语音引擎");return;}
                    voice.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener(){
                        public void onStart(String id){}
                        public void onDone(String id){if("end".equals(id))finishVoice(false);}
                        public void onError(String id){finishVoice(true);}
                        void finishVoice(boolean error){screen.post(()->{
                            if(voice==ref[0]){stopVoice();readerActions();if(error)note("朗读失败，请检查中文语音引擎");}
                        });}
                    });
                    for(int a=0;a<text.length();){
                        int b=Math.min(text.length(),a+1800);
                        if(b<text.length()){
                            int stop=Math.max(text.lastIndexOf('。',b-1),text.lastIndexOf('\n',b-1));
                            if(stop>a+400)b=stop+1;
                            if(Character.isHighSurrogate(text.charAt(b-1)))b--;
                        }
                        if(voice.speak(text.substring(a,b),1,null,b==text.length()?"end":"part"+a)<0){stopVoice();note("无法启动朗读");break;}
                        a=b;
                    }
                    readerActions();
                }));readerActions();
            }catch(Exception ex){note("无法启动朗读");}
        });
    }
    void findText(){
        edit("文章内查找","","查找内容",true,s->{
            if(s.isEmpty())return;
            WebView v=web;v.findAllAsync(s);
            AlertDialog dlg=dialogBuilder().setTitle(s).setPositiveButton("下一处",null).setNeutralButton("上一处",null).setNegativeButton("关闭",null)
                .setOnDismissListener(x->{if(web==v)v.clearMatches();}).create();
            dlg.getWindow().setGravity(Gravity.BOTTOM);dlg.getWindow().setDimAmount(0);dlg.show();
            dlg.getButton(-1).setOnClickListener(x->v.findNext(true));dlg.getButton(-3).setOnClickListener(x->v.findNext(false));
        });
    }
    int[] buttonOrder(){
        int[] order=new int[16];for(int i=0;i<16;i++)order[i]=i;
        try{
            JSONArray a=new JSONArray(field("bar",""));Set<Integer> seen=new HashSet<>();
            int[] test=order.clone();
            for(int i=0;i<16;i++){int n=a.getInt(i);if(n<0||n>=16||!seen.add(n)||i==5&&n!=5)return order;test[i]=n;}
            return test;
        }catch(Exception e){return order;}
    }
    void arrange(String[] labels,int[] order){
        String[] opts=new String[17];for(int i=0;i<16;i++)opts[i]=(i+1)+"   "+labels[order[i]];
        opts[16]="恢复默认顺序";opts[5]="更多菜单（固定）";
        menu("选择要移动的按钮",opts,i->{
            if(i==16){prefs.edit().remove("bar").apply();readerActions();return;}
            if(i==5){note("更多菜单固定在首行右侧");return;}
            menu("与哪个按钮交换？",Arrays.copyOf(opts,16),j->{
                if(j==5){note("更多菜单固定在首行右侧");return;}
                int temp=order[i];order[i]=order[j];order[j]=temp;
                JSONArray a=new JSONArray();for(int n:order)a.put(n);
                prefs.edit().putString("bar",a.toString()).apply();readerActions();
            });
        });
    }
    void readerActions(){
        if(readerBottom==null)return;
        File d=current;JSONObject m=meta;String id=d.getName();
        boolean star=flag("star",id),done=flag("done",id);
        String[] labels={"原网页","标注列表",star?"已收藏":"收藏",done?"标为待读":"标为已读","修改标题",expanded?"收起菜单":"更多菜单","修改内容","撰写摘要",voice==null?"朗读文章":"停止朗读","搜索","字体排版","颜色主题","导出文章","阅读模式","调整菜单","回收文章"};
        String[] keys={"globe","list",star?"bookmark":"save",done?"check":"read","title","dots","pen","file","headset","search","text","palette","export","screen","tune","trash"};
        int[] order=buttonOrder();
        Runnable[] tasks={
            ()->{if(m.optString("url").isEmpty())note("本地示例没有原网页");else browse(m.optString("url"));},
            ()->web.evaluateJavascript("window.showNotes()",null),()->flip("star",id),()->flip("done",id),()->changeTitle(d,m),
            ()->{expanded=!expanded;readerActions();},
            ()->web.evaluateJavascript("window.editArticle()",null),
            ()->edit("撰写摘要",field("summary",id),"记录文章要点",false,s->prefs.edit().putString("summary"+id,s).apply()),
            this::readAloud,this::findText,this::typography,this::appearanceMenu,()->exportMenu(d,m),
            ()->menu("阅读模式",new String[]{"文章目录","在此处加书签","切换原文与统一排版","切换翻页与滚动","分类、标签、分享与管理","重新选区替换正文","返回文章列表","进入全屏阅读",
                    flag("hideTabletList","")?"显示平板文章列表":"隐藏平板文章列表"},k->{
                if(k==5){if(m.optString("url").isEmpty())note("本地示例没有原网页");else{replaceId=id;browse(m.optString("url"));note("选区或点保存将原位替换正文，保留原标注与标签");}}
                else if(k==7)setReaderControls(false,true);
                else if(k==8){
                    prefs.edit().putBoolean("hideTabletList",!flag("hideTabletList","")).apply();
                    updateTabletPanel();
                }
                else if(k==4)options(d,m);else if(k==6)home();else web.evaluateJavascript("window."+new String[]{"showOutline","addBookmark","switchStyle","pageMode"}[k]+"()",null);
            }),()->arrange(labels,order),
            ()->dialogBuilder().setMessage("移入回收站？可从侧栏恢复。").setNegativeButton("取消",null).setPositiveButton("移入",(x,y)->{reset();trash(d);home();}).show()
        };
        readerBottom.removeAllViews();
        int h=getResources().getConfiguration().screenHeightDp<440?46:60;
        for(int j=0;j<(expanded?3:1);j++){
            LinearLayout row=stack(true);readerBottom.addView(row,MATCH,dp(h));
            for(int i=0;i<6;i++){
                if(j*6+i>=16){row.addView(new View(this),new LinearLayout.LayoutParams(0,MATCH,1));continue;}
                int k=order[j*6+i];
                barItem(row,keys[k],labels[k],true,k==15?0xffd43d3d:INK,()->{
                    if(k!=5&&expanded){expanded=false;readerActions();}
                    tasks[k].run();
                });
            }
        }
        back.setVisibility(readerBottom.getVisibility()==View.VISIBLE&&(expanded||web.getScrollY()<dp(8))?View.VISIBLE:View.GONE);
    }
    boolean readerControls;
    void updateTabletPanel(){
        if(sidePanel==null)return;
        int width=getResources().getConfiguration().screenWidthDp;
        sidePanel.getLayoutParams().width=dp(Math.max(220,Math.min(320,width/4)));
        sidePanel.setVisibility(readerControls&&width>=760&&!flag("hideTabletList","")?View.VISIBLE:View.GONE);
        sidePanel.requestLayout();
    }
    void setReaderControls(boolean visible,boolean remember){
        if(readerBottom==null||web==null||reading==null)return;
        readerControls=visible;
        if(remember)prefs.edit().putBoolean("readerControls",visible).apply();
        if(!visible&&expanded){expanded=false;readerActions();}
        readerBottom.setVisibility(visible?View.VISIBLE:View.GONE);
        back.setVisibility(visible?View.VISIBLE:View.GONE);
        updateTabletPanel();
        web.evaluateJavascript("window.readerChrome&&window.readerChrome("+visible+")",null);
        immersive(getWindow());
    }
    void readerLayout(WebView v,File d,JSONObject m){
        current=d;meta=m;
        readerControls=flag("readerControls","");
        readingFrame=new FrameLayout(this);readingFrame.addView(v,MATCH,MATCH);
        LinearLayout panes=stack(true),pane=stack(false),right=stack(false);
        screen.addView(panes,MATCH,MATCH);panes.addView(pane,dp(268),MATCH);tabletList(pane,v);
        panes.addView(right,new LinearLayout.LayoutParams(0,MATCH,1));stretch(right,readingFrame);
        back=button("back","返回",this::home);pad(back,9,9);back.setElevation(dp(3));
        overlay(readingFrame,back,38,38,Gravity.LEFT|Gravity.TOP,13,12);
        readerBottom=stack(false);readerBottom.setElevation(dp(4));right.addView(readerBottom,MATCH,WRAP);
        setReaderControls(readerControls,false);
        readerActions();theme(v);
        final boolean[] readerInteracted={false};
        v.setOnScrollChangeListener((x,l,t,ol,ot)->{
            int max=Math.round(v.getContentHeight()*getResources().getDisplayMetrics().density)-v.getHeight();
            if(!reviewingNote&&max>0&&t!=ot){
                SharedPreferences.Editor progress=prefs.edit()
                    .putInt("pct"+d.getName(),Math.min(100,Math.round(t*100f/max)));
                if(readerInteracted[0])progress.putLong("progressAt"+d.getName(),System.currentTimeMillis());
                progress.apply();
            }
        });
        v.setOnTouchListener((view,e)->{
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN)readerInteracted[0]=true;
            return false;
        });
    }
    File fontsDir(){File f=new File(getFilesDir(),"fonts");f.mkdirs();return f;}
    static String fontMime(String name){
        String lo=name.toLowerCase(Locale.ROOT);
        if(lo.endsWith(".otf"))return "font/otf";
        if(lo.endsWith(".woff2"))return "font/woff2";
        if(lo.endsWith(".woff"))return "font/woff";
        if(lo.endsWith(".ttc"))return "font/collection";
        return "font/ttf";
    }
    static String displayFontName(String fileName){
        return fileName.replaceFirst("(?i)\\.(ttf|otf|ttc|woff2?)$","");
    }
    static boolean isSupportedFontExt(String name){
        return name!=null&&name.toLowerCase(Locale.ROOT).matches(".*\\.(ttf|otf|ttc|woff2?)");
    }
    static boolean validFontHeader(byte[] head,int len){
        if(len<4)return false;
        int b0=head[0]&0xff,b1=head[1]&0xff,b2=head[2]&0xff,b3=head[3]&0xff;
        if(b0==0x00&&b1==0x01&&b2==0x00&&b3==0x00)return true; // TTF
        String sig=new String(head,0,4,StandardCharsets.US_ASCII);
        return sig.equals("OTTO")||sig.equals("true")||sig.equals("ttcf")||sig.equals("wOFF")||sig.equals("wOF2");
    }
    List<File> customFonts(){
        File[] list=fontsDir().listFiles(f->f.isFile()&&isSupportedFontExt(f.getName()));
        List<File> out=new ArrayList<>();
        if(list!=null){Arrays.sort(list,Comparator.comparing(File::getName,String.CASE_INSENSITIVE_ORDER));Collections.addAll(out,list);}
        return out;
    }
    int readerFont(){
        int f=prefs.contains("font")?prefs.getInt("font",0):(flag("sans","")?1:0);
        if(f==3){
            String cf=prefs.getString("customFont","");
            if(cf.isEmpty()||!new File(fontsDir(),cf).isFile())return 0;
        }
        return f;
    }
    String currentFontLabel(){
        int f=readerFont();
        if(f==1)return "系统黑体";
        if(f==2)return "系统衬线";
        if(f==3)return displayFontName(prefs.getString("customFont",""));
        return "思源宋体「默认」";
    }
    Runnable refreshTypographyUi;
    void pickFontDialog(){
        List<File> imported=customFonts();
        int cur=readerFont();
        String curCustom=prefs.getString("customFont","");
        ArrayList<String> labels=new ArrayList<>();
        labels.add((cur==0?"✓  ":"")+"思源宋体「默认」");
        labels.add((cur==1?"✓  ":"")+"系统黑体");
        labels.add((cur==2?"✓  ":"")+"系统衬线");
        for(File f:imported){
            boolean on=cur==3&&f.getName().equals(curCustom);
            labels.add((on?"✓  ":"")+displayFontName(f.getName()));
        }
        AlertDialog.Builder b=dialogBuilder().setTitle("选择字体").setItems(labels.toArray(new String[0]),(d,i)->{
            if(i<3)prefs.edit().putInt("font",i).putBoolean("sans",i==1).apply();
            else prefs.edit().putInt("font",3).putString("customFont",imported.get(i-3).getName()).putBoolean("sans",false).apply();
            if(reading!=null&&web!=null)theme(web);
            if(refreshTypographyUi!=null)refreshTypographyUi.run();
        }).setPositiveButton("导入本地字体",(d,k)->filePicker(IMPORT_FONT,"","*/*")).setNegativeButton("取消",null);
        if(!imported.isEmpty()){
            b.setNeutralButton("删除已导入",(d,k)->{
                String[] names=new String[imported.size()];
                for(int i=0;i<imported.size();i++)names[i]=displayFontName(imported.get(i).getName());
                menu("删除已导入字体",names,idx->{
                    File target=imported.get(idx);
                    target.delete();
                    if(target.getName().equals(prefs.getString("customFont",""))){
                        prefs.edit().putInt("font",0).remove("customFont").apply();
                        if(reading!=null&&web!=null)theme(web);
                    }
                    if(refreshTypographyUi!=null)refreshTypographyUi.run();
                    note("已删除字体 "+names[idx]);
                });
            });
        }
        b.show();
    }
    void importFontFromUri(Uri uri){
        worker.execute(()->{
            String name=null;
            try(android.database.Cursor c=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
                if(c!=null&&c.moveToFirst())name=c.getString(0);
            }catch(Exception ignored){}
            if(name==null||name.trim().isEmpty())name=uri.getLastPathSegment();
            if(name!=null)name=name.replaceAll(".*[/\\\\]","").trim();
            if(!isSupportedFontExt(name)){
                runOnUiThread(()->note("请选择 .ttf / .otf / .ttc / .woff2 字体文件"));
                return;
            }
            String safe=name.replaceAll("[/\\\\:?*\"<>|]","_");
            File dir=fontsDir();
            File tmp=new File(dir,"tmp-"+UUID.randomUUID());
            File dest=new File(dir,safe);
            try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(tmp)){
                if(in==null)throw new IOException("无法读取所选字体");
                byte[] buf=new byte[8192];
                int n=in.read(buf);
                if(n<4||!validFontHeader(buf,n))throw new IOException("文件不是有效的字体格式");
                long total=n;
                out.write(buf,0,n);
                while((n=in.read(buf))!=-1){
                    total+=n;
                    if(total>(64L<<20))throw new IOException("字体文件超过 64 MB 限制");
                    out.write(buf,0,n);
                }
            }catch(Exception ex){
                tmp.delete();
                String msg=ex.getMessage();
                runOnUiThread(()->note(msg!=null&&!msg.isEmpty()?msg:"字体导入失败"));
                return;
            }
            if(dest.exists())dest.delete();
            if(!tmp.renameTo(dest)){tmp.delete();runOnUiThread(()->note("保存字体文件失败"));return;}
            prefs.edit().putInt("font",3).putString("customFont",safe).putBoolean("sans",false).apply();
            runOnUiThread(()->{
                if(isDestroyed())return;
                if(reading!=null&&web!=null)theme(web);
                if(refreshTypographyUi!=null)refreshTypographyUi.run();
                note("已导入字体："+displayFontName(safe));
            });
        });
    }
    void resetTypography(){
        prefs.edit().remove("paper").remove("size").remove("lh").remove("para").remove("letter")
            .remove("margin").remove("tabletWidth").remove("font").remove("customFont").remove("sans")
            .remove("weight").remove("align").remove("indent").apply();
        if(reading!=null&&web!=null)theme(web);
        note("已恢复默认排版（思源宋体）");
    }
    View circleStepBtn(String symbol,Runnable click){
        TextView btn=label(symbol,16,INK,false);btn.setGravity(Gravity.CENTER);
        GradientDrawable ring=shape(Color.TRANSPARENT,15);ring.setStroke(dp(1),dark?0xff3d3d3d:0xffdcdcdc);
        btn.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(dark?0x22ffffff:0x16000000),ring,shape(Color.WHITE,15)));
        btn.setOnClickListener(v->click.run());
        return btn;
    }
    Runnable seek(LinearLayout panel,String name,String key,int min,int max,int def,java.util.function.IntFunction<String> fmt){
        LinearLayout head=stack(true);head.setPadding(0,dp(10),0,dp(3));
        TextView title=label(name,14,INK,false);stretch(head,title);
        TextView val=label(fmt.apply(prefs.getInt(key,def)),13,MUTED,false);head.addView(val);
        panel.addView(head);
        LinearLayout row=stack(true);
        SeekBar b=new SeekBar(this);b.setMax(max-min);
        android.content.res.ColorStateList tint=android.content.res.ColorStateList.valueOf(INK);
        b.setProgressTintList(tint);b.setThumbTintList(tint);
        b.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(dark?0xff3a3a3a:0xffe2e2e2));
        final boolean[] syncing={false};
        Runnable applyStep=()->{
            int cur=prefs.getInt(key,def);
            syncing[0]=true;b.setProgress(Math.max(0,Math.min(max-min,cur-min)));syncing[0]=false;
            val.setText(fmt.apply(cur));
        };
        java.util.function.IntConsumer bump=delta->{
            int next=Math.max(min,Math.min(max,prefs.getInt(key,def)+delta));
            prefs.edit().putInt(key,next).apply();applyStep.run();
            if(reading!=null&&web!=null)theme(web);
        };
        row.addView(circleStepBtn("−",()->bump.accept(-1)),dp(30),dp(30));
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int value,boolean user){
                if(syncing[0])return;
                int v=value+min;prefs.edit().putInt(key,v).apply();val.setText(fmt.apply(v));
                if(reading!=null&&web!=null)theme(web);
            }
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
        });
        stretch(row,b);
        row.addView(circleStepBtn("＋",()->bump.accept(1)),dp(30),dp(30));
        panel.addView(row,MATCH,dp(38));
        applyStep.run();
        return applyStep;
    }
    Runnable chips(LinearLayout panel,String titleText,String[] items,java.util.function.IntSupplier current,java.util.function.IntConsumer pick){
        LinearLayout row=stack(true);row.setPadding(0,dp(10),0,dp(4));
        TextView labelView=label(titleText,14,INK,false);
        row.addView(labelView,dp(52),WRAP);
        LinearLayout group=stack(true);group.setBackground(shape(SURFACE,12));group.setPadding(dp(3),dp(3),dp(3),dp(3));
        TextView[] btns=new TextView[items.length];
        Runnable sync=()->{
            int cur=current.getAsInt();
            for(int i=0;i<items.length;i++){
                boolean on=i==cur;
                btns[i].setTextColor(on?(dark?0xff141414:Color.WHITE):INK);
                btns[i].setTypeface(prefs.getBoolean("system",false)?(on?Typeface.DEFAULT_BOLD:Typeface.DEFAULT):(on?bold:regular));
                btns[i].setBackground(on?shape(dark?0xffe0e0e0:0xff242424,9):null);
            }
        };
        for(int i=0;i<items.length;i++){
            int idx=i;
            TextView t=label(items[i],13,INK,false);t.setGravity(Gravity.CENTER);t.setSingleLine();
            t.setPadding(dp(6),dp(7),dp(6),dp(7));
            t.setOnClickListener(v->{pick.accept(idx);sync.run();if(reading!=null&&web!=null)theme(web);});
            btns[i]=t;
            group.addView(t,new LinearLayout.LayoutParams(0,WRAP,1));
        }
        stretch(row,group);panel.addView(row,MATCH,WRAP);
        sync.run();
        return sync;
    }
    int typographyTab=0;
    void typography(){
        Dialog dlg=new Dialog(this,dark?android.R.style.Theme_Material_Dialog_NoActionBar:android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        Window w=dlg.getWindow();w.setBackgroundDrawable(shape(Color.TRANSPARENT,0));w.setGravity(Gravity.BOTTOM);w.setDimAmount(.14f);
        LinearLayout sheet=stack(false);GradientDrawable bg=shape(PAPER,0);
        float r=dp(20);bg.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});sheet.setBackground(bg);
        View grip=new View(this);grip.setBackground(shape(dark?0xff3c3c3c:0xffdcdcdc,4));
        LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(dp(42),dp(4));gp.gravity=Gravity.CENTER_HORIZONTAL;gp.topMargin=dp(8);sheet.addView(grip,gp);

        List<Runnable> syncAll=new ArrayList<>();
        FrameLayout header=new FrameLayout(this);
        TextView heading=label("排版设置",17,INK,true);heading.setGravity(Gravity.CENTER);
        header.addView(heading,new FrameLayout.LayoutParams(WRAP,WRAP,Gravity.CENTER));
        TextView resetBtn=label("恢复默认",13,MUTED,true);resetBtn.setPadding(dp(12),dp(7),dp(12),dp(7));pressable(resetBtn,14);
        resetBtn.setOnClickListener(v->{resetTypography();for(Runnable fn:syncAll)fn.run();});
        FrameLayout.LayoutParams rp=new FrameLayout.LayoutParams(WRAP,WRAP,Gravity.END|Gravity.CENTER_VERTICAL);rp.rightMargin=dp(10);
        header.addView(resetBtn,rp);
        sheet.addView(header,MATCH,dp(44));sheet.addView(rule(),MATCH,1);

        // Tab 0: 字体
        LinearLayout fontTab=stack(false);fontTab.setPadding(dp(20),dp(6),dp(20),dp(14));
        LinearLayout fontRow=stack(true);fontRow.setPadding(0,dp(10),0,dp(10));pressable(fontRow,10);
        fontRow.addView(icon("text","字体",22,INK,null));
        LinearLayout fontTxt=stack(false);fontTxt.setPadding(dp(14),0,dp(8),0);
        fontTxt.addView(label("字体",14,INK,false));
        TextView fontVal=label(currentFontLabel(),13,MUTED,false);fontVal.setPadding(0,dp(3),0,0);
        fontTxt.addView(fontVal);
        stretch(fontRow,fontTxt);
        ImageView importBtn=icon("folder","导入本地字体",40,INK,()->filePicker(IMPORT_FONT,"","*/*"));pad(importBtn,9,9);pressable(importBtn,20,SURFACE);
        fontRow.addView(importBtn);
        fontRow.setOnClickListener(v->pickFontDialog());
        syncAll.add(()->fontVal.setText(currentFontLabel()));
        fontTab.addView(fontRow);fontTab.addView(rule(),MATCH,1);

        syncAll.add(seek(fontTab,"字体大小","size",14,32,20,v->v+" px"));
        syncAll.add(seek(fontTab,"行高","lh",125,230,162,v->String.format(Locale.ROOT,"%.2f",v/100f)));
        syncAll.add(seek(fontTab,"字间距","letter",0,16,0,v->v==0?"默认":String.format(Locale.ROOT,"+%.2f em",v/100f)));
        final int[] weights={400,500,600};
        syncAll.add(chips(fontTab,"字重",new String[]{"常规","适中","加粗"},()->{
            int cur=prefs.getInt("weight",400);return cur>=600?2:cur>=500?1:0;
        },i->prefs.edit().putInt("weight",weights[i]).apply()));

        // Tab 1: 页面
        LinearLayout pageTab=stack(false);pageTab.setPadding(dp(20),dp(12),dp(20),dp(14));
        LinearLayout colors=stack(true);
        int[] paperIdx={0,1,2,4,3};
        String[] titles={"纯白","暖纸","豆绿","素灰","夜间"};
        TextView[] swatches=new TextView[paperIdx.length];
        Runnable syncPapers=()->{
            int activePaper=dark?3:prefs.getInt("paper",0);
            if(activePaper==3&&!dark)activePaper=0;
            for(int i=0;i<paperIdx.length;i++){
                int pi=paperIdx[i];
                GradientDrawable g=shape(papers[pi],12);
                boolean on=pi==activePaper;
                g.setStroke(dp(on?2:1),on?(dark?0xffe0e0e0:0xff1a1a1a):(dark?0xff363636:0xffdddddd));
                swatches[i].setBackground(g);
            }
        };
        for(int i=0;i<paperIdx.length;i++){
            int pi=paperIdx[i];
            TextView b=label(titles[i],13,pi==3?Color.WHITE:0xff1a1a1a,true);
            b.setGravity(Gravity.CENTER);b.setPadding(0,dp(11),0,dp(11));
            b.setOnClickListener(v->{
                boolean wasDark=dark;
                if(pi==3)prefs.edit().putInt("appearance",2).apply();
                else prefs.edit().putInt("appearance",dark?1:appearance()).putInt("paper",pi).apply();
                repaint();if(reading!=null&&web!=null)theme(web);
                if(dark!=wasDark){dlg.dismiss();typography();return;}
                syncPapers.run();
            });
            swatches[i]=b;
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,WRAP,1);
            if(i>0)lp.leftMargin=dp(8);
            colors.addView(b,lp);
        }
        syncPapers.run();syncAll.add(syncPapers);
        pageTab.addView(colors);

        LinearLayout themeRow=stack(true);themeRow.setPadding(dp(2),dp(10),dp(2),dp(8));pressable(themeRow,10);
        stretch(themeRow,label("自动夜间与外观主题",14,INK,false));
        themeRow.addView(label("设置 ›",13,MUTED,false));
        themeRow.setOnClickListener(v->{dlg.dismiss();appearanceMenu();});
        pageTab.addView(themeRow);pageTab.addView(rule(),MATCH,1);

        syncAll.add(seek(pageTab,"段距","para",4,28,11,v->String.format(Locale.ROOT,"%.1f em",v/10f)));
        syncAll.add(seek(pageTab,"左右边距","margin",10,48,25,v->v+" px"));
        if(getResources().getConfiguration().smallestScreenWidthDp>=600)
            syncAll.add(seek(pageTab,"平板正文宽度","tabletWidth",600,1200,820,v->v+" px"));
        syncAll.add(chips(pageTab,"对齐",new String[]{"两端对齐","左对齐"},()->prefs.getInt("align",0)==1?1:0,
            i->prefs.edit().putInt("align",i).apply()));

        LinearLayout indentRow=stack(true);indentRow.setPadding(0,dp(10),0,dp(4));
        stretch(indentRow,label("首行缩进（两字符）",14,INK,false));
        Switch indentSw=new Switch(this);
        indentSw.setThumbTintList(new android.content.res.ColorStateList(
            new int[][]{{android.R.attr.state_checked},{}},
            new int[]{dark?0xff141414:Color.WHITE,dark?0xff8a8a8a:0xffbdbdbd}));
        indentSw.setTrackTintList(new android.content.res.ColorStateList(
            new int[][]{{android.R.attr.state_checked},{}},
            new int[]{dark?0xffe0e0e0:0xff242424,dark?0xff3a3a3a:0xffe2e2e2}));
        final boolean[] syncingSw={false};
        Runnable syncIndent=()->{syncingSw[0]=true;indentSw.setChecked(flag("indent",""));syncingSw[0]=false;};
        indentSw.setOnCheckedChangeListener((x,val)->{
            if(syncingSw[0])return;
            prefs.edit().putBoolean("indent",val).apply();
            if(reading!=null&&web!=null)theme(web);
        });
        syncIndent.run();syncAll.add(syncIndent);
        indentRow.addView(indentSw);
        pageTab.addView(indentRow);

        FrameLayout tabBody=new FrameLayout(this);
        tabBody.addView(fontTab,MATCH,WRAP);
        tabBody.addView(pageTab,MATCH,WRAP);
        ScrollView settingsScroll=new ScrollView(this);settingsScroll.addView(tabBody);
        sheet.addView(settingsScroll,new LinearLayout.LayoutParams(MATCH,WRAP,1f));

        // Bottom 2-tab switcher: 字体 | 页面
        LinearLayout tabsWrap=stack(false);tabsWrap.setPadding(dp(20),dp(8),dp(20),dp(14));
        LinearLayout tabs=stack(true);tabs.setBackground(shape(SURFACE,14));tabs.setPadding(dp(3),dp(3),dp(3),dp(3));
        TextView tFont=label("字体",14,INK,true),tPage=label("页面",14,MUTED,false);
        tFont.setGravity(Gravity.CENTER);tPage.setGravity(Gravity.CENTER);
        Runnable syncTabs=()->{
            boolean onFont=typographyTab==0;
            fontTab.setVisibility(onFont?View.VISIBLE:View.GONE);
            pageTab.setVisibility(onFont?View.GONE:View.VISIBLE);
            tFont.setTextColor(onFont?(dark?0xff141414:Color.WHITE):MUTED);
            tPage.setTextColor(onFont?MUTED:(dark?0xff141414:Color.WHITE));
            tFont.setBackground(onFont?shape(dark?0xffe0e0e0:0xff242424,11):null);
            tPage.setBackground(onFont?null:shape(dark?0xffe0e0e0:0xff242424,11));
            tFont.setTypeface(prefs.getBoolean("system",false)?(onFont?Typeface.DEFAULT_BOLD:Typeface.DEFAULT):(onFont?bold:regular));
            tPage.setTypeface(prefs.getBoolean("system",false)?(onFont?Typeface.DEFAULT:Typeface.DEFAULT_BOLD):(onFont?regular:bold));
        };
        tFont.setOnClickListener(v->{typographyTab=0;syncTabs.run();});
        tPage.setOnClickListener(v->{typographyTab=1;syncTabs.run();});
        tabs.addView(tFont,new LinearLayout.LayoutParams(0,dp(40),1));
        tabs.addView(tPage,new LinearLayout.LayoutParams(0,dp(40),1));
        tabsWrap.addView(tabs,MATCH,dp(46));
        sheet.addView(tabsWrap,MATCH,WRAP);
        syncTabs.run();

        refreshTypographyUi=()->{for(Runnable fn:syncAll)fn.run();};
        dlg.setOnDismissListener(d->{refreshTypographyUi=null;});
        dlg.setContentView(sheet);dlg.setCanceledOnTouchOutside(true);dlg.show();
        immersive(w);
        int maxH=(int)(getResources().getDisplayMetrics().heightPixels*.62);
        int sheetW=Math.min(dp(580),getResources().getDisplayMetrics().widthPixels);
        w.setLayout(sheetW,WRAP);
        sheet.post(()->{if(dlg.isShowing()&&sheet.getHeight()>maxH)w.setLayout(sheetW,maxH);});
    }
    int[] papers={0xffffffff,0xfff6eedb,0xffe4efe2,0xff161616,0xffeceeef};
    void theme(WebView v){
        boolean night=dark;int idx=prefs.getInt("paper",0);
        int bg=papers[night?3:(idx<0||idx>=papers.length||idx==3?0:idx)];
        String color=String.format(Locale.ROOT,"#%06x",bg&0xffffff);
        v.setBackgroundColor(bg);readerBottom.setBackgroundColor(bg);back.setBackground(shape(bg,24));back.setColorFilter(night?Color.WHITE:INK);
        immersive(getWindow());
        readerActions();
        int font=readerFont();
        String customUrl="";
        if(font==3){
            String cf=prefs.getString("customFont","");
            File ff=new File(fontsDir(),cf);
            if(!cf.isEmpty()&&ff.isFile())customUrl="custom-font/"+Uri.encode(cf)+"?v="+ff.lastModified();
        }
        int safeTopDp=Math.round(cutoutTopPx/getResources().getDisplayMetrics().density);
        String opts="{\"font\":"+font+",\"customFont\":"+JSONObject.quote(customUrl)+",\"para\":"+prefs.getInt("para",11)
            +",\"letter\":"+prefs.getInt("letter",0)+",\"align\":"+prefs.getInt("align",0)
            +",\"weight\":"+prefs.getInt("weight",400)+",\"indent\":"+flag("indent","")+",\"safeTop\":"+safeTopDp+"}";
        v.evaluateJavascript("if(window.layout)layout("+night+",'"+color+"',"+prefs.getInt("size",20)+","+prefs.getInt("lh",162)+","+prefs.getInt("margin",25)+","+(font==1)+","+prefs.getInt("tabletWidth",820)+","+opts+");if(window.readerChrome)readerChrome("+readerControls+")",null);
    }
    public class NoteBridge {
        final String key;
        final boolean preview;
        NoteBridge(String id){key="marks"+id;preview=reviewingNote;}
        final WebView owner=web;
        @JavascriptInterface public void openArticles(){
            runOnUiThread(()->{
                if(owner==web&&active&&reading!=null&&key.equals("marks"+reading)
                        &&(sidePanel==null||sidePanel.getVisibility()!=View.VISIBLE))readerArticleDrawer();
            });
        }
        @JavascriptInterface public void toggle(){
            runOnUiThread(()->{
                if(reading==null||!("marks"+reading).equals(key)||readerBottom==null)return;
                if(expanded){expanded=false;readerActions();return;}
                setReaderControls(!readerControls,true);
            });
        }
        @JavascriptInterface public void editBody(String html){runOnUiThread(()->saveEdited(key.substring(5),html));}
        @JavascriptInterface public void copyText(String text){runOnUiThread(()->{
            ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("代码",text));note("已复制");
        });}
        @JavascriptInterface public void saveImage(String name){
            if(!name.matches("i[0-9]+"))return;
            runOnUiThread(()->{exportId=key.substring(5);photo=name;
                File f=new File(new File(shelf,exportId),name);
                String mime=imageMime(f);
                if(mime!=null)filePicker(PHOTO,"拾页-"+stamp()+"."+(mime.equals("image/svg+xml")?"svg":mime.substring(6)),mime);
            });
        }
        @JavascriptInterface public String save(String json){
            if(json==null||json.length()>ShelfMerge.MAX_NOTES)return "limit";
            synchronized(Main.this){
                if(lanJob!=null&&lanJob.isApplying())return "busy";
                String id=key.substring(5);
                if(!new File(shelf,id).isDirectory())return "fail";
                try{new JSONArray(json);return putHeavy("marks",id,json)?"ok":"fail";}catch(Exception ignored){return "fail";}
            }
        }
        @JavascriptInterface public void position(String s){if(!preview&&s!=null&&s.length()<4096)putHeavy("spot",key.substring(5),s);}
        @JavascriptInterface public void outline(String s){if(s!=null&&s.length()<300000)putHeavy("outline",key.substring(5),s);}
    }
    static final String[] FIELDS=ShelfMerge.FIELDS;
    static final int BACKUP=81,RESTORE=82,NOTES=83,MD=84,HTML=85,PHOTO=86,AUTO=87;
    String exportId="",photo="";
    volatile boolean busy;
    void filePicker(int what,String name,String mime){
        if(busy){note("正在处理上一项任务");return;}
        boolean openDocument=what==RESTORE||what==MANDU_MARKS||what==CALIBRATE_ORDER||what==IMPORT_FONT;
        Intent it=new Intent(openDocument?Intent.ACTION_OPEN_DOCUMENT:what==AUTO?Intent.ACTION_OPEN_DOCUMENT_TREE:Intent.ACTION_CREATE_DOCUMENT);
        if(what!=AUTO){it.addCategory(Intent.CATEGORY_OPENABLE);it.setType(mime);if(!openDocument)it.putExtra(Intent.EXTRA_TITLE,name);}
        else it.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try{startActivityForResult(it,what);}catch(Exception e){note("此设备没有可用的文档选择器");}
    }
    volatile LanSync lanJob;
    static final int LAN_BACKUP=91, MANDU_MARKS=92, CALIBRATE_ORDER=93, IMPORT_FONT=94;

    Nearby nearby;
    void lanMenu(){
        if(busy||saving||lanJob!=null||nearby!=null){note("请等待当前任务完成");return;}
        nearby=new Nearby();
        nearby.show();
    }
    final class Nearby implements LanLobby.Events {
        LanLobby lobby;
        AlertDialog window,confirm;
        LanLobby.Request pending;
        android.net.wifi.WifiManager.MulticastLock lock;
        LinearLayout devices;
        TextView info;
        boolean waiting;
        final Map<InetAddress,TextView> rows=new LinkedHashMap<>();
        final Map<InetAddress,Long> seen=new HashMap<>();
        boolean live(){return nearby==this&&active&&!isDestroyed();}
        void show(){
            List<InetAddress> addresses;
            try{addresses=LanSync.localAddresses();}
            catch(Exception e){addresses=Collections.emptyList();}
            LinearLayout panel=stack(false);pad(panel,22,10);
            StringBuilder ips=new StringBuilder();
            for(InetAddress ip:addresses)ips.append("  ").append(ip.getHostAddress());
            panel.addView(label("本机"+(ips.length()==0?" · 未找到 Wi-Fi 地址":ips),14,INK,true));
            info=label(lanParts().isDirectory()?"已保留上次进度，点选原设备可继续。":"两端打开此页。一台点选对方，另一台点接收。",14,MUTED,false);
            pad(info,0,12);panel.addView(info);
            devices=stack(false);
            ScrollView sc=new ScrollView(Main.this);sc.addView(devices);
            panel.addView(sc,MATCH,dp(126));
            panel.addView(rule(),MATCH,1);
            EditText ip=new EditText(Main.this);ip.setSingleLine();ip.setHint("未发现设备？输入对方 IP");ip.setTextSize(14);
            ip.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
            LinearLayout manual=stack(true);stretch(manual,ip);
            manual.addView(action("连接",()->{
                try{connect(LanSync.privateAddress(ip.getText().toString().trim()));}
                catch(IOException e){info.setText("请填另一台设备显示的局域网 IPv4 地址");}
            }));
            panel.addView(manual);
            TextView tip=label("仅接收自己发起的请求。校园网若隔离设备，请让平板连接手机热点。",12,MUTED,false);pad(tip,0,8);panel.addView(tip);
            window=dialogBuilder().setTitle("局域网同步").setView(panel).setNegativeButton("关闭",null)
                .setNeutralButton("导出同步前备份",(d,k)->{
                    if(LanSync.backups(lanSnapshots()).length==0){note("暂无同步前的备份");return;}
                    filePicker(LAN_BACKUP,"Leaf-同步前-"+stamp()+".zip","application/zip");
                }).create();
            window.setOnDismissListener(d->stop());
            window.show();window.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            try{
                android.net.wifi.WifiManager wifi=(android.net.wifi.WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
                lock=wifi.createMulticastLock("leaf-discovery");lock.setReferenceCounted(false);lock.acquire();
            }catch(RuntimeException ignored){}
            lobby=new LanLobby(android.os.Build.MODEL,addresses,this);lobby.start();
        }
        void stop(){
            if(nearby!=this)return;
            nearby=null;
            if(lobby!=null)lobby.close();
            if(confirm!=null)confirm.dismiss();
            if(pending!=null)pending.close();
            if(lock!=null&&lock.isHeld())lock.release();
            if(window.isShowing())window.dismiss();
        }
        void connect(InetAddress ip){
            if(!live()||waiting||pending!=null)return;
            if(!lobby.allowed(ip)){info.setText("请输入另一台设备的局域网地址");return;}
            waiting=true;info.setText("正在连接 "+ip.getHostAddress()+"，请在对方设备点接收");
            lobby.request(ip);
        }
        public void found(InetAddress ip,String name){
            runOnUiThread(()->{
                if(!live())return;
                long now=android.os.SystemClock.elapsedRealtime();
                if(!rows.containsKey(ip)){
                    if(rows.size()>=24)return;
                    TextView item=action(name+"   "+ip.getHostAddress(),()->connect(ip));
                    item.setGravity(Gravity.CENTER_VERTICAL);pad(item,0,12);
                    rows.put(ip,item);devices.addView(item);
                }
                seen.put(ip,now);
                screen.postDelayed(()->{
                    if(live()&&Objects.equals(seen.get(ip),now)){
                        devices.removeView(rows.remove(ip));seen.remove(ip);
                    }
                },7000);
            });
        }
        public void incoming(LanLobby.Request request){
            runOnUiThread(()->{
                if(!live()||waiting||pending!=null||busy||saving){request.close();return;}
                pending=request;
                confirm=dialogBuilder().setTitle("接收同步请求？")
                    .setMessage(request.name+"   "+request.address.getHostAddress()+"\n\n双方将互传并合并文章、图片和标注。请核对另一台设备显示的 IP。")
                    .setPositiveButton("接收并同步",(d,k)->{
                        if(!live()||pending!=request)return;
                        pending=null;stop();startLan(request.local(),null,request,request.socket);
                    }).setNegativeButton("拒绝",null).create();
                confirm.setOnDismissListener(d->{
                    if(pending==request){
                        pending=null;
                        new Thread(()->{try{request.respond("");}catch(IOException ignored){}}).start();
                    }
                });
                confirm.show();
                screen.postDelayed(()->{if(live()&&pending==request)confirm.dismiss();},30000);
            });
        }
        public void ready(LanSync.Pair peer,Socket channel){
            runOnUiThread(()->{if(live()){stop();startLan(null,peer,null,channel);}else try{channel.close();}catch(IOException ignored){}});
        }
        public void error(String text){
            runOnUiThread(()->{if(live()){waiting=false;info.setText(text);}});
        }
    }
    File lanParts(){return new File(getFilesDir(),"lan-parts-v4");}
    File lanSnapshots(){return new File(getFilesDir(),"lan-backups");}

    void startLan(InetAddress address,LanSync.Pair peer,LanLobby.Request request,Socket channel){
        if(busy||saving||!active){try{channel.close();}catch(IOException ignored){}note("请在当前保存或备份结束后同步");return;}
        pauseSync();
        syncOnReturn=false;
        busy=true;
        LinearLayout panel=stack(false);pad(panel,22,12);
        TextView phase=label(peer==null?"正在准备安全连接":"正在连接另一台设备",15,INK,false);
        panel.addView(phase,MATCH,WRAP);
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);bar.setIndeterminate(true);panel.addView(bar,MATCH,dp(16));
        TextView detail=label("",14,INK,false);detail.setLineSpacing(dp(4),1);panel.addView(detail,MATCH,WRAP);
        TextView clock=label("",12,MUTED,false);pad(clock,0,8);panel.addView(clock);
        TextView help=label("请保持两端在前台。暂停后重新连接，已校验的分块会自动复用。",13,MUTED,false);
        pad(help,0,4);panel.addView(help,MATCH,WRAP);
        ScrollView wrap=new ScrollView(this);wrap.addView(panel);
        AlertDialog dialog=dialogBuilder().setTitle("局域网同步").setView(wrap)
            .setNegativeButton("暂停",null).create();
        long started=android.os.SystemClock.elapsedRealtime();
        final long[] updated={started};
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        LanSync task=new LanSync(new LanSync.Exchange(){
            @Override public LanSync.Identity identity()throws Exception{return LanIdentity.load();}
            @Override public File cache(File stage){return lanParts();}
            @Override public void meter(String label,long done,long total,String text){
                runOnUiThread(()->{
                    if(!dialog.isShowing())return;
                    updated[0]=android.os.SystemClock.elapsedRealtime();
                    int n=total==0?1000:(int)(1000*done/total);
                    bar.setIndeterminate(false);bar.setProgress(n);
                    phase.setText(label+"  ·  "+(n/10)+"%");
                    detail.setText(text);
                });
            }
            Archive.Count count(String label){
                return (done,total)->{
                    LanSync job=lanJob;
                    if(job==null)return;
                    if(!job.isApplying())job.checkActive();
                    job.meter(label,done,total,done+" / "+total+" 篇");
                };
            }
            @Override public void makeBackup(File file)throws Exception{
                try(OutputStream out=new FileOutputStream(file)){backup(out,count("1/5  准备书架快照"));}
            }
            @Override public ShelfMerge.Plan prepare(InputStream received,File staged)throws Exception{
                return ShelfMerge.prepare(Archive.unpack(received,staged),shelf,ShelfIndex.overlayAll(shelf,prefs.getAll()),Main.this::linkKey,count("4/5  核对文章"));
            }
            @Override public void apply(ShelfMerge.Plan plan,File preSync)throws Exception{
                LanSync.preserveBackup(preSync,lanSnapshots());
                synchronized(Main.this){plan.apply(Main.this::saveMergedState,count("5/5  合并书架"));}
                metaCache.clear();
                manduImport.reconcile();
            }
            @Override public void status(String message,String pairingCode){
                if(pairingCode!=null)try{request.respond(pairingCode);}
                catch(IOException e){throw new IllegalStateException("对方已离开同步页",e);}
                runOnUiThread(()->{
                    if(dialog.isShowing()){
                        updated[0]=android.os.SystemClock.elapsedRealtime();
                        bar.setIndeterminate(true);detail.setText("");
                        phase.setText(pairingCode==null?message:"已接收，等待安全连接");
                        if(message.startsWith("5/5"))dialog.getButton(-2).setEnabled(false);
                    }
                });
            }
        },new File(getFilesDir(),"lan-session-"+UUID.randomUUID()));
        lanJob=task;
        dialog.show();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        task.channel=channel;
        screen.post(new Runnable(){public void run(){
            if(!dialog.isShowing()||lanJob!=task)return;
            long now=android.os.SystemClock.elapsedRealtime(),sec=(now-started)/1000,idle=(now-updated[0])/1000;
            clock.setText(String.format(Locale.ROOT,"已用时 %02d:%02d",sec/60,sec%60)+(idle>=6?"  ·  "+idle+" 秒暂无新进度":""));
            screen.postDelayed(this,1000);
        }});
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(view->{
            if(task.isApplying())note("正在保存本机合并结果");
            else{phase.setText("正在保存进度");task.close();}
        });
        worker.execute(()->{
            String result;
            boolean success=false;
            try{result=task.run(address,peer);success=true;}
            catch(Exception error){
                result=task.failure(error);
            }finally{
                try{channel.close();}catch(IOException ignored){}
            }
            final String report=result+(!success&&lanParts().isDirectory()?"\n重新连接同一设备即可继续，已校验的数据将自动复用。":"");
            final boolean complete=success;
            runOnUiThread(()->{
                lanJob=null;busy=false;
                if(isDestroyed())return;
                dialog.dismiss();
                if(active){
                    String ua=WebSettings.getDefaultUserAgent(Main.this);
                    worker.execute(()->{for(File d:items())if(new File(d,"auto-images").isFile())queuePictures(d,ua);});
                }
                if(web==null)home();
                if(active){
                    AlertDialog.Builder end=dialogBuilder().setTitle(complete?"同步结果":task.wasStopped()?"同步已暂停":"同步中断").setMessage(report)
                        .setPositiveButton("完成",null);
                    if(!complete)end.setNeutralButton("继续同步",(d,k)->lanMenu());
                    end.show();
                }
            });
        });
    }

    boolean saveMergedState(Map<String,JSONObject> articles)throws JSONException{
        Map<String,Object> before=ShelfIndex.overlayAll(shelf,prefs.getAll());
        SharedPreferences.Editor editor=prefs.edit();
        boolean heavyOk=writeArticleStates(editor,articles);
        if(heavyOk&&editor.commit())return true;
        Map<String,JSONObject> previous=new LinkedHashMap<>();
        for(String id:articles.keySet())previous.put(id,ShelfMerge.properties(before,id));
        SharedPreferences.Editor rollback=prefs.edit();
        writeArticleStates(rollback,previous);
        rollback.commit();
        return false;
    }

    boolean writeArticleStates(SharedPreferences.Editor editor,Map<String,JSONObject> articles)throws JSONException{
        boolean ok=true;
        for(Map.Entry<String,JSONObject> article:articles.entrySet()){
            String id=article.getKey();
            JSONObject state=article.getValue();
            for(String field:FIELDS){
                String key=field+id;
                if(ShelfIndex.HEAVY.contains(field)){
                    editor.remove(key);
                    if(!ShelfIndex.writeState(shelf,field,id,state.has(field)?state.getString(field):null))ok=false;
                }else if(!state.has(field))editor.remove(key);
                else if(ShelfMerge.BOOLEANS.contains(field))editor.putBoolean(key,state.getBoolean(field));
                else if(ShelfMerge.TIMES.contains(field))editor.putLong(key,state.getLong(field));
                else if(ShelfMerge.INTEGERS.contains(field))editor.putInt(key,state.getInt(field));
                else editor.putString(key,state.getString(field));
            }
        }
        return ok;
    }

    void storageMenu(){
        String autoNote=field("tree","").isEmpty()?"启用每日备份":("关闭每日备份"+(field("autoLastStatus","").isEmpty()?"":"（"+field("autoLastStatus","")+"）"));
        menu("备份与导出",new String[]{"完整备份到 ZIP","从拾页备份恢复","导出最近快照（回滚备份）","全部标注导出为 Markdown",autoNote,"WebDAV 备份与恢复","回收站","局域网同步","导入慢读标注"},i->{
            if(i==0)filePicker(BACKUP,"Leaf-"+stamp()+".zip","application/zip");
            if(i==1)filePicker(RESTORE,"","*/*");
            if(i==2){
                if(LanSync.backups(lanSnapshots()).length==0){note("暂无同步或恢复前的快照");return;}
                filePicker(LAN_BACKUP,"Leaf-快照-"+stamp()+".zip","application/zip");
            }
            if(i==3){exportId="";filePicker(NOTES,"拾页标注-"+stamp()+".md","text/markdown");}
            if(i==4){
                if(field("tree","").isEmpty())dialogBuilder().setMessage("选择一个私人文件夹。每日首次进入书架时写入完整备份，保留最近 3 份自动备份。文件包含原文链接和标注，不含登录 Cookie。").setPositiveButton("选择文件夹",(a,b)->filePicker(AUTO,"","")).setNegativeButton("取消",null).show();
                else {
                    try{getContentResolver().releasePersistableUriPermission(Uri.parse(field("tree","")),Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);}catch(Exception ignored){}
                    prefs.edit().remove("tree").remove("autoLastStatus").apply();note("已关闭自动备份");
                }
            }
            if(i==5)davMenu();if(i==6)trashMenu();if(i==7)lanMenu();if(i==8)filePicker(MANDU_MARKS,"","*/*");
        });
    }
    String stamp(){return new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.CHINA).format(new Date());}
    void exportMenu(File dir,JSONObject m){
        String name=title(m,dir.getName()).replaceAll("[\\\\/:*?\"<>|]","_");
        menu("导出文章",new String[]{"标注与批注 · Markdown","文章和标注 · Markdown","带图网页 · HTML","打印或另存 PDF"},i->{
            exportId=dir.getName();
            if(i<2)filePicker(i==0?NOTES:MD,name+(i==0?"-标注":"")+".md","text/markdown");
            if(i==2)filePicker(HTML,name+".html","text/html");
            if(i==3){
                if(!dir.getName().equals(reading))open(dir);
                final WebView target=web;
                dialogBuilder().setMessage("等图片和公式加载后，点击打印，在打印机列表中选择另存为 PDF。").setPositiveButton("打印",(d,w)->{
                    if(web==target&&target!=null)try{
                        ((android.print.PrintManager)getSystemService(PRINT_SERVICE)).print(name,target.createPrintDocumentAdapter(name),null);
                    }catch(Exception ex){note("系统打印服务不可用");}
                }).setNegativeButton("取消",null).show();
            }
        });
    }
    interface Job {String run()throws Exception;}
    void background(Job job,boolean refreshAfter){
        if(busy){note("有任务正在执行");return;}
        busy=true;note("正在处理，请稍候");
        worker.execute(()->{
            try{String message=job.run();runOnUiThread(()->{busy=false;if(isDestroyed())return;if(refreshAfter&&web==null)choose(0);note(message);});}
            catch(Throwable ex){
                String detail=ex.getMessage();
                final String msg=detail!=null&&!detail.trim().isEmpty()?"操作失败："+detail.trim():"操作失败，请检查文件、权限、空间或连接";
                runOnUiThread(()->{busy=false;if(!isDestroyed())note(msg);});
            }
        });
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);if(code==LINKS)importing=false;if(result!=RESULT_OK||data==null)return;
        if(code==SCAN||code==SCAN_LATER){acceptLink(data.getStringExtra("SCAN_RESULT"),code==SCAN_LATER);return;}
        if(data.getData()==null)return;
        if(code==LINKS){importLinks(data.getData());return;}
        Uri path=data.getData();
        if(code==MANDU_MARKS){importMandu(path);return;}
        if(code==CALIBRATE_ORDER){calibrateOrderFromUri(path);return;}
        if(code==IMPORT_FONT){importFontFromUri(path);return;}
        if(code==AUTO){
            try{getContentResolver().takePersistableUriPermission(path,data.getFlags()&3);
                prefs.edit().putString("tree",path.toString()).remove("autoDay").apply();autoBackup();}
            catch(Exception e){note("未获得持久目录权限");}return;
        }
        if(code==RESTORE){
            dialogBuilder().setTitle("合并备份").setMessage("请选择自己的备份。相同正文会合并标注，内容有冲突时会保留两个版本。").setPositiveButton("恢复",(a,k)->background(()->{
                try(InputStream in=getContentResolver().openInputStream(path)){return restore(in);}
            },true)).setNegativeButton("取消",null).show();return;
        }
        final String id=exportId;final String pic=photo;
        background(()->{
            if(code==BACKUP){
                File tmp=new File(getCacheDir(),"backup-"+UUID.randomUUID()+".zip");
                List<String> skipped=new ArrayList<>();
                try{
                    try(OutputStream out=new FileOutputStream(tmp)){backup(out,null,skipped);}
                    try(InputStream in=new FileInputStream(tmp);OutputStream out=getContentResolver().openOutputStream(path,"wt")){
                        if(out==null)throw new IOException("无法写入所选文件");
                        Archive.copy(in,out,tmp.length());
                    }
                }finally{tmp.delete();}
                return skipped.isEmpty()?"已写入完整备份":"备份完成，已跳过 "+skipped.size()+" 篇损坏文章";
            }
            try(OutputStream out=getContentResolver().openOutputStream(path,"wt")){
                if(out==null)throw new IOException("无法写入所选文件");
                if(code==LAN_BACKUP){
                    File[] backups=LanSync.backups(lanSnapshots());
                    if(backups.length==0)throw new IOException("没有可导出的快照");
                    try(InputStream in=new FileInputStream(backups[0])){Archive.copy(in,out,8L<<30);}
                }
                else if(code==PHOTO){try(InputStream in=new FileInputStream(new File(new File(shelf,id),pic))){Archive.copy(in,out,64L<<20);}}
                else export(out,code,id);
            }
            return "已写入所选文件";
        },false);
    }
    void importMandu(Uri uri){
        if(busy||saving){note("请等待当前任务完成");return;}
        pauseSync();syncOnReturn=false;
        busy=true;
        note("正在导入慢读标注");
        worker.execute(()->{
            String report;
            boolean ok=false;
            try(InputStream in=getContentResolver().openInputStream(uri)){
                if(in==null)throw new IOException("无法读取所选文件");
                report=manduImport.load(in);ok=true;
            }catch(Exception error){
                report=error instanceof IOException&&error.getMessage()!=null?error.getMessage():"无法读取标注。请选择使用模板导出的 UTF-8 Markdown 文件。";
            }
            String result=report;
            boolean success=ok;
            runOnUiThread(()->{
                busy=false;
                if(isDestroyed())return;
                if(success){mode=0;marked=true;hub=false;markFilter=0;query=category=tag="";offset=0;home();fetchBodies(manduImport.missing);}
                else schedulePending();
                if(active)dialogBuilder().setTitle(success?"导入完成":"导入失败").setMessage(result).setPositiveButton("完成",null).show();
            });
        });
    }
    /** Queues annotated articles that have no body yet. The foreground pending queue then saves them one by one. */
    void fetchBodies(Collection<String> urls){
        if(urls.isEmpty())return;
        LinkedHashMap<String,String> all=new LinkedHashMap<>();
        for(String s:links())all.put(linkKey(s),s);
        for(String s:urls)if(valid(s)){
            all.putIfAbsent(linkKey(s),s);
            if(Zhihu.canonical(s)!=null)checkQueuedZh=true;
        }
        storeLinks(all.values());schedulePending();
    }
    String notesMD(String id)throws Exception{
        String raw=field("marks",id);
        return MarkdownExport.notes(new JSONArray(raw.isEmpty()?"[]":raw));
    }
    void export(OutputStream out,int code,String id)throws Exception{
        File[] list=id.isEmpty()?items():new File[]{new File(shelf,id)};
        for(File dir:list){
            JSONObject m=new JSONObject(read(new File(dir,"meta")));
            String key=dir.getName(),caption=title(m,key),memo=notesMD(key);
            if(code==NOTES&&memo.isEmpty()&&id.isEmpty())continue;
            StringBuilder text=new StringBuilder();
            if(code==HTML){
                String html=read(new File(dir,"body"));
                text.append("<!doctype html><meta charset=utf-8><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; img-src data:; style-src 'unsafe-inline'\"><meta name=viewport content='width=device-width'><style>body{font:18px/1.8 serif;max-width:42rem;margin:auto;padding:1rem}img{max-width:100%}pre{white-space:pre-wrap}td,th{border:1px solid #bbb}</style><h1>").append(escape(caption)).append("</h1>");
                Matcher mat=Pattern.compile("src=\"(i[0-9]+)\"").matcher(html);int last=0;
                while(mat.find()){
                    text.append(html,last,mat.start());last=mat.end();
                    File f=new File(dir,mat.group(1));if(!f.isFile())continue;
                    String mime=imageMime(f);if(mime==null)continue;
                    text.append("src=\"data:").append(mime).append(";base64,");
                    out.write(text.toString().getBytes(StandardCharsets.UTF_8));text.setLength(0);
                    try(InputStream in=new FileInputStream(f);OutputStream b=new android.util.Base64OutputStream(out,android.util.Base64.NO_WRAP|android.util.Base64.NO_CLOSE)){Archive.copy(in,b,64L<<20);}
                    text.append("\"");
                }
                text.append(html.substring(last)).append("<hr><pre>").append(escape(memo)).append("</pre>");
            }else if(code==MD){
                JSONObject enriched=new JSONObject(m.toString()).put("title",caption);
                if(!field("cat",key).isEmpty())enriched.put("cat",field("cat",key));
                if(!field("tag",key).isEmpty())enriched.put("tag",field("tag",key));
                String rawMarks=field("marks",key);
                text.append(MarkdownExport.article(enriched,read(new File(dir,"body")),new JSONArray(rawMarks.isEmpty()?"[]":rawMarks))).append("\n");
            }else{
                text.append("# ").append(caption).append("\n\n").append(m.optString("url")).append("\n\n");
                if(!memo.isEmpty())text.append("## 标注\n\n").append(memo);
            }
            out.write(text.toString().getBytes(StandardCharsets.UTF_8));
        }
    }
    void backup(OutputStream out)throws Exception{backup(out,null,null);}
    void backup(OutputStream out,Archive.Count counter)throws Exception{backup(out,counter,null);}
    void backup(OutputStream out,Archive.Count counter,List<String> skipped)throws Exception{
        File[] dirs=items();Map<String,String> states=new HashMap<>();Map<String,?> values=prefs.getAll();
        for(File d:dirs){
            JSONObject o=new JSONObject();for(String k:FIELDS)if(values.containsKey(k+d.getName()))o.put(k,values.get(k+d.getName()));
            ShelfIndex.mergeStateInto(shelf,d.getName(),o);
            states.put(d.getName(),o.toString());
        }
        Archive.backup(out,dirs,states,counter,skipped);
    }
    String restore(InputStream in)throws Exception{
        File stage=new File(getFilesDir(),"restore-"+UUID.randomUUID());
        try{
            ShelfMerge.Plan plan=ShelfMerge.prepare(Archive.unpack(in,stage),shelf,ShelfIndex.overlayAll(shelf,prefs.getAll()),this::linkKey);
            if(items().length>0){
                File snap=new File(getCacheDir(),"pre-restore-"+UUID.randomUUID()+".zip");
                try{
                    List<String> skipped=new ArrayList<>();
                    try(OutputStream out=new FileOutputStream(snap)){backup(out,null,skipped);}
                    LanSync.preserveBackup(snap,lanSnapshots());
                }catch(Exception ignored){snap.delete();}
            }
            synchronized(this){plan.apply(this::saveMergedState);}
            metaCache.clear();
            manduImport.reconcile();
            return "备份合并完成 · "+plan.report();
        }finally{remove(stage);}
    }
    void autoBackup(){
        String day=stamp().substring(0,8),tree=field("tree","");
        if(tree.isEmpty()||day.equals(field("autoDay",""))||busy||items().length==0)return;
        background(()->{
            File tmp=new File(getCacheDir(),"auto-"+UUID.randomUUID()+".zip");
            List<String> skipped=new ArrayList<>();
            Uri file=null;
            try{
                try(OutputStream out=new FileOutputStream(tmp)){backup(out,null,skipped);}
                Uri t=Uri.parse(tree);String root=android.provider.DocumentsContract.getTreeDocumentId(t);
                Uri dir=android.provider.DocumentsContract.buildDocumentUriUsingTree(t,root);
                ContentResolver cr=getContentResolver();
                String key="auto-"+UUID.randomUUID();
                file=android.provider.DocumentsContract.createDocument(cr,dir,"application/zip","Leaf-"+stamp()+"-"+key.substring(5,10)+".zip");
                if(file==null)throw new IOException("备份目录不可写，请重新选择每日备份目录");
                try(InputStream in=new FileInputStream(tmp);OutputStream out=cr.openOutputStream(file,"wt")){
                    if(out==null)throw new IOException("无法写入每日备份文件");
                    Archive.copy(in,out,tmp.length());
                }
                JSONArray saved=new JSONArray(prefs.getString("automatic:"+tree,"[]"));saved.put(file.toString());
                JSONArray kept=new JSONArray();
                int drop=Math.max(0,saved.length()-3);
                for(int i=0;i<saved.length();i++){
                    String old=saved.getString(i);
                    if(i<drop){
                        try{if(!android.provider.DocumentsContract.deleteDocument(cr,Uri.parse(old)))kept.put(old);}
                        catch(Exception ignored){}
                    }else kept.put(old);
                }
                String doneLabel=formatArticleTime(System.currentTimeMillis(),"MM-dd HH:mm")+" 成功";
                prefs.edit().putString("automatic:"+tree,kept.toString()).putString("autoDay",day).putString("autoLastStatus",doneLabel).apply();
                return skipped.isEmpty()?"今日备份已完成":"今日备份已完成（跳过 "+skipped.size()+" 篇损坏文章）";
            }catch(Exception ex){
                if(file!=null)try{android.provider.DocumentsContract.deleteDocument(getContentResolver(),file);}catch(Exception ignored){}
                String reason=ex.getMessage()!=null&&!ex.getMessage().trim().isEmpty()?ex.getMessage().trim():"目录权限或空间异常";
                prefs.edit().putString("autoLastStatus",formatArticleTime(System.currentTimeMillis(),"MM-dd HH:mm")+" 失败").apply();
                throw new IOException("每日备份失败："+reason,ex);
            }finally{tmp.delete();}
        },false);
    }
    void davMenu(){
        LinearLayout box=stack(false);pad(box,18,10);
        EditText address=new EditText(this),user=new EditText(this),pass=new EditText(this);
        for(EditText e:new EditText[]{address,user,pass}){e.setSingleLine();e.setTextSize(14);box.addView(e);}
        address.setHint("https://服务器/已有目录/文件名.zip");user.setHint("账号");pass.setHint("应用专用密码（不保存）");
        pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(label("仅使用 HTTPS。上传会新建明文 ZIP，包含文章和标注。请使用私人目录和新文件名。",13,MUTED,false));
        dialogBuilder().setTitle("WebDAV 备份与恢复").setView(box).setPositiveButton("上传新文件",(d,k)->dav(address,user,pass,true))
            .setNeutralButton("下载并合并",(d,k)->dav(address,user,pass,false)).setNegativeButton("取消",null).show();
    }
    void dav(EditText address,EditText user,EditText pass,boolean upload){
        String path=address.getText().toString().trim();
        if(!valid(path)||!path.endsWith(".zip")){note("请填写完整的 HTTPS 文件地址，以 .zip 结尾");return;}
        final String auth=android.util.Base64.encodeToString((user.getText()+":"+pass.getText()).getBytes(StandardCharsets.UTF_8),android.util.Base64.NO_WRAP);
        pass.setText("");
        background(()->{
            HttpURLConnection con=(HttpURLConnection)new URL(path).openConnection();
            File tmp=new File(getCacheDir(),"transfer-"+UUID.randomUUID());
            try{
                con.setConnectTimeout(15000);con.setReadTimeout(60000);con.setInstanceFollowRedirects(false);
                con.setRequestProperty("Authorization","Basic "+auth);
                if(upload){
                    try(FileOutputStream out=new FileOutputStream(tmp)){backup(out);}
                    con.setRequestProperty("If-None-Match","*");con.setRequestProperty("Content-Type","application/zip");con.setDoOutput(true);
                    con.setRequestMethod("PUT");con.setFixedLengthStreamingMode(tmp.length());
                    try(InputStream in=new FileInputStream(tmp);OutputStream out=con.getOutputStream()){Archive.copy(in,out,tmp.length());}
                    int code=con.getResponseCode();
                    return code==412?"远端已存在同名文件，请换名":code>=200&&code<300?"WebDAV 上传完成":"上传未完成，HTTP "+code;
                }
                if(con.getResponseCode()!=200)return "下载失败，HTTP "+con.getResponseCode();
                try(InputStream in=con.getInputStream()){return restore(in);}
            }finally{tmp.delete();con.disconnect();}
        },!upload);
    }
    void trash(File d){
        String id=d.getName();
        if(!d.renameTo(new File(shelf,"trash-"+id)))note("移入回收站失败");
        else{metaCache.invalidate(id);worker.execute(()->Search.remove(this,id));}
    }
    void trashMenu(){
        File[] files=shelf.listFiles(x->x.getName().matches("trash-[0-9]+"));
        if(files==null||files.length==0){note("回收站为空");return;}
        ArrayList<String> names=new ArrayList<>();
        for(File d:files)try{names.add(title(new JSONObject(read(new File(d,"meta"))),d.getName().substring(6)));}catch(Exception e){names.add("未命名");}
        menu("回收站",names.toArray(new String[0]),i->{
            File d=files[i];String id=d.getName().substring(6);
            dialogBuilder().setTitle(names.get(i)).setMessage("恢复到原列表，或永久删除本地文章及笔记。").setPositiveButton("恢复",(a,b)->{
                File original=new File(shelf,id);
                if(!original.exists()&&d.renameTo(original))choose(0);else note("已有相同记录，未覆盖");
            }).setNegativeButton("取消",null).setNeutralButton("永久删除",(a,b)->dialogBuilder().setMessage("确认永久删除？无法撤销。").setPositiveButton("永久删除",(x,y)->{
                remove(d);if(!new File(shelf,id).exists()){SharedPreferences.Editor e=prefs.edit();for(String k:FIELDS)e.remove(k+id);e.apply();}
                trashMenu();
            }).setNegativeButton("取消",null).show()).show();
        });
    }
    void batch(){
        worker.execute(()->{
            ArrayList<File> paths=new ArrayList<>();ArrayList<String> names=new ArrayList<>();
            for(File d:items())try{String t=title(metaCache.get(d).meta(),d.getName());paths.add(d);names.add(t);}catch(Exception ignored){}
            runOnUiThread(()->{
                if(isDestroyed())return;
                if(paths.isEmpty()){note("没有文章");return;}
                boolean[] checked=new boolean[paths.size()];
                AlertDialog dialog=dialogBuilder().setTitle("批量整理").setMultiChoiceItems(names.toArray(new String[0]),checked,(a,i,b)->checked[i]=b)
                    .setNeutralButton("全选",null).setPositiveButton("下一步",(a,b)->{
                        List<File> picks=new ArrayList<>();for(int i=0;i<checked.length;i++)if(checked[i])picks.add(paths.get(i));
                        if(picks.isEmpty())return;
                        menu("已选 "+picks.size()+" 篇",new String[]{"已读","待读","收藏","取消收藏","替换分类","追加标签","移入回收站"},i->{
                            if(i<4){SharedPreferences.Editor e=prefs.edit();for(File d:picks)e.putBoolean((i<2?"done":"star")+d.getName(),i%2==0);e.apply();home();}
                            else if(i<6)edit(i==4?"替换分类":"追加标签","","多个值用逗号分隔",true,value->{
                                SharedPreferences.Editor e=prefs.edit();for(File d:picks){
                                    String id=d.getName();
                                    if(i==4)e.putString("cat"+id,value);
                                    else{
                                        Set<String> tags=new LinkedHashSet<>();
                                        for(String t:(field("tag",id)+","+value).split("[，,]"))if(!t.trim().isEmpty())tags.add(t.trim());
                                        e.putString("tag"+id,TextUtils.join(",",tags));
                                    }
                                }e.apply();home();
                            });
                            else dialogBuilder().setMessage("所选文章将移入回收站。").setPositiveButton("移入",(x,y)->{for(File d:picks)trash(d);home();}).setNegativeButton("取消",null).show();
                        });
                    }).setNegativeButton("取消",null).create();
                dialog.show();dialog.getButton(-3).setOnClickListener(v->{
                    boolean all=true;for(boolean b:checked)all&=b;
                    for(int i=0;i<checked.length;i++)dialog.getListView().setItemChecked(i,checked[i]=!all);
                });
            });
        });
    }
    void calibrateOrderFromUri(Uri uri){
        background(()->{
            ArrayList<String> keys=new ArrayList<>();
            Map<String,String> keyToZhId=new HashMap<>();
            try(BufferedReader r=new BufferedReader(new InputStreamReader(getContentResolver().openInputStream(uri),StandardCharsets.UTF_8))){
                int chars=0;
                for(String s;(s=r.readLine())!=null;){
                    chars+=s.length();if(chars>4000000)throw new IOException("文本超过 4 MB 限制");
                    Matcher m=LINK.matcher(ZhLinks.separate(s));
                    while(m.find()){
                        if(keys.size()>=20000)throw new IOException("链接数量超过上限");
                        String norm=normalize(m.group());
                        String k=linkKey(norm);
                        keys.add(k);
                        String zh=Zhihu.canonical(norm);
                        if(zh!=null)keyToZhId.putIfAbsent(k,Zhihu.identity(zh));
                    }
                }
            }
            if(keys.isEmpty())throw new IOException("未在文本中找到可用网址");
            Map<String,Long> ranks=ShelfMerge.calibrateOrder(keys,System.currentTimeMillis());
            SharedPreferences.Editor ed=prefs.edit();
            int matched=0;
            for(File d:items())try{
                String id=d.getName();
                JSONObject m=metaCache.get(d).meta();
                String url=m.optString("url");if(url.isEmpty())continue;
                Long ts=ranks.get(linkKey(url));
                if(ts==null)continue;
                ed.putLong("collectAt"+id,ts).putBoolean("collectApprox"+id,true).putBoolean("collectDay"+id,false);
                matched++;
            }catch(Exception ignored){}
            for(Map.Entry<String,String> e:keyToZhId.entrySet()){
                Long ts=ranks.get(e.getKey());
                if(ts!=null)ed.putLong("zhCollectAt"+e.getValue(),ts).putBoolean("zhCollectApprox"+e.getValue(),true).putBoolean("zhCollectDay"+e.getValue(),false);
            }
            ed.apply();
            return matched==0?"未匹配到书架已有文章":"已按清单顺序校准 "+matched+" 篇文章";
        },true);
    }
    void retryAllMissingImages(){
        String ua=WebSettings.getDefaultUserAgent(this);
        background(()->{
            File[] all=items();
            int fixedArticles=0,fixedImgs=0,deadImgs=0,stillMissingArticles=0;
            for(File d:all){
                if(Thread.currentThread().isInterrupted()||!active)break;
                if(inFlight.contains(d.getName()))continue;
                try{
                    JSONObject m=new JSONObject(read(new File(d,"meta")));
                    if(m.optInt("missing")<=0)continue;
                    File linksFile=new File(d,"links");
                    if(!linksFile.isFile()){stillMissingArticles++;continue;}
                    JSONArray links=new JSONArray(read(linksFile));
                    int missed=0,got=0;long remaining=160L<<20;
                    for(int i=0;i<links.length();i++)remaining-=new File(d,"i"+i).length();
                    for(int i=0;i<links.length();i++){
                        if(Thread.currentThread().isInterrupted()||!active){missed+=links.length()-i;break;}
                        File img=new File(d,"i"+i);if(img.exists())continue;
                        File tmp=new File(d,"retry");
                        try{
                            if(i>=400||remaining<1)throw new IOException();
                            downloadWithRetry(links.getString(i),m.getString("url"),ua,tmp,Math.min(16L<<20,remaining));
                            if(!tmp.renameTo(img))throw new IOException();
                            remaining-=img.length();got++;fixedImgs++;
                        }catch(FileNotFoundException dead){
                            missed++;deadImgs++;tmp.delete();
                        }catch(IOException e){missed++;tmp.delete();}
                    }
                    if(got>0||missed!=m.optInt("missing")){
                        m.put("missing",missed);atomic(d,"meta",m.toString());metaCache.invalidate(d.getName());
                        if(missed==0)linksFile.delete();
                    }
                    if(missed==0)fixedArticles++;else stillMissingArticles++;
                }catch(Exception ignored){}
            }
            if(fixedImgs==0&&deadImgs>0)return "无新增补回，"+deadImgs+" 张图片原链已失效（404）";
            return "补图完成：补回 "+fixedImgs+" 张（"+fixedArticles+" 篇完整）"+(stillMissingArticles>0?"，剩余 "+stillMissingArticles+" 篇":"")+(deadImgs>0?"（含 "+deadImgs+" 张 404 失效）":"");
        },true);
    }
    void retryImages(File d,JSONObject m){
        if(inFlight.contains(d.getName())){note("图片正在下载");return;}
        if(!new File(d,"links").exists()){note("旧版未记录图片地址，请从原网页重新保存");return;}
        String ua=WebSettings.getDefaultUserAgent(this);
        background(()->{
            JSONArray links=new JSONArray(read(new File(d,"links")));int missed=0,dead=0;long remaining=160L<<20;
            for(int i=0;i<links.length();i++)remaining-=new File(d,"i"+i).length();
            for(int i=0;i<links.length();i++){
                File img=new File(d,"i"+i);if(img.exists())continue;
                File tmp=new File(d,"retry");
                try{
                    if(i>=400||remaining<1)throw new IOException();
                    downloadWithRetry(links.getString(i),m.getString("url"),ua,tmp,Math.min(16L<<20,remaining));
                    if(!tmp.renameTo(img))throw new IOException();
                    remaining-=img.length();
                }catch(FileNotFoundException nf){missed++;dead++;tmp.delete();}
                catch(IOException e){missed++;tmp.delete();}
            }
            m.put("missing",missed);atomic(d,"meta",m.toString());metaCache.invalidate(d.getName());
            if(missed==0)new File(d,"links").delete();
            runOnUiThread(()->{if(!isDestroyed()&&d.getName().equals(reading))open(d);});
            return missed==0?"图片已补齐":"仍有 "+missed+" 张图片未能下载"+(dead>0?"（"+dead+" 张原链 404 失效）":"");
        },true);
    }
    void atomic(File d,String name,String data)throws IOException{
        File t=new File(d,name+".new");write(t,data);
        Files.move(t.toPath(),new File(d,name).toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
    synchronized void saveEdited(String id,String html){
        if(!id.equals(reading)||html==null)return;if(html.length()>5000000){note("正文过长，未保存编辑");return;}
        try{
            File dir=new File(shelf,id);File body=new File(dir,"body"),old=new File(dir,"original");
            if(!old.exists())atomic(dir,"original",read(body));
            JSONObject m=new JSONObject(read(new File(dir,"meta")));String plain=Html.fromHtml(html,0).toString().trim();
            if(plain.isEmpty()){note("保留至少一个段落");return;}
            m.put("length",plain.length()).put("preview",plain.substring(0,Math.min(plain.length(),120)));
            atomic(dir,"body",html);atomic(dir,"meta",m.toString());new File(dir,"index").delete();metaCache.invalidate(id);open(dir);
        }catch(Exception e){note("编辑保存失败");}
    }
    int cutoutTopPx=0;
    Dialog readerListDlg;
    void readerArticleDrawer(){
        if(reading==null||isDestroyed())return;
        if(readerListDlg!=null&&readerListDlg.isShowing())return;
        Dialog dlg=new Dialog(this,dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar){
            float startX,startY,maxY;
            boolean tracking;
            @Override public boolean dispatchTouchEvent(MotionEvent ev){
                int action=ev.getActionMasked();
                if(action==MotionEvent.ACTION_DOWN){
                    startX=ev.getX();startY=ev.getY();maxY=0;tracking=true;
                }else if(action==MotionEvent.ACTION_CANCEL||ev.getPointerCount()!=1){
                    tracking=false;
                }else if(tracking){
                    float distance=startX-ev.getX();
                    maxY=Math.max(maxY,Math.abs(ev.getY()-startY));
                    if(distance < -dp(12)||maxY>dp(10)&&maxY*1.5f>Math.abs(distance)
                            ||ev.getEventTime()-ev.getDownTime()>650)tracking=false;
                    if(action==MotionEvent.ACTION_UP&&tracking&&distance>=dp(40)){
                        MotionEvent cancel=MotionEvent.obtain(ev);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        try{super.dispatchTouchEvent(cancel);}finally{cancel.recycle();}
                        dismiss();
                        return true;
                    }
                }
                return super.dispatchTouchEvent(ev);
            }
        };
        readerListDlg=dlg;
        LinearLayout root=stack(false);
        GradientDrawable rootBg=shape(PAPER,0);float rr=dp(18);
        rootBg.setCornerRadii(new float[]{0,0,rr,rr,rr,rr,0,0});root.setBackground(rootBg);
        root.setPadding(0,cutoutTopPx,0,0);
        root.setOnApplyWindowInsetsListener((view,insets)->{
            int top=cutoutTopPx;
            if(android.os.Build.VERSION.SDK_INT>=28&&insets.getDisplayCutout()!=null)
                top=Math.max(top,insets.getDisplayCutout().getSafeInsetTop());
            view.setPadding(0,top,0,0);
            return insets;
        });
        String scopeTitle=!query.isEmpty()?"搜索结果":!tag.isEmpty()?"# "+tag:!category.isEmpty()?category:mode==0?"全部文章":filters[mode];
        LinearLayout head=stack(true);head.setPadding(dp(20),dp(14),dp(10),dp(12));
        TextView titleView=label(scopeTitle,16,INK,true);titleView.setSingleLine();titleView.setEllipsize(TextUtils.TruncateAt.END);
        stretch(head,titleView);
        TextView countView=label("",12,MUTED,true);countView.setPadding(dp(8),dp(3),dp(8),dp(3));
        countView.setBackground(shape(SURFACE,10));head.addView(countView);
        TextView backShelf=label("书架",13,MUTED,true);backShelf.setPadding(dp(10),dp(6),dp(10),dp(6));pressable(backShelf,12);
        backShelf.setOnClickListener(v->{dlg.dismiss();home();});
        head.addView(backShelf);
        root.addView(head,MATCH,WRAP);root.addView(rule(),MATCH,1);

        ListView lv=new ListView(this);lv.setDivider(null);lv.setCacheColorHint(Color.TRANSPARENT);
        lv.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        lv.setVerticalScrollBarEnabled(false);
        stretch(root,lv);

        dlg.setContentView(root);
        Window w=dlg.getWindow();
        if(w!=null){
            w.setGravity(Gravity.LEFT|Gravity.TOP);
            w.setBackgroundDrawable(shape(Color.TRANSPARENT,0));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
            w.setDimAmount(.32f);
            if(android.os.Build.VERSION.SDK_INT>=28){
                WindowManager.LayoutParams lp=w.getAttributes();
                lp.layoutInDisplayCutoutMode=android.os.Build.VERSION.SDK_INT>=30
                    ?WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    :WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(lp);
            }
        }
        dlg.setCanceledOnTouchOutside(true);
        dlg.setOnDismissListener(d->{if(readerListDlg==dlg)readerListDlg=null;});
        dlg.show();
        if(w!=null){
            immersive(w);
            w.setLayout(Math.min(dp(380),(int)(getResources().getDisplayMetrics().widthPixels*.84)),MATCH);
        }
        root.requestApplyInsets();

        final int filterMode=mode,orderMode=sort;
        final String filterCategory=category,filterTag=tag,activeQuery=query,curId=reading;
        final boolean ascending=flag("asc","");
        worker.execute(()->{
            Map<File,JSONObject> metas=new HashMap<>();
            List<File> dirs=filteredShelf(metas,false,filterMode,filterCategory,filterTag,activeQuery,orderMode,ascending);
            int curPos=-1;
            for(int i=0;i<dirs.size();i++)if(dirs.get(i).getName().equals(curId)){curPos=i;break;}
            final int focusPos=curPos;
            runOnUiThread(()->{
                if(!dlg.isShowing()||isDestroyed())return;
                countView.setText(dirs.size()+" 篇");
                if(dirs.isEmpty()){
                    TextView empty=label("这里还没有文章",14,MUTED,false);
                    empty.setGravity(Gravity.CENTER);empty.setPadding(dp(20),dp(48),dp(20),dp(20));
                    root.addView(empty,MATCH,WRAP);
                }
                lv.setAdapter(new BaseAdapter(){
                    public int getCount(){return dirs.size();}
                    public Object getItem(int i){return dirs.get(i);}
                    public long getItemId(int i){return i;}
                    public View getView(int i,View old,ViewGroup parent){
                        File f=dirs.get(i);String id=f.getName();JSONObject m=metas.get(f);
                        boolean active=id.equals(curId),done=flag("done",id);
                        LinearLayout wrap=stack(false);wrap.setPadding(dp(10),dp(3),dp(10),dp(3));
                        LinearLayout row=stack(false);row.setPadding(dp(12),dp(10),dp(12),dp(10));
                        pressable(row,12,active?SURFACE:Color.TRANSPARENT);
                        TextView t=label(title(m,id),15,active?INK:(done?MUTED:INK),active);
                        t.setMaxLines(2);t.setEllipsize(TextUtils.TruncateAt.END);t.setLineSpacing(0,1.22f);
                        row.addView(t);
                        StringBuilder sub=new StringBuilder();
                        if(flag("star",id))sub.append("★ ");
                        String src=m.optString("source");
                        if(!src.isEmpty())sub.append(src);
                        String od=originalDate(m,null);
                        if(!od.isEmpty()){if(sub.length()>0)sub.append(" · ");sub.append(od);}
                        int pct=prefs.getInt("pct"+id,0);
                        if(pct>0){if(sub.length()>0)sub.append(" · ");sub.append(pct).append("%");}
                        if(sub.length()>0){
                            TextView s=label(sub.toString(),12,MUTED,false);s.setSingleLine();s.setEllipsize(TextUtils.TruncateAt.END);
                            s.setPadding(0,dp(4),0,0);row.addView(s);
                        }
                        wrap.addView(row,MATCH,WRAP);
                        return wrap;
                    }
                });
                if(focusPos>=0)lv.setSelectionFromTop(focusPos,dp(160));
                lv.setOnItemClickListener((p,v,i,l)->{
                    File target=dirs.get(i);
                    dlg.dismiss();
                    if(!target.getName().equals(reading))open(target);
                });
            });
        });
    }
    LinearLayout sidePanel;
    @Override public void onConfigurationChanged(android.content.res.Configuration c){
        super.onConfigurationChanged(c);repaint();
        updateTabletPanel();
        if(readerBottom!=null)readerActions();
    }
    void tabletList(LinearLayout pane,WebView owner){
        sidePanel=pane;
        pane.setBackgroundColor(dark?0xff191919:0xfff7f7f7);
        pane.addView(action("返回全部文章",this::home));
        ListView list=new ListView(this);stretch(pane,list);
        updateTabletPanel();
        worker.execute(()->{
            List<File> docs=new ArrayList<>();List<String> names=new ArrayList<>();
            File[] dirs=items();Arrays.sort(dirs,(a,b)->b.getName().compareTo(a.getName()));
            for(File f:dirs)try{String title=title(new JSONObject(read(new File(f,"meta"))),f.getName());names.add(title);docs.add(f);}catch(Exception ignored){}
            runOnUiThread(()->{
                if(owner!=web)return;
                list.setAdapter(new BaseAdapter(){
                    public int getCount(){return names.size();}
                    public Object getItem(int i){return docs.get(i);}
                    public long getItemId(int i){return i;}
                    public View getView(int i,View old,ViewGroup parent){
                        boolean selected=docs.get(i).getName().equals(reading);
                        TextView t=label(names.get(i),15,selected?INK:(flag("done",docs.get(i).getName())?MUTED:INK),selected);
                        pad(t,14,12);t.setMaxLines(3);t.setEllipsize(TextUtils.TruncateAt.END);t.setLineSpacing(0,1.22f);
                        pressable(t,12,selected?SURFACE:Color.TRANSPARENT);
                        LinearLayout wrap=stack(false);wrap.setPadding(dp(8),dp(2),dp(8),dp(2));
                        wrap.addView(t,MATCH,WRAP);return wrap;
                    }
                });
                list.setSelection(Math.max(0,docs.indexOf(current)));
                list.setOnItemClickListener((p,v,i,l)->open(docs.get(i)));
            });
        });
    }
}
