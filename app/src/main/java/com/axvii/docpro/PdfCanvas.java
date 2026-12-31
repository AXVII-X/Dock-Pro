package com.axvii.docpro;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/** A page surface with pinch zoom, double-tap zoom and bounded pan. */
final class PdfCanvas extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private Bitmap bitmap;
    private java.util.List<PdfSearch.Hit> highlights=java.util.Collections.emptyList();
    private PdfSearch.Hit activeHighlight;
    void highlights(java.util.List<PdfSearch.Hit> hits,PdfSearch.Hit active){highlights=hits;activeHighlight=active;invalidate();}
    private float zoom=1,x,y,base=1,lastX,lastY,startX,startY;private boolean scaled,locked,night;
    private int bg=0xffe6e8ef;
    private final ScaleGestureDetector pinch;private final GestureDetector gestures;
    interface Navigate {void change(int delta);}
    private final Navigate nav;
    PdfCanvas(Context c,Navigate nav){
        super(c);this.nav=nav;setContentDescription("PDF page. Pinch to zoom. Swipe at fit size to change page.");
        pinch=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScaleBegin(ScaleGestureDetector d){scaled=true;return !locked&&bitmap!=null;}
            @Override public boolean onScale(ScaleGestureDetector d){setZoom(zoom*d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;}
        });
        gestures=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onDoubleTap(MotionEvent e){if(!locked)setZoom(zoom>1.05f?1:2.4f,e.getX(),e.getY());return true;}
        });
        setFocusable(true);
    }
    void page(Bitmap b){boolean preserve=locked&&bitmap!=null&&b!=null;if(bitmap!=null&&bitmap!=b)bitmap.recycle();bitmap=b;if(preserve){recompute();clamp();}else fit();invalidate();}
    void close(){page(null);}
    void night(boolean yes){night=yes;invalidate();}
    void background(int color){bg=color;invalidate();}
    void lock(boolean yes){locked=yes;}
    void zoomBy(float factor){if(!locked)setZoom(zoom*factor,getWidth()/2f,getHeight()/2f);}
    void fit(){zoom=1; x=y=0; recompute();clamp();invalidate();}
    private void recompute(){if(bitmap!=null&&getWidth()>0&&getHeight()>0)base=Math.min(getWidth()/(float)bitmap.getWidth(),getHeight()/(float)bitmap.getHeight());}
    private void clamp(){
        if(bitmap==null)return;float w=bitmap.getWidth()*base*zoom,h=bitmap.getHeight()*base*zoom;
        float mx=Math.max(0,(w-getWidth())/2),my=Math.max(0,(h-getHeight())/2);
        x=Math.max(-mx,Math.min(mx,x));y=Math.max(-my,Math.min(my,y));
    }
    private void setZoom(float z,float fx,float fy){
        if(bitmap==null)return;
        float old=zoom;zoom=Math.max(1,Math.min(6,z));float ratio=zoom/old;
        x=(x+getWidth()/2f-fx)*ratio+fx-getWidth()/2f;y=(y+getHeight()/2f-fy)*ratio+fy-getHeight()/2f;
        clamp();invalidate();
    }
    @Override protected void onSizeChanged(int w,int h,int ow,int oh){super.onSizeChanged(w,h,ow,oh);recompute();clamp();}
    @Override protected void onDraw(Canvas c){
        c.drawColor(bg);if(bitmap==null||bitmap.isRecycled())return;
        float w=bitmap.getWidth()*base*zoom,h=bitmap.getHeight()*base*zoom;
        float l=(getWidth()-w)/2+x,t=(getHeight()-h)/2+y;
        if(night){float[] invert={-1,0,0,0,255,0,-1,0,0,255,0,0,-1,0,255,0,0,0,1,0};paint.setColorFilter(new ColorMatrixColorFilter(invert));}else paint.setColorFilter(null);
        c.drawBitmap(bitmap,null,new RectF(l,t,l+w,t+h),paint);
        if(!highlights.isEmpty()){
            c.save();c.clipRect(l,t,l+w,t+h);paint.setColorFilter(null);
            for(PdfSearch.Hit hit:highlights){
                paint.setColor(hit==activeHighlight?0xaaFF9800:0x88FFDE43);
                for(RectF b:hit.bounds)c.drawRect(l+b.left*w,t+b.top*h,l+b.right*w,t+b.bottom*h,paint);
            }
            paint.setColor(Color.WHITE);c.restore();
        }
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(bitmap==null)return true;gestures.onTouchEvent(e);pinch.onTouchEvent(e);
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN: startX=lastX=e.getX();startY=lastY=e.getY();scaled=false;break;
            case MotionEvent.ACTION_POINTER_DOWN: scaled=true;break;
            case MotionEvent.ACTION_MOVE:
                if(!pinch.isInProgress()&&!scaled&&zoom>1.01f){x+=e.getX()-lastX;y+=e.getY()-lastY;clamp();invalidate();}
                lastX=e.getX();lastY=e.getY();break;
            case MotionEvent.ACTION_UP:
                float dx=e.getX()-startX,dy=e.getY()-startY,threshold=70*getResources().getDisplayMetrics().density;
                if(!scaled&&zoom<=1.01f&&Math.max(Math.abs(dx),Math.abs(dy))>threshold){
                    if(Math.abs(dx)>=Math.abs(dy))nav.change(dx<0?1:-1);else nav.change(dy<0?1:-1);
                }
                performClick();break;
        }return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
}

