package studio.leaf.reader;

import java.util.*;
import java.util.function.Predicate;
import java.util.regex.*;

/** Normalize shared links without converting 19-digit IDs to numbers. */
final class ZhLinks {
    static final Pattern TEXT_URL=Pattern.compile("https?://[^\\s<>【】《》「」。，]+",Pattern.CASE_INSENSITIVE);
    // Split adjacent shared links separated by punctuation or Markdown link boundaries.
    private static final Pattern BETWEEN=Pattern.compile(
        "[,;；、|)）\\]】!！？，。…：](?=https?://)|\\)(?=\\[[^\\]\\r\\n]{1,500}\\]\\(https?://)",
        Pattern.CASE_INSENSITIVE);
    static String separate(String text){return BETWEEN.matcher(text).replaceAll(" ");}
    private static final Pattern LINK=Pattern.compile(
        "(?i:https?://(?:(?:www|m|zhuanlan)\\.)?zhihu\\.com)"+
        "(/(?:question/[0-9]+(?:/answer/[0-9]+)?|pin/[0-9]+|(?:p|tardis/zm/art)/[0-9]+))"+
        "/*(?:[?#][^\\s]*)?[)）\\]】,，。;；!！、…？：”’]*");
    static String canonical(String address){
        if(address==null)return null;
        Matcher match=LINK.matcher(address);
        if(!match.matches())return null;
        String path=match.group(1);
        if(path.startsWith("/p/")||path.startsWith("/tardis/"))
            return "https://zhuanlan.zhihu.com/p/"+path.substring(path.lastIndexOf('/')+1);
        return "https://www.zhihu.com"+path;
    }
    static String identity(String canonical){
        int answer=canonical.indexOf("/answer/");
        return canonical.substring(answer>=0?answer:canonical.indexOf('/',8));
    }

    // A partially rendered list must never mark the entire folder as checked.
    static String verifiedRevision(String revision,int uniqueItems){
        return revision!=null&&uniqueItems>0&&revision.matches("[0-9]{13}-"+uniqueItems)?revision:"";
    }

    static final class Batch {
        final LinkedHashMap<String,String> selected=new LinkedHashMap<>();
        final Set<String> duplicates=new HashSet<>();
        final List<String> other=new ArrayList<>();
        Batch(Collection<String> input,Predicate<String> imported){
            Set<String> seen=new HashSet<>();
            for(String item:input){
                String url=canonical(item);
                if(url==null){other.add(item);continue;}
                String key=identity(url);
                if(!seen.add(key))continue;
                if(imported.test(key))duplicates.add(key);
                else selected.put(url,"");
            }
        }
    }
}
