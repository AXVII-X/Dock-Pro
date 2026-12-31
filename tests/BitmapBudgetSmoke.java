package com.axvii.docpro;
public final class BitmapBudgetSmoke {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        long heap=64L*1024*1024;
        check(BitmapBudget.pixels(heap)==2097152L);
        float s=BitmapBudget.scale(4000,4000,1f,3200,heap);
        check(s>0&&s<.4f);
        check(4000d*4000*s*s<=BitmapBudget.pixels(heap)+1);
        check(BitmapBudget.scale(400,200,1f,3200,heap)==1f);
        check(BitmapBudget.scale(4000,1000,1f,2000,512L*1024*1024)==.5f);
        check(BitmapBudget.pixels(512L*1024*1024)==8000000L);
        System.out.println("Bitmap budget tests passed.");
    }
}
