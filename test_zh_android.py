"""Build isolated QA package with local, network-intercepted WebView fixtures. No user credentials."""
from pathlib import Path
import shutil,subprocess
p=Path('qa5');p.mkdir(exist_ok=True)
for src in ('ArticleSwap.java','Archive.java','ManduMarks.java','ManduImport.java','LanBlocks.java','LanSync.java','LanLobby.java','LanIdentity.java','ShelfMerge.java','Search.java','ShelfIndex.java','MarkdownExport.java','AndroidManifest.xml','build.sh','res','assets','Main.java','PendingImport.java','ZhLinks.java','Zhihu.java','XhsFocus.java','BiliFocus.java','XFocus.java','DyFocus.java','ZhFocus.java','ListPicker.java','FocusHub.java'):
 if Path(src).is_dir():shutil.copytree(src,p/src,dirs_exist_ok=True)
 else:shutil.copy(src,p/src)
m=p/'AndroidManifest.xml'
m.write_text(m.read_text().replace('package="studio.leaf.reader"', 'package="studio.leaf.reader.zhqa"').replace('android:name=".Main"','android:name="studio.leaf.reader.Main"').replace('android:label="拾页"','android:label="拾页测试"'))
m=p/'Main.java'
m.write_text(m.read_text().replace('home();autoBackup();','''int runMode=getIntent().getIntExtra("pass",1);
        prefs.edit().putBoolean("zhAuto",runMode<10).apply();
        if(runMode==15){
            try{
                prefs.edit().putBoolean("zhMigrated06",true).putBoolean("zhChecked07",false).putBoolean("zhResume",false)
                    .putString("marks101",new JSONArray().put(new JSONObject().put("text","测试摘录")).toString()).putString("tag101","测试笔记").putBoolean("star102",true).apply();
                String[] testUrls={"https://www.zhihu.com/question/7/answer/1987654321098765432","https://zhuanlan.zhihu.com/p/809","https://zhuanlan.zhihu.com/p/810","https://zhuanlan.zhihu.com/p/811","https://zhuanlan.zhihu.com/p/909"};
                String[] old={"知势榜艺术领域上榜答主","随笔作者 记录沿途的日常生活","短文要保留","已经自己修改","内容未取得"};
                for(int i=0;i<5;i++){
                    File dir=new File(shelf,""+(101+i));dir.mkdirs();
                    write(new File(dir,"meta"),new JSONObject().put("title","样例 "+i).put("source","知乎").put("url",testUrls[i]).put("preview",old[i]).put("length",old[i].length()).put("date","10月30日").toString());
                    write(new File(dir,"body"),"<span>"+old[i]+"</span>");
                    prefs.edit().putBoolean("zhSeen"+Zhihu.identity(testUrls[i]),true).apply();
                    if(i==3)write(new File(dir,"original"),"我的修改前备份");
                }
                LinkedHashMap<String,String> queue=new LinkedHashMap<>();queue.put("https://www.zhihu.com/pin/777","队列未变");saveSyncQueue(queue);
                storeLinks(Arrays.asList("https://example.org/keep"));
            }catch(Exception e){throw new RuntimeException(e);}
        }else if(runMode==14){
            storeLinks(Arrays.asList("https://www.zhihu.com/question/7/answer/1987654321098765432","https://zhuanlan.zhihu.com/p/809","https://www.zhihu.com/pin/123","https://example.org/keep"));
        }else if(runMode==10){
            storeLinks(Arrays.asList("https://www.zhihu.com/question/7/answer/1987654321098765432?from=txt","https://www.zhihu.com/question/7/answer/1987654321098765432","https://zhuanlan.zhihu.com/p/909","https://zhuanlan.zhihu.com/p/809","https://www.zhihu.com/pin/123","https://example.org/keep"));
            screen.post(()->allZh());
        }else if(runMode==11){
            screen.post(()->routeLinks(Arrays.asList("https://www.zhihu.com/question/7/answer/1987654321098765432?x=1","https://zhuanlan.zhihu.com/p/809","https://www.zhihu.com/pin/123","https://www.zhihu.com/pin/100","https://www.zhihu.com/pin/101")));
        }else if(runMode==12){
            screen.post(()->startDirect(Arrays.asList("https://www.zhihu.com/pin/102","https://www.zhihu.com/pin/103")));
        }else if(runMode==13){
            screen.post(()->{
                List<String> batch=new ArrayList<>();
                for(int i=500;i<520;i++)batch.add("https://www.zhihu.com/pin/"+i);
                startDirect(batch);
            });
        }else if(runMode<10)storeLinks(Arrays.asList("https://example.org/keep"));
        home();autoBackup();'''))
