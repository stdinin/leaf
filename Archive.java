package studio.leaf.reader;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

final class Archive {
    static final String ENTRY="[0-9]{1,17}/(meta|body|prefs|i[0-9]{1,5}|original|snapshot|links)";
    static long copy(InputStream in,OutputStream out,long limit)throws IOException{
        byte[] b=new byte[32768];long total=0;int n;
        while((n=in.read(b))!=-1){
            if((total+=n)>limit||Thread.currentThread().isInterrupted())throw new IOException("文件过大或已取消");
            out.write(b,0,n);
        }
        return total;
    }
    static void deleteTree(File path){
        File[] children=path.listFiles();
        if(children!=null)for(File child:children)deleteTree(child);
        path.delete();
    }
    interface Count {void update(int done,int all)throws IOException;}
    static ZipEntry stable(String key){ZipEntry e=new ZipEntry(key);e.setTime(946684800000L);return e;}
    static void put(ZipOutputStream z,String key,byte[] data)throws IOException{
        z.putNextEntry(stable(key));z.write(data);z.closeEntry();
    }
    static void backup(OutputStream stream,File[] dirs,Map<String,String> props)throws IOException{
        backup(stream,dirs,props,null,null);
    }
    static void backup(OutputStream stream,File[] dirs,Map<String,String> props,Count count)throws IOException{
        backup(stream,dirs,props,count,null);
    }
    static void backup(OutputStream out,File[] dirs,Map<String,String> states,Count counter,List<String> skipped)throws IOException{
        File[] sorted=dirs.clone();
        Arrays.sort(sorted,Comparator.comparing(f->f==null?"":f.getName()));
        List<File> healthy;
        if(skipped==null){
            healthy=Arrays.asList(sorted);
        }else{
            healthy=new ArrayList<>(sorted.length);
            for(File dir:sorted){
                if(healthyDir(dir,states))healthy.add(dir);
                else skipped.add(dir==null?"unknown":dir.getName());
            }
            if(sorted.length>0&&healthy.isEmpty())throw new IOException("文章文件缺失，没有可备份的有效文章");
        }
        int done=0;
        try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(out))){
            zip.setLevel(2);put(zip,"Leaf-3",Integer.toString(healthy.size()).getBytes(StandardCharsets.UTF_8));
            for(File dir:healthy){
                if(counter!=null)counter.update(done++,healthy.size());
                String prefix=dir.getName()+"/";
                if(!new File(dir,"body").isFile()||!new File(dir,"meta").isFile())throw new IOException("文章文件缺失");

                File[] fs=dir.listFiles();if(fs==null)throw new IOException();
                Arrays.sort(fs,Comparator.comparing(File::getName));
                for(File f:fs){
                    String key=prefix+f.getName();
                    if(!f.isFile()||!key.matches(ENTRY)||f.getName().equals("prefs"))continue;
                    zip.setLevel(f.getName().matches("i[0-9]+")?0:2);
                    zip.putNextEntry(stable(key));
                    try(InputStream in=new FileInputStream(f)){copy(in,zip,64L<<20);}
                    zip.closeEntry();
                }
            }
            zip.setLevel(2);
            for(File dir:healthy)put(zip,dir.getName()+"/prefs",states.get(dir.getName()).getBytes(StandardCharsets.UTF_8));
            if(counter!=null)counter.update(done,healthy.size());
            put(zip,"Complete",new byte[]{1});
        }
    }
    private static boolean healthyDir(File dir,Map<String,String> states){
        if(dir==null||!dir.isDirectory()||!dir.getName().matches("[0-9]{1,17}"))return false;
        if(states==null||states.get(dir.getName())==null)return false;
        File body=new File(dir,"body"),meta=new File(dir,"meta");
        if(!body.isFile()||body.length()>(64L<<20)||!healthyMeta(meta))return false;
        try(InputStream in=new FileInputStream(body)){}catch(IOException e){return false;}
        return dir.listFiles()!=null;
    }
    private static boolean healthyMeta(File meta){
        if(!meta.isFile()||meta.length()<=1||meta.length()>(16L<<20))return false;
        try{
            byte[] data=Files.readAllBytes(meta.toPath());
            String s=StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(data)).toString();
            if(s.startsWith("\uFEFF"))s=s.substring(1);
            int[] p={ws(s,0)};
            return p[0]<s.length()&&s.charAt(p[0])=='{'&&jsonObj(s,p,0)&&ws(s,p[0])==s.length();
        }catch(IOException e){return false;}
    }
    private static int ws(String s,int i){
        while(i<s.length()){
            char c=s.charAt(i);
            if(c==' '||c=='\t'||c=='\n'||c=='\r')i++;else break;
        }
        return i;
    }
    private static boolean jsonObj(String s,int[] p,int d){
        if(d>64||p[0]>=s.length()||s.charAt(p[0])!='{')return false;
        p[0]=ws(s,p[0]+1);
        if(p[0]<s.length()&&s.charAt(p[0])=='}'){p[0]++;return true;}
        while(true){
            if(!jsonStr(s,p))return false;
            p[0]=ws(s,p[0]);
            if(p[0]>=s.length()||s.charAt(p[0])!=':')return false;
            p[0]=ws(s,p[0]+1);
            if(!jsonVal(s,p,d+1))return false;
            p[0]=ws(s,p[0]);
            if(p[0]>=s.length())return false;
            char c=s.charAt(p[0]++);
            if(c=='}')return true;
            if(c!=',')return false;
            p[0]=ws(s,p[0]);
        }
    }
    private static boolean jsonArr(String s,int[] p,int d){
        if(d>64||p[0]>=s.length()||s.charAt(p[0])!='[')return false;
        p[0]=ws(s,p[0]+1);
        if(p[0]<s.length()&&s.charAt(p[0])==']'){p[0]++;return true;}
        while(true){
            if(!jsonVal(s,p,d+1))return false;
            p[0]=ws(s,p[0]);
            if(p[0]>=s.length())return false;
            char c=s.charAt(p[0]++);
            if(c==']')return true;
            if(c!=',')return false;
            p[0]=ws(s,p[0]);
        }
    }
    private static boolean jsonStr(String s,int[] p){
        int i=p[0],n=s.length();
        if(i>=n||s.charAt(i++)!='"')return false;
        while(i<n){
            char c=s.charAt(i++);
            if(c=='"'){p[0]=i;return true;}
            if(c<0x20)return false;
            if(c=='\\'){
                if(i>=n)return false;
                char e=s.charAt(i++);
                if(e=='u'){
                    if(i+4>n)return false;
                    for(int k=0;k<4;k++){
                        char h=s.charAt(i++);
                        if(!((h>='0'&&h<='9')||(h>='a'&&h<='f')||(h>='A'&&h<='F')))return false;
                    }
                }else if("\"\\/bfnrt".indexOf(e)<0)return false;
            }
        }
        return false;
    }
    private static boolean jsonVal(String s,int[] p,int d){
        int i=p[0],n=s.length();
        if(i>=n)return false;
        char c=s.charAt(i);
        if(c=='{')return jsonObj(s,p,d);
        if(c=='[')return jsonArr(s,p,d);
        if(c=='"')return jsonStr(s,p);
        if(s.startsWith("true",i)){p[0]=i+4;return true;}
        if(s.startsWith("false",i)){p[0]=i+5;return true;}
        if(s.startsWith("null",i)){p[0]=i+4;return true;}
        if(c=='-')i++;
        if(i>=n)return false;
        if(s.charAt(i)=='0')i++;
        else if(s.charAt(i)>='1'&&s.charAt(i)<='9')while(i<n&&s.charAt(i)>='0'&&s.charAt(i)<='9')i++;
        else return false;
        if(i<n&&s.charAt(i)=='.'){
            i++;
            int start=i;
            while(i<n&&s.charAt(i)>='0'&&s.charAt(i)<='9')i++;
            if(i==start)return false;
        }
        if(i<n&&(s.charAt(i)=='e'||s.charAt(i)=='E')){
            i++;
            if(i<n&&(s.charAt(i)=='+'||s.charAt(i)=='-'))i++;
            int start=i;
            while(i<n&&s.charAt(i)>='0'&&s.charAt(i)<='9')i++;
            if(i==start)return false;
        }
        p[0]=i;
        return true;
    }
    static File[] unpack(InputStream stream,File stage)throws IOException{
        if(!stage.mkdir())throw new IOException("暂存目录创建失败");
        Set<String> used=new HashSet<>();
        long budget=Math.min(8L<<30,Math.max(0,stage.getUsableSpace()-(64L<<20)));
        int count=-1;boolean ended=false;
        try(ZipInputStream z=new ZipInputStream(new BufferedInputStream(stream))){
            ZipEntry e;
            while((e=z.getNextEntry())!=null){
                String name=e.getName();
                if(!used.add(name)||ended||used.size()>250000)throw new IOException("备份结构异常");
                if(name.equals("Leaf-3")){
                    ByteArrayOutputStream out=new ByteArrayOutputStream();copy(z,out,8);
                    try{count=Integer.parseInt(out.toString("UTF-8"));}catch(Exception ex){throw new IOException();}
                }else if(name.equals("Complete")){
                    ended=z.read()==1&&z.read()==-1;
                }else{
                    if(count<0||!name.matches(ENTRY))throw new IOException("无法识别的备份条目");
                    File f=new File(stage,name);
                    if(!f.getParentFile().isDirectory()&&!f.getParentFile().mkdir())throw new IOException();
                    try(OutputStream out=new FileOutputStream(f)){
                        budget-=copy(z,out,Math.min(budget,64L<<20));
                    }
                }
                z.closeEntry();
            }
        }
        File[] dirs=stage.listFiles();
        if(!ended||dirs==null||dirs.length!=count)throw new IOException("备份不完整");
        for(File d:dirs)for(String k:new String[]{"body","meta","prefs"})
            if(!new File(d,k).isFile())throw new IOException("记录缺失");
        return dirs;
    }
}
