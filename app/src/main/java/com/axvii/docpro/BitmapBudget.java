package com.axvii.docpro;

/** Bounds bitmap allocations on both low-RAM devices and Android 17 memory-limited apps. */
final class BitmapBudget {
    private BitmapBudget(){}
    static long pixels(long heapBytes){
        return Math.max(262144L,Math.min(8000000L,heapBytes/32L));
    }
    static float scale(int width,int height,float requested,int maxSide,long heapBytes){
        if(width<1||height<1||maxSide<1||requested<=0)throw new IllegalArgumentException("Invalid bitmap dimensions.");
        double byPixels=Math.sqrt(pixels(heapBytes)/(double)((long)width*height));
        return (float)Math.min(requested,Math.min(maxSide/(double)Math.max(width,height),byPixels));
    }
    static float scale(int width,int height,float requested,int maxSide){
        return scale(width,height,requested,maxSide,Runtime.getRuntime().maxMemory());
    }
}
