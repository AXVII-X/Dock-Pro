package com.axvii.docpro;

import java.util.*;
/** Validates one-based page sequences such as 3,1,5-8. No implicit deletion. */
final class PagePlan {
    static List<Integer> parse(String spec,int count){
        if(count<1||count>2000)throw new IllegalArgumentException("PDF must have 1–2000 pages.");
        String s=spec.trim();
        if(s.isEmpty()||s.equalsIgnoreCase("all")){List<Integer> a=new ArrayList<>();for(int i=0;i<count;i++)a.add(i);return a;}
        List<Integer> a=new ArrayList<>();Set<Integer> seen=new HashSet<>();
        for(String part:s.split(",",-1)){
            String[] ends=part.trim().split("-",-1);
            if(ends.length>2||!ends[0].trim().matches("[0-9]{1,5}")||(ends.length==2&&!ends[1].trim().matches("[0-9]{1,5}")))throw new IllegalArgumentException("Use page numbers or ranges, e.g. 3,1,5-8.");
            int start=Integer.parseInt(ends[0].trim()),end=ends.length==2?Integer.parseInt(ends[1].trim()):start;
            if(start<1||end<1||start>count||end>count)throw new IllegalArgumentException("Page number must be between 1 and "+count+".");
            int step=start<=end?1:-1;
            for(int n=start;;n+=step){if(!seen.add(n))throw new IllegalArgumentException("Do not repeat page numbers.");a.add(n-1);if(n==end)break;}
        }
        if(a.isEmpty())throw new IllegalArgumentException("Select at least one page.");return a;
    }
}
