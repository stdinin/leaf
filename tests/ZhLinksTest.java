package studio.leaf.reader;

import java.util.*;
import java.util.regex.Matcher;

public final class ZhLinksTest {
    static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
    static List<String> extract(String text){
        List<String> rows=new ArrayList<>();
        Matcher matcher=ZhLinks.TEXT_URL.matcher(ZhLinks.separate(text));
        while(matcher.find())rows.add(matcher.group());
        return rows;
    }
    public static void main(String[] args){
        String stamp="1700000000000-12";
        check(stamp.equals(ZhLinks.verifiedRevision(stamp,12)),"complete folder");
        check(ZhLinks.verifiedRevision(stamp,11).isEmpty(),"partial folder");
        check(ZhLinks.verifiedRevision(null,12).isEmpty(),"no timestamp");
        check(ZhLinks.verifiedRevision("20261226-12",12).isEmpty(),"day-only update");
        String prefix="https://www.zhihu.com/question/123/answer/";
        String post="https://zhuanlan.zhihu.com/p/777";
        String first="http://m.zhihu.com/question/1/answer/1987654321098765432?utm=x";
        String last="https://zhihu.com/pin/345）";
        check(ZhLinks.identity(ZhLinks.canonical(first)).equals("/answer/1987654321098765432"),"long mobile ID");
        check(ZhLinks.canonical("https://zhihu.com.invalid/p/2")==null,"foreign domain");
        check(ZhLinks.canonical("https://zhihu.com@other.invalid/p/2")==null,"userinfo");
        check(ZhLinks.canonical("https://zhihu.com/p/2/other")==null,"unknown path");
        check(ZhLinks.separate(first+","+post+"；"+last).equals(first+" "+post+" "+last),"adjacent links");
        String a="https://www.zhihu.com/p/1",b="https://zhuanlan.zhihu.com/p/2";
        List<String> pair=Arrays.asList("https://zhuanlan.zhihu.com/p/1",b);
        for(String text:Arrays.asList("[甲]("+a+")[乙]("+b+")",a+"?foo=1！"+b,a+"？"+b,a+"，"+b)){
            List<String> actual=new ArrayList<>();
            for(String raw:extract(text))actual.add(ZhLinks.canonical(raw));
            check(actual.equals(pair),"shared text "+text+" => "+actual);
        }
        check(ZhLinks.canonical(extract(a+"？").get(0)).equals(pair.get(0)),"trailing question mark");
        String redirect="https://example.org/?next="+a;
        check(extract(redirect).equals(Collections.singletonList(redirect)),"embedded URL must stay intact");
        List<String> rows=new ArrayList<>();
        for(int i=0;i<9999;i++)rows.add(prefix+i+"?share=abc");
        rows.add(last);
        long start=System.nanoTime();
        ZhLinks.Batch batch=new ZhLinks.Batch(rows,key->key.startsWith("/answer/"));
        check(batch.duplicates.size()==9999&&batch.selected.size()==1&&batch.selected.containsKey("https://www.zhihu.com/pin/345"),"append");
        System.out.printf("PASS 9999 imported + 1 new, JVM filtering %.1f ms%n",(System.nanoTime()-start)/1e6);
        batch=new ZhLinks.Batch(Arrays.asList(first,post,"https://www.zhihu.com/tardis/zm/art/777",last,"https://example.org"),key->!key.equals("/p/777"));
        check(batch.selected.size()==1&&batch.selected.containsKey(post)&&batch.other.size()==1,"insert + aliases + mixed");
        check(new ZhLinks.Batch(rows,key->true).selected.isEmpty(),"no new entries");
        System.out.println("PASS mobile, aliases, mixed, inserted, unchanged and invalid URLs");
    }
}