m=p/'Zhihu.java'
s=m.read_text().replace('return new WebViewClient(){',r'''return new WebViewClient(){
        @Override public WebResourceResponse shouldInterceptRequest(WebView w, WebResourceRequest r){
            String path=r.getUrl().getPath(),body="";
            int run=a.getIntent().getIntExtra("pass",1);
            String answer="/question/7/answer/1987654321098765432";
            String common="<div class='AnswerItem'><a href='"+answer+"?utm_source=test'>如何做好读书笔记？</a></div>";
            if(path.equals("/collections/mine")){
                body="<h2><a href='/collection/1'>读书</a></h2><h2><a href='/collection/2'>技术</a></h2><aside><a href='/collection/91'>推荐</a></aside>";
                if(run==4)body="<div class='SignFlow'>请先登录</div>";
            }else if(path.equals("/collection/1")){
                body="<h1>读书</h1><div class='List'>"+common+"<a href='/pin/888'>已有待读</a></div><div class='Pagination'><button onclick=\"document.querySelector('.List').innerHTML=document.querySelector('template').innerHTML;this.disabled=true\">下一页</button></div><template><a href='https://zhuanlan.zhihu.com/p/809'>文章</a></template>";
            }else if(path.equals("/collection/2")){
                body="<h1>技术</h1>"+common;
                if(run>=3)body+="<h2><a href='/pin/123'>新想法</a></h2>";
            }else if(path.equals(answer)){
                body="<h1>如何做好读书笔记？</h1><div class='AnswerItem' data-id='1987654321098765432'><div class='RichText'>保留原文和阅读时写下的感想，</div><button onclick=\"this.previousElementSibling.textContent+='再把摘录按主题归类。';this.remove()\">阅读全文</button></div>";
            }else if(path.equals("/p/809")){
                body="<h1>代码中的可读性</h1><div class='Post-RichText'><p>用简单的命名把代码的用途讲清楚，让阅读的人理解设计决策。</p></div>";
            }else if(path.equals("/p/909")){
                body="<h1>正文失效</h1><p>找不到相应文章。</p>";
            }else if(path.equals("/pin/102")){
                body="<div class='SignFlow'>请先登录</div>";
            }else if(path.startsWith("/pin/")&&!path.equals("/pin/123")){
                body="<h1>阅读摘录 "+path.substring(5)+"</h1><div class='PinItem' data-id='"+path.substring(5)+"'><div class='RichText'>阅读摘录是积累思考的方式之一，保留本次阅读过程中最值得重读的文字。</div></div>";
            }else if(path.equals("/pin/123")){
                body="<h1>阅读随笔</h1><div class='PinItem' data-id='123'><div class='RichText'>每次重读一篇文章，都可能收获一些新的理解。</div></div>";
            }
            if(run==15){
                if(path.equals(answer))body="<h1>笔记</h1><div class='AnswerItem' data-id='1987654321098765432'><div class='AuthorInfo'><span class='RichText ztext'>知势榜艺术领域上榜答主</span></div><div class='RichContent-inner'><span class='RichText ztext'><p>第一段，保留正文和<strong>重点</strong>。</p><p>第二段保留完整的阅读笔记。</p></span></div></div>";
                if(path.equals("/p/809"))body="<div class='Post-Author'><span class='RichText ztext'>随笔作者 记录沿途的日常生活</span></div>"+body;
                if(path.equals("/p/810"))body="<div class='AuthorInfo'>另一个作者</div><div class='Post-RichText'><p>正常短文不应该变成这个长段落，仍需保留原样。</p></div>";
                if(path.equals("/p/909"))body="<div class='AuthorInfo'><span class='RichText ztext'>只有个人简介的文章页面</span></div>";
            }
            String html="<html><meta charset='utf-8'><body><main>"+body+"</main></body></html>";
            android.util.Log.i("LeafSync","GET "+path);
            return new WebResourceResponse("text/html","utf-8",new ByteArrayInputStream(html.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        }''')
s=s.replace('void status(String text){','void status(String text){android.util.Log.i("LeafSync",text);').replace('if(manual||added>0||failed>0)',r'''int count=0;
        for(File f:a.items())if(CATEGORY.equals(a.field("cat",f.getName()))&&new File(f,"body").length()>0&&a.flag("star",f.getName()))count++;
        boolean full=false;
        for(File f:a.items())try{if(Main.read(new File(f,"body")).contains("再把摘录按主题归类"))full=true;}catch(Exception ignore){}
        android.util.Log.i("LeafSync","full="+full+" web="+(a.web!=null)+" queued="+a.syncQueue().size()+" ms="+(android.os.SystemClock.elapsedRealtime()-began));
        android.util.Log.i("LeafSync","DONE pass="+a.getIntent().getIntExtra("pass",1)+" count="+count+" added="+added+" pending="+a.links().size()+" "+result);
        if(manual||added>0||failed>0)''')
s=s.replace("final Main a;","final Main a; final long began=android.os.SystemClock.elapsedRealtime();")
s=s.replace('if(selectedRepair==null)a.prefs.edit()',r'''if(a.getIntent().getIntExtra("pass",0)==15){
                try{
                    boolean ok=added==2&&failed==1&&skipped==1&&a.syncQueue().size()==1&&a.links().size()==1
                       &&a.field("tag","101").equals("测试笔记")&&a.flag("star","102")&&a.field("marks","101").contains("测试摘录")
                       &&Main.read(new File(a.shelf,"101/body")).contains("第二段")
                       &&Main.read(new File(a.shelf,"101/original")).contains("上榜答主")
                       &&Main.read(new File(a.shelf,"102/body")).contains("简单的命名")
                       &&Main.read(new File(a.shelf,"102/meta")).contains("10月30日")
                       &&Main.read(new File(a.shelf,"103/body")).contains("短文要保留")
                       &&Main.read(new File(a.shelf,"104/body")).contains("已经自己修改")
                       &&Main.read(new File(a.shelf,"105/body")).contains("内容未取得");
                    android.util.Log.i("LeafSync","REPAIR ok="+ok+" saved="+added+" failed="+failed+" skipped="+skipped+" why="+why);
                }catch(Exception e){android.util.Log.e("LeafSync","QA failed",e);}
            }
            if(selectedRepair==null)a.prefs.edit()''')
m.write_text(s)
subprocess.run(['bash','build.sh','qa'],cwd=p,check=True)
