package studio.leaf.reader;

import java.io.*;
import java.nio.file.Files;
import java.util.UUID;
import java.util.regex.Pattern;

/** Only numeric directories are visible on the shelf. Publish complete versions by rename. */
final class ArticleSwap {
    private static final String HISTORY="original-media", SAVED=".previous-", BUILD=".editing-";
    private static final Pattern MEDIA=Pattern.compile("i[0-9]+|links|auto-images");

    static File stage(File shelf) throws IOException {
        File dir=new File(shelf,BUILD+UUID.randomUUID());
        if(!dir.mkdir())throw new IOException("无法建立临时目录");
        return dir;
    }
    private static File[] children(File dir)throws IOException{
        File[] files=dir.listFiles();
        if(files==null)throw new IOException("文章目录无法读取");
        return files;
    }
    static synchronized void recover(File shelf){
        File[] dirs=shelf.listFiles();
        if(dirs==null)return;
        for(File dir:dirs){
            String name=dir.getName();
            if(!name.matches("[.]previous-[0-9]+")||!dir.isDirectory())continue;
            File current=new File(shelf,name.substring(SAVED.length()));
            if(!current.exists())dir.renameTo(current);
            else if(complete(current))Archive.deleteTree(dir);
        }
        for(File dir:dirs)if(dir.getName().startsWith(BUILD)&&dir.isDirectory()
                &&System.currentTimeMillis()-dir.lastModified()>86400000L)Archive.deleteTree(dir);
    }
    private static boolean complete(File dir){
        return new File(dir,"body").isFile()&&new File(dir,"meta").length()>0;
    }
    private static void copy(File f,File dst)throws IOException{
        if(f.isDirectory()){
            if(!dst.mkdir())throw new IOException("无法复制原图");
            for(File item:children(f))copy(item,new File(dst,item.getName()));
        }else Files.copy(f.toPath(),dst.toPath());
    }
    private static void copyMedia(File src, File dst)throws IOException{
        for(File item:children(src))if(MEDIA.matcher(item.getName()).matches())
            copy(item,new File(dst,item.getName()));
    }
    static boolean hasMediaHistory(File dir){return new File(dir,HISTORY).isDirectory();}
    static File prepareRestore(File dir)throws IOException{
        File next=stage(dir.getParentFile());
        try{
            File media=hasMediaHistory(dir)?new File(dir,HISTORY):dir;
            copyMedia(media,next);
            copy(new File(dir,"original"),new File(next,"body"));
            copy(new File(media,"meta"),new File(next,"meta"));
            return next;
        }catch(IOException e){Archive.deleteTree(next);throw e;}
    }
    static synchronized void replace(File dir,File next)throws IOException{
        if(!dir.getName().matches("[0-9]+")||!next.getParentFile().equals(dir.getParentFile())||
                !next.getName().startsWith(BUILD)||!complete(dir)||!complete(next))throw new IOException("替换内容不完整");
        File old=new File(dir.getParentFile(),SAVED+dir.getName());
        if(old.exists())throw new IOException("上次替换尚未恢复");
        for(File item:children(dir)){
            String n=item.getName();
            if(MEDIA.matcher(n).matches()||n.equals("meta")||n.equals("body")||n.equals("index")||n.equals(".fetch"))continue;
            copy(item,new File(next,n));
        }
        File original=new File(next,"original");
        if(!original.exists())copy(new File(dir,"body"),original);
        if(!hasMediaHistory(next)){
            File snapshot=new File(next,HISTORY);
            if(!snapshot.mkdir())throw new IOException("无法备份旧图");
            copyMedia(dir,snapshot);
            copy(new File(dir,"meta"),new File(snapshot,"meta"));
        }
        if(!dir.renameTo(old))throw new IOException("原文保留，未能替换");
        if(!next.renameTo(dir)){
            if(!old.renameTo(dir))throw new IOException("请重启拾页以恢复原文");
            throw new IOException("已恢复原文");
        }
        Archive.deleteTree(old);
    }
}
