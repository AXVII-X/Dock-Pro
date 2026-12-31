package com.axvii.docpro;
import java.util.*;
public class SearchMatcherSmoke {
    static void expect(String raw,String q,int count){
        List<SearchMatcher.Span> hits=SearchMatcher.find(raw,q,100,()->false);
        if(hits.size()!=count)throw new AssertionError(q+": expected "+count+" got "+hits.size());
        for(SearchMatcher.Span x:hits)if(x.start<0||x.end>raw.length()||x.start>=x.end)throw new AssertionError("Invalid highlight offset");
    }
    public static void main(String[] args){
        expect("Amaresh DAS\nAmaresh    Das","amaresh das",2);
        expect("নাম: অমরেশ দাস","অমরেশ দাস",1);
        expect("Roll: ১২৩৪৫৬ / ID: 123-456","123456",2);
        expect("Roll: 123456 / ID: ১২৩-৪৫৬","১২৩৪৫৬",2);
        expect("Phone 123 456","123-456",1);
        expect("123 hello 456","123456",0);
        expect("Grade 12345","234",1);
        expect("Name: José","JOSE\u0301",1);
        expect("oﬃce","office",1);
        expect("A\u00a0B","A B",1);
        expect("০০১২৩","00123",1);
        expect("abc","abc",1);
        expect("abc","x",0);
        expect("123","",0);
        String raw="ID: ১২৩-৪৫৬!";
        SearchMatcher.Span hit=SearchMatcher.find(raw,"123456",1,()->false).get(0);
        if(!raw.substring(hit.start,hit.end).equals("১২৩-৪৫৬"))throw new AssertionError("Highlight range");
        if(!SearchMatcher.find("123", "123",100,()->true).isEmpty())throw new AssertionError("Cancellation");
        System.out.println("Search normalization tests passed.");
    }
}
