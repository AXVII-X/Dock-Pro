package com.axvii.docpro;

import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.text.*;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.graphics.image.*;
import java.io.*;
import java.util.*;

/** All operations work on a new private result file, never overwrite a source URI. */
final class PdfMaker {
    static final long MAX_INPUT=512L*1024*1024;
    static final int MAX_PAGES=2000;
    static final class Size {
        final int w,h;
        Size(int w,int h){if(w<72||h<72||w>2500||h>2500)throw new IllegalArgumentException("Page size must be 25.4–882 mm.");this.w=w;this.h=h;}
    }
    interface Progress {void update(String label);}
    static File copyInput(Context c,Uri u,File dir,long limit) throws IOException{
        File f=File.createTempFile("input-", ".bin",dir);
        try(InputStream in=c.getContentResolver().openInputStream(u);OutputStream out=new FileOutputStream(f)){
            if(in==null)throw new IOException("Cannot read the selected file.");
            byte[] b=new byte[65536];int n;long total=0;while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();if((total+=n)>limit)throw new IOException("Selected file is too large.");out.write(b,0,n);}
            return f;
        }catch(IOException|RuntimeException e){f.delete();throw e;}
    }
    private static void checkInterrupted() throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();}
    private static MemoryUsageSetting memory(File dir){return MemoryUsageSetting.setupMixed(24L*1024*1024).setTempDir(dir);}
    private static void pageLimit(int n) throws IOException{if(n<1||n>MAX_PAGES)throw new IOException("PDF must contain 1–"+MAX_PAGES+" pages.");}
    static Bitmap decodeImage(File file) throws IOException{
        if(Build.VERSION.SDK_INT>=28){
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file),(decoder,info,source)->{
                int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                float scale=BitmapBudget.scale(w,h,1f,2300);decoder.setTargetSize(Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            });
        }
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getAbsolutePath(),opts);
        if(opts.outWidth<1||opts.outHeight<1)throw new IOException("Unsupported image.");
        opts.inSampleSize=1;while(1f/opts.inSampleSize>BitmapBudget.scale(opts.outWidth,opts.outHeight,1f,2300))opts.inSampleSize*=2;
        opts.inJustDecodeBounds=false;opts.inPreferredConfig=Bitmap.Config.ARGB_8888;Bitmap b=BitmapFactory.decodeFile(file.getAbsolutePath(),opts);
        if(b==null)throw new IOException("Cannot decode image.");
        int orientation=1;try{orientation=new ExifInterface(file.getAbsolutePath()).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);}catch(IOException ignored){}
        Matrix m=new Matrix();
        switch(orientation){case 2:m.setScale(-1,1);break;case 3:m.setRotate(180);break;case 4:m.setScale(1,-1);break;case 5:m.setRotate(90);m.postScale(-1,1);break;case 6:m.setRotate(90);break;case 7:m.setRotate(-90);m.postScale(-1,1);break;case 8:m.setRotate(-90);break;}
        if(!m.isIdentity()){Bitmap rotated=Bitmap.createBitmap(b,0,0,b.getWidth(),b.getHeight(),m,true);if(rotated!=b)b.recycle();b=rotated;}return b;
    }
    static void images(Context c,List<Uri> sources,Size size,File output,File dir,Progress progress) throws IOException{
        if(sources.isEmpty()||sources.size()>100)throw new IOException("Choose 1–100 images.");
        PdfDocument doc=new PdfDocument();try{
            for(int i=0;i<sources.size();i++){
                checkInterrupted();progress.update("Image "+(i+1)+" / "+sources.size());
                File input=copyInput(c,sources.get(i),dir,100L*1024*1024);Bitmap bitmap=null;
                try{
                    bitmap=decodeImage(input);PdfDocument.Page p=doc.startPage(new PdfDocument.PageInfo.Builder(size.w,size.h,i+1).create());
                    Canvas canvas=p.getCanvas();canvas.drawColor(Color.WHITE);
                    float scale=Math.min((size.w-32f)/bitmap.getWidth(),(size.h-32f)/bitmap.getHeight());
                    float w=bitmap.getWidth()*scale,h=bitmap.getHeight()*scale,x=(size.w-w)/2,y=(size.h-h)/2;
                    canvas.drawBitmap(bitmap,null,new RectF(x,y,x+w,y+h),new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG));doc.finishPage(p);
                }finally{if(bitmap!=null)bitmap.recycle();input.delete();}
            }
            try(OutputStream out=new FileOutputStream(output)){doc.writeTo(out);}
        }finally{doc.close();}
    }
    static void text(String value,Size size,File output,Progress progress) throws IOException{
        if(value.trim().isEmpty()||value.length()>200000)throw new IOException("Enter 1–200,000 characters.");
        TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG);paint.setColor(Color.BLACK);paint.setTextSize(13);paint.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
        int margin=28,usableH=size.h-2*margin,usableW=size.w-2*margin;
        if(usableH<24||usableW<24)throw new IOException("Choose a larger page size for text.");
        PdfDocument doc=new PdfDocument();try{
            StaticLayout layout=StaticLayout.Builder.obtain(value,0,value.length(),paint,usableW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(3,1).setIncludePad(true).build();
            int line=0,number=0;
            while(line<layout.getLineCount()){
                checkInterrupted();int top=layout.getLineTop(line),end=line+1;
                while(end<layout.getLineCount()&&layout.getLineBottom(end)-top<=usableH)end++;
                if(++number>MAX_PAGES)throw new IOException("Too many generated pages.");
                progress.update("Creating page "+number);
                PdfDocument.Page p=doc.startPage(new PdfDocument.PageInfo.Builder(size.w,size.h,number).create());
                Canvas canvas=p.getCanvas();canvas.drawColor(Color.WHITE);canvas.save();canvas.clipRect(margin,margin,size.w-margin,margin+Math.min(usableH,layout.getLineBottom(end-1)-top));
                canvas.translate(margin,margin-top);layout.draw(canvas);canvas.restore();doc.finishPage(p);line=end;
            }
            try(OutputStream out=new FileOutputStream(output)){doc.writeTo(out);}
        }finally{doc.close();}
    }
    static void merge(Context c,List<Uri> sources,File output,File dir,Progress progress) throws IOException{
        if(sources.size()<2||sources.size()>50)throw new IOException("Choose 2–50 PDFs.");
        PDFMergerUtility merge=new PDFMergerUtility();List<File> inputs=new ArrayList<>();int total=0;long bytes=0;
        try{
            for(int i=0;i<sources.size();i++){
                checkInterrupted();progress.update("Reading PDF "+(i+1)+" / "+sources.size());
                File f=copyInput(c,sources.get(i),dir,MAX_INPUT);inputs.add(f);bytes+=f.length();if(bytes>MAX_INPUT)throw new IOException("Selected PDFs exceed 512 MB combined.");
                try(PDDocument doc=PDDocument.load(f,memory(dir))){
                    if(doc.isEncrypted())throw new IOException("Encrypted PDFs are not supported by this tool.");total+=doc.getNumberOfPages();pageLimit(total);
                }
                merge.addSource(f);
            }
            progress.update("Merging "+total+" pages…");merge.setDestinationFileName(output.getAbsolutePath());merge.mergeDocuments(memory(dir));
        }finally{for(File f:inputs)f.delete();}
    }
    static void edit(Context c,Uri source,String order,String rotationPages,int rotation,File output,File dir,Progress progress) throws IOException{
        File f=copyInput(c,source,dir,MAX_INPUT);
        try(PDDocument original=PDDocument.load(f,memory(dir));PDDocument result=new PDDocument(memory(dir))){
            if(original.isEncrypted())throw new IOException("Encrypted PDFs are not supported by this tool.");
            int count=original.getNumberOfPages();pageLimit(count);
            List<Integer> pages=PagePlan.parse(order,count);
            Set<Integer> rotate=rotation==0?Collections.emptySet():new HashSet<>(PagePlan.parse(rotationPages,count));
            for(int i=0;i<pages.size();i++){
                checkInterrupted();int index=pages.get(i);progress.update("Page "+(i+1)+" / "+pages.size());
                PDPage src=original.getPage(index);PDPage dest=result.importPage(src);
                dest.setResources(src.getResources());dest.setMediaBox(src.getMediaBox());dest.setCropBox(src.getCropBox());
                dest.setRotation(Math.floorMod(src.getRotation()+(rotate.contains(index)?rotation:0),360));
            }
            result.save(output);
        }finally{f.delete();}
    }
    /** Raster compression is opt-in: images get smaller, text is flattened. */
    static boolean compress(Context c,Uri source,int quality,File output,File dir,Progress progress) throws IOException{
        File f=copyInput(c,source,dir,MAX_INPUT);
        try{
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer renderer=new PdfRenderer(fd);PDDocument doc=new PDDocument(memory(dir))){
                int total=renderer.getPageCount();pageLimit(total);int max=quality==0?1200:quality==1?1700:2300;float jpeg=quality==0?.48f:quality==1?.65f:.80f;
                for(int i=0;i<total;i++){
                    checkInterrupted();progress.update("Compressing "+(i+1)+" / "+total);
                    try(PdfRenderer.Page original=renderer.openPage(i)){
                        float scale=BitmapBudget.scale(original.getWidth(),original.getHeight(),2f,max);
                        Bitmap bitmap=Bitmap.createBitmap(Math.max(1,Math.round(original.getWidth()*scale)),Math.max(1,Math.round(original.getHeight()*scale)),Bitmap.Config.ARGB_8888);
                        try{
                            bitmap.eraseColor(Color.WHITE);original.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                            PDPage page=new PDPage(new PDRectangle(original.getWidth(),original.getHeight()));doc.addPage(page);
                            PDImageXObject image=JPEGFactory.createFromImage(doc,bitmap,jpeg);
                            try(PDPageContentStream content=new PDPageContentStream(doc,page)){content.drawImage(image,0,0,original.getWidth(),original.getHeight());}
                        }finally{bitmap.recycle();}
                    }
                }
                doc.save(output);
            }
            if(output.length()>=f.length()){
                try(InputStream in=new FileInputStream(f);OutputStream out=new FileOutputStream(output)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}return false;
            }return true;
        }finally{f.delete();}
    }
}
