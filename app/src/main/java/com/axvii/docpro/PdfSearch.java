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
        if(SearchMatcher.simpleQuery(query).isEmpty())return new Results();
        Results nativeResults=null;
        if(Build.VERSION.SDK_INT>=35){
            try{nativeResults=NativeSearch.find(file,query,cancelled);}
            catch(RuntimeException|IOException ignored){}
            if(cancelled.getAsBoolean())return new Results();
        }
        try{
            Results flexible=fallback(file,query,cancelled);
            if(nativeResults==null)return flexible;
            // Native bounds are usually most precise. Prefer normalized extraction
            // on pages where it identifies more matches (e.g. spaced IDs or digits).
            return merge(nativeResults,flexible);
        }catch(IOException|RuntimeException e){
            if(nativeResults!=null)return nativeResults;
            throw e;
        }
    }
    private static Results merge(Results nativeResults,Results flexible){
        Map<Integer,List<Hit>> a=new TreeMap<>(),b=new TreeMap<>();
        for(Hit hit:nativeResults.hits)a.computeIfAbsent(hit.page,k->new ArrayList<>()).add(hit);
        for(Hit hit:flexible.hits)b.computeIfAbsent(hit.page,k->new ArrayList<>()).add(hit);
        Set<Integer> pages=new TreeSet<>(a.keySet());pages.addAll(b.keySet());
        Results result=new Results();result.limited=nativeResults.limited||flexible.limited;
        for(int page:pages){
            List<Hit> exact=a.getOrDefault(page,Collections.emptyList()),extra=b.getOrDefault(page,Collections.emptyList());
            List<Hit> selected=extra.size()>exact.size()?extra:exact;
            for(Hit hit:selected){if(result.hits.size()>=LIMIT){result.limited=true;return result;}result.hits.add(hit);}
        }
        return result;
    }
    @android.annotation.TargetApi(35)
    private static final class NativeSearch {
        static Results find(File file,String query,BooleanSupplier cancelled) throws IOException {
            Results r=new Results();
            Set<String> variants=new LinkedHashSet<>();
            variants.add(query);variants.add(SearchMatcher.simpleQuery(query));
            variants.add(SearchMatcher.bengaliDigits(SearchMatcher.simpleQuery(query)));
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer renderer=new PdfRenderer(fd)){
                for(int i=0;i<renderer.getPageCount()&&!cancelled.getAsBoolean();i++){
                    try(PdfRenderer.Page p=renderer.openPage(i)){
                        Map<Integer,Hit> matches=new TreeMap<>();
                        for(String variant:variants){
                            if(cancelled.getAsBoolean())return r;
                            if(variant.isEmpty())continue;
                            for(PageMatchBounds match:p.searchText(variant)){
                                if(matches.containsKey(match.getTextStartIndex()))continue;
                                List<RectF> bounds=new ArrayList<>();
                                for(RectF rect:match.getBounds())bounds.add(new RectF(rect.left/p.getWidth(),rect.top/p.getHeight(),rect.right/p.getWidth(),rect.bottom/p.getHeight()));
                                matches.put(match.getTextStartIndex(),new Hit(i,bounds));
                                if(matches.size()+r.hits.size()>=LIMIT)break;
                            }
                            if(matches.size()+r.hits.size()>=LIMIT)break;
                        }
                        r.hits.addAll(matches.values());
                        if(r.hits.size()>=LIMIT){r.limited=true;return r;}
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
                    if(cancelled.getAsBoolean()||result.hits.size()>=LIMIT)throw new InterruptedIOException("Search stopped");
                    index=getCurrentPageNo()-1;text.setLength(0);positions.clear();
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
                    if(text.length()>250000)return;
                    for(TextPosition t:chars){
                        String s=t.getUnicode();if(s==null||s.isEmpty())continue;
                        float x=t.getX(),y=t.getY(),w=Math.max(1,t.getWidth()),h=Math.max(1,t.getHeight());
                        RectF b=new RectF(x/width,(y-h)/height,(x+w)/width,(y+h*.2f)/height);
                        for(int i=0;i<s.length();i++){
                            char c=s.charAt(i);
                            text.append(Character.isWhitespace(c)?' ':c);positions.add(b);
                        }
                        if(text.length()>250000){result.limited=true;return;}
                    }
                }
                @Override protected void endPage(PDPage p) throws IOException{
                    for(SearchMatcher.Span match:SearchMatcher.find(text.toString(),query,LIMIT-result.hits.size(),cancelled)){
                        List<RectF> bounds=new ArrayList<>();
                        RectF line=null;
                        for(int n=match.start;n<match.end;n++){
                            RectF b=positions.get(n);if(b==null)continue;
                            if(line==null||Math.abs(line.centerY()-b.centerY())>Math.max(line.height(),b.height())*.7f){
                                line=new RectF(b);bounds.add(line);
                            }else line.union(b);
                        }
                        result.hits.add(new Hit(index,bounds));
                        if(result.hits.size()>=LIMIT){result.limited=true;break;}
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
