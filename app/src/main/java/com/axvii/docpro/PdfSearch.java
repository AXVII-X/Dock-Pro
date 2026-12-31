package com.axvii.docpro;

import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.graphics.pdf.models.PageMatchBounds;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Offline PDF text search. Bounds are normalized to the rendered page. */
final class PdfSearch {
    static final int LIMIT=10000;
    static final class Hit {
        final int page;
        final List<RectF> bounds;
        Hit(int p,List<RectF> b){page=p;bounds=b;}
    }
    static final class Results {
        final List<Hit> hits=new ArrayList<>();
        boolean limited;
    }
    static Results find(File file,String query,BooleanSupplier cancelled) throws IOException {
        if(query.trim().isEmpty())return new Results();
        if(Build.VERSION.SDK_INT>=35) {
            try{return NativeSearch.find(file,query,cancelled);}
            catch(RuntimeException|IOException e){if(cancelled.getAsBoolean())return new Results();}
        }
        return fallback(file,query,cancelled);
    }
    @android.annotation.TargetApi(35)
    private static final class NativeSearch {
        static Results find(File file,String query,BooleanSupplier cancelled) throws IOException {
            Results r=new Results();
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer renderer=new PdfRenderer(fd)){
                for(int i=0;i<renderer.getPageCount()&&!cancelled.getAsBoolean();i++){
                    try(PdfRenderer.Page p=renderer.openPage(i)){
                        for(PageMatchBounds match:p.searchText(query)){
                            List<RectF> b=new ArrayList<>();
                            for(RectF rect:match.getBounds()){
                                b.add(new RectF(rect.left/p.getWidth(),rect.top/p.getHeight(),
                                    rect.right/p.getWidth(),rect.bottom/p.getHeight()));
                            }
                            r.hits.add(new Hit(i,b));
                            if(r.hits.size()>=LIMIT){r.limited=true;return r;}
                        }
                    }
                }
            }
            return r;
        }
    }
    private static Results fallback(File file,String query,BooleanSupplier cancelled) throws IOException {
        Results result=new Results();
        try(PDDocument doc=PDDocument.load(file,MemoryUsageSetting.setupTempFileOnly().setTempDir(file.getParentFile()))){
            PDFTextStripper extractor=new PDFTextStripper(){
                private final StringBuilder text=new StringBuilder();
                private final List<RectF> positions=new ArrayList<>();
                private float width,height;
                private int index=-1;
                @Override protected void startPage(PDPage p) throws IOException{
                    if(cancelled.getAsBoolean()||result.limited)throw new InterruptedIOException("Search stopped");
                    index++;text.setLength(0);positions.clear();
                    PDRectangle crop=p.getCropBox();int r=((p.getRotation()%360)+360)%360;
                    width=(r==90||r==270)?crop.getHeight():crop.getWidth();
                    height=(r==90||r==270)?crop.getWidth():crop.getHeight();
                    super.startPage(p);
                }
                private void separator(){if(text.length()>0&&text.charAt(text.length()-1)!=' '){text.append(' ');positions.add(null);}}
                @Override protected void writeWordSeparator(){separator();}
                @Override protected void writeLineSeparator(){separator();}
                @Override protected void writeString(String value,List<TextPosition> chars) throws IOException{
                    if(cancelled.getAsBoolean())throw new InterruptedIOException("Search stopped");
                    for(TextPosition t:chars){
                        String s=t.getUnicode();if(s==null||s.isEmpty())continue;
                        float x=t.getX(),y=t.getY(),w=Math.max(1,t.getWidth()),h=Math.max(1,t.getHeight());
                        RectF b=new RectF(x/width,(y-h)/height,(x+w)/width,(y+h*.2f)/height);
                        for(int i=0;i<s.length();i++){
                            char c=s.charAt(i);
                            text.append(Character.isWhitespace(c)?' ':c);positions.add(b);
                        }
                        if(text.length()>2000000)throw new IOException("A page contains too much text to search safely.");
                    }
                }
                @Override protected void endPage(PDPage p) throws IOException{
                    String all=text.toString();
                    for(int at=0;at+query.length()<=all.length();at++){
                        if((at&4095)==0&&cancelled.getAsBoolean())throw new InterruptedIOException("Search stopped");
                        if(!all.regionMatches(true,at,query,0,query.length()))continue;
                        List<RectF> bounds=new ArrayList<>();
                        RectF line=null;
                        for(int n=at;n<at+query.length();n++){
                            RectF b=positions.get(n);if(b==null)continue;
                            if(line==null||Math.abs(line.centerY()-b.centerY())>Math.max(line.height(),b.height())*.7f){
                                line=new RectF(b);bounds.add(line);
                            }else line.union(b);
                        }
                        result.hits.add(new Hit(index,bounds));
                        if(result.hits.size()>=LIMIT){result.limited=true;break;}
                        at+=query.length()-1;
                    }
                    super.endPage(p);
                }
            };
            extractor.setSortByPosition(true);
            try{extractor.writeText(doc,new Writer(){
                @Override public void write(char[] c,int off,int len){}
                @Override public void flush(){}
                @Override public void close(){}
            });}catch(InterruptedIOException ignored){if(!cancelled.getAsBoolean()&&!result.limited)throw ignored;}
        }
        return result;
    }
}
