package studio.leaf.reader;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
        backup(stream,dirs,props,null);
    }
    static void backup(OutputStream stream,File[] dirs,Map<String,String> props,Count count)throws IOException{
        Arrays.sort(dirs,Comparator.comparing(File::getName));
        int done=0;
        try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(stream))){
            zip.setLevel(2);put(zip,"Leaf-3",Integer.toString(dirs.length).getBytes(StandardCharsets.UTF_8));
            for(File dir:dirs){
                if(count!=null)count.update(done++,dirs.length);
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
            for(File dir:dirs)put(zip,dir.getName()+"/prefs",props.get(dir.getName()).getBytes(StandardCharsets.UTF_8));
            if(count!=null)count.update(done,dirs.length);
            put(zip,"Complete",new byte[]{1});
        }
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
