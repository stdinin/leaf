package studio.leaf.reader;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.text.Html;
import java.io.*;
import java.util.*;

// FTS4 indexes UTF-16 bigrams as ASCII words. Every candidate is verified against the actual string.
final class Search {
    static String gram(String s,int i){
        return "g"+Integer.toHexString((s.charAt(i)<<16)|s.charAt(i+1));
    }
    static String tokens(String s,int count){
        Set<String> values=new LinkedHashSet<>();
        for(int i=0;i+1<s.length()&&values.size()<count;i++)values.add(gram(s,i));
        return android.text.TextUtils.join(" ",values);
    }
    static Set<String> find(Main a,File[] dirs,String term){
        Set<String> result=new HashSet<>();
        String text=term.toLowerCase(Locale.ROOT);
        if(text.isEmpty())return result;
        try(SQLiteDatabase db=a.openOrCreateDatabase("search-v3.db",0,null)){
            db.execSQL("CREATE TABLE IF NOT EXISTS content (id INTEGER PRIMARY KEY, stamp TEXT, body TEXT)");
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS grams USING fts4(words)");
            Map<String,String> old=new HashMap<>();
            try(Cursor c=db.rawQuery("SELECT id,stamp FROM content",null)){while(c.moveToNext())old.put(c.getString(0),c.getString(1));}
            db.beginTransaction();
            try{
                for(File dir:dirs){
                    String id=dir.getName();File f=new File(dir,"body");
                    String stamp=f.length()+"-"+f.lastModified();
                    if(stamp.equals(old.remove(id)))continue;
                    String body=Html.fromHtml(Main.read(f),0).toString().toLowerCase(Locale.ROOT);
                    db.execSQL("INSERT OR REPLACE INTO content VALUES(?,?,?)",new Object[]{id,stamp,body});
                    db.execSQL("DELETE FROM grams WHERE docid=?",new Object[]{id});
                    db.execSQL("INSERT INTO grams(docid,words) VALUES(?,?)",new Object[]{id,tokens(body,Integer.MAX_VALUE)});
                }
                for(String id:old.keySet()){
                    db.execSQL("DELETE FROM content WHERE id=?",new Object[]{id});
                    db.execSQL("DELETE FROM grams WHERE docid=?",new Object[]{id});
                }
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
            String clause="SELECT id FROM content WHERE instr(body,?)>0";
            String[] args={text};
            if(text.length()>=2){
                clause+=" AND id IN (SELECT docid FROM grams WHERE words MATCH ?)";
                args=new String[]{text,tokens(text,12)};
            }
            try(Cursor c=db.rawQuery(clause,args)){while(c.moveToNext())result.add(c.getString(0));}
        }catch(Exception ex){
            for(File dir:dirs)try{
                if(Html.fromHtml(Main.read(new File(dir,"body")),0).toString().toLowerCase(Locale.ROOT).contains(text))result.add(dir.getName());
            }catch(Exception ignored){}
        }
        return result;
    }
}
