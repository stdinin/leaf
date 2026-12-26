"""Produce a side-by-side QA APK with a temporary synthetic shelf. Run on a disposable emulator."""
from pathlib import Path
import os,re,shutil,subprocess
p=Path('qa')
p.mkdir(exist_ok=True)
for src in ('ArticleSwap.java','Archive.java','ManduMarks.java','ManduImport.java','LanBlocks.java','LanSync.java','LanLobby.java','LanIdentity.java','ShelfMerge.java','PendingImport.java','ZhLinks.java','Zhihu.java','XhsFocus.java','BiliFocus.java','XFocus.java','DyFocus.java','ZhFocus.java','ListPicker.java','FocusHub.java','Search.java','ShelfIndex.java','MarkdownExport.java','AndroidManifest.xml','build.sh','res','assets'):
 if Path(src).is_dir():shutil.copytree(src,p/src,dirs_exist_ok=True)
 else:shutil.copy(src,p/src)
m=p/'AndroidManifest.xml'
m.write_text(m.read_text().replace('package="studio.leaf.reader"', 'package="studio.leaf.reader.qa"').replace('android:name=".Main"','android:name="studio.leaf.reader.Main"').replace('android:label="拾页"','android:label="拾页测试"'))
s=Path('Main.java').read_text().replace('home();autoBackup();','''try{
    JSONArray feed=new JSONArray();
    String[] sample={"一篇值得重读的文章，或许只有几行真正打动你。","从屏幕右侧向左滑动，打开多级目录。","请先核对网页域名。需要登录时，在原网页里完成验证。","预览中的文字、图片数量不对时，可以点「选区」，选择段落后逐步扩大范围。","一、收藏一篇文章"};
    for(int j=0;j<sample.length;j++)feed.put(new JSONObject().put("text",sample[j]).put("color",new int[]{5,0,4,1,2}[j]).put("under",j==3).put("time",System.currentTimeMillis()-j*3600000L).put("memo",j==0?"把有用的句子留在这里。":j==2?"保存前先确认内容是否完整。":""));
    prefs.edit().putString("marks1",feed.toString()).commit();
    if(!linkKey("https://www.zhihu.com/question/123/answer/1234567890123456789?utm_source=x").equals(linkKey("https://www.zhihu.com/question/123/answer/1234567890123456789")))throw new Exception("id");
    if(linkKey("https://mp.weixin.qq.com/s?mid=1").equals(linkKey("https://mp.weixin.qq.com/s?mid=2")))throw new Exception("query");
    android.util.Log.i("LeafTest","PASS identity and query keys");
}catch(Exception e){android.util.Log.e("LeafTest","FAIL",e);}
marked=true;home();worker.execute(()->{
    try{
        File d=new File(shelf,"123456");d.mkdirs();
        write(new File(d,"body"),"<p>截取独特标记，离线文章</p>");
        write(new File(d,"meta"),new JSONObject().put("title","示例").put("source","本地").toString());
        write(new File(d,"i0"),"imageData");
        prefs.edit().putString("marks123456","[{\\"text\\":\\"独特\\",\\"memo\\":\\"想法\\"}]").putInt("pct123456",62).putBoolean("star123456",true).commit();
        if(!Search.find(this,items(),"独特标记").contains("123456"))throw new Exception("search");
        if(!Search.find(this,items(),"标").contains("123456"))throw new Exception("single search");
        ByteArrayOutputStream md=new ByteArrayOutputStream();export(md,MD,"123456");
        if(!md.toString("UTF-8").contains("想法"))throw new Exception("md");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();backup(bytes);remove(d);
        prefs.edit().remove("marks123456").remove("pct123456").remove("star123456").commit();
        String msg=restore(new ByteArrayInputStream(bytes.toByteArray()));
        if(!field("marks","123456").contains("想法")||!flag("star","123456")||prefs.getInt("pct123456",0)!=62||!read(new File(d,"i0")).equals("imageData"))throw new Exception("restore");
        android.util.Log.i("LeafTest","PASS Android search, Markdown, backup, restore, notes, progress, image "+msg);
    }catch(Exception e){android.util.Log.e("LeafTest","FAIL",e);}
});''')
s=s.replace('marked=true;home();worker.execute(()->{','''marked=true;home();
if(getIntent().getBooleanExtra("reviewTest",false)){
    String first="https://www.zhihu.com/question/1/answer/1234567890123456789",second="https://www.zhihu.com/question/1/answer/2";
    storeLinks(Arrays.asList(first,second));
    review=new ArrayDeque<>(links());reviewTotal=2;
    browse(review.remove());
}
worker.execute(()->{''')
s=s.replace('int loadId;', '''@Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req){
    String dom="<html><meta charset='utf-8'><body><div class='AnswerItem' data-id='1234567890123456789'><div class='RichText'>Test content for the first article. Verify the Android WebView, status, and the stop on the second page with another id.</div></div></body></html>";
    return new WebResourceResponse("text/html","UTF-8",new ByteArrayInputStream(dom.getBytes(StandardCharsets.UTF_8)));
}
int loadId;''')
s=s.replace('prefs.edit().putString(reviewKey(url),message).apply();','android.util.Log.i("LeafTest","review "+message+" halt="+halt);prefs.edit().putString(reviewKey(url),message).apply();')

(p/'Main.java').write_text(s)
env=dict(os.environ)
if re.match(r'^[A-Za-z]:',env.get('ANDROID_HOME','')):
 env['ANDROID_HOME']='/'+env['ANDROID_HOME'][0].lower()+env['ANDROID_HOME'][2:].replace('\\','/')
subprocess.run([os.environ.get('BASH','bash'),'build.sh','qa'],cwd=p,check=True,env=env)
