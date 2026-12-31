package com.axvii.docpro;
import java.util.*;
public class PagePlanSmoke {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        check(PagePlan.parse("3,1,5-7",7).equals(Arrays.asList(2,0,4,5,6)));
        check(PagePlan.parse("4-2",4).equals(Arrays.asList(3,2,1)));
        check(PagePlan.parse("",3).equals(Arrays.asList(0,1,2)));
        check(PagePlan.parse("all",3).equals(Arrays.asList(0,1,2)));
        for(String s:Arrays.asList("0","5","1,1","1-2,2","1-","1,","x","-2","3--1")){
            try{PagePlan.parse(s,4);throw new AssertionError("Accepted "+s);}catch(IllegalArgumentException expected){}
        }
        System.out.println("PDF page list tests passed.");
    }
}
