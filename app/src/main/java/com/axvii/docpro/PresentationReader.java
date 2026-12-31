package com.axvii.docpro;

import java.io.*;
import java.net.URI;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

/** Safe offline PowerPoint reading previews, not a full presentation renderer. */
final class PresentationReader {
    private static final int MAX_SLIDES = 200;
    private static final int MAX_TEXT = 300_000;
    private static final String REL_NS = "relationships";

    private static String relId(Attributes a, String name) {
        for(int i=0;i<a.getLength();i++)
            if(a.getLocalName(i).equals(name)&&a.getURI(i).contains(REL_NS))return a.getValue(i);
        return null;
    }
    private static String path(String source, String target, String allowed) {
        if(target==null||target.indexOf('\\')>=0)return null;
        try {
            URI uri=URI.create("/"+source).resolve(new URI(target)).normalize();
            String p=uri.getPath();
            if(uri.isAbsolute()||uri.getAuthority()!=null||uri.getQuery()!=null||uri.getFragment()!=null||
                p==null||!p.startsWith("/"+allowed)||p.contains("/../")||p.endsWith("/.."))return null;
            return p.substring(1);
        }catch(Exception e){return null;}
    }
    private static Map<String,String> relations(ZipFile z,String source,String allowed) throws Exception {
        int slash=source.lastIndexOf('/');
        String rel=source.substring(0,slash+1)+"_rels/"+source.substring(slash+1)+".rels";
        Map<String,String> map=new HashMap<>();
        ZipEntry entry=z.getEntry(rel);
        if(entry==null)return map;
        ReaderCore.parse(ReaderCore.readEntry(z,entry,ReaderCore.XML_LIMIT),new DefaultHandler(){
            @Override public void startElement(String ns,String l,String q,Attributes a){
                if(!l.equals("Relationship")||map.size()>=4000||"External".equalsIgnoreCase(a.getValue("TargetMode")))return;
                String p=path(source,a.getValue("Target"),allowed), id=a.getValue("Id");
                if(id!=null&&p!=null)map.put(id,p);
            }
        });
        return map;
    }

    static String pptx(File file) throws Exception {
        try(ZipFile z=new ZipFile(file)){
            final String presentation="ppt/presentation.xml";
            Map<String,String> links=relations(z,presentation,"ppt/slides/");
            List<String> order=new ArrayList<>();
            ReaderCore.parse(ReaderCore.readEntry(z,z.getEntry(presentation),ReaderCore.XML_LIMIT),new DefaultHandler(){
                @Override public void startElement(String ns,String l,String q,Attributes a){
                    if(l.equals("sldId")&&ns.contains("presentationml")&&order.size()<=MAX_SLIDES){
                        String p=links.get(relId(a,"id"));
                        if(p!=null&&p.endsWith(".xml"))order.add(p);
                    }
                }
            });
            if(order.isEmpty())throw new IOException("No readable slides found in this PowerPoint.");
            StringBuilder b=new StringBuilder("<p class='notice'>PowerPoint reading preview · slide text and compatible images. Original layout and animations are not preserved.</p>");
            int shown=0;
            for(String slide:order){
                if(shown>=MAX_SLIDES||b.length()>=ReaderCore.MAX_HTML-2000)break;
                b.append("<section class='slide'><h2>Slide ").append(++shown).append("</h2>");
                StringBuilder text=new StringBuilder();
                Set<String> imageIds=new LinkedHashSet<>();
                ReaderCore.parse(ReaderCore.readEntry(z,z.getEntry(slide),ReaderCore.XML_LIMIT),new DefaultHandler(){
                    boolean reading;
                    @Override public void startElement(String ns,String l,String q,Attributes a){
                        if(ns.contains("drawingml")){
                            if(l.equals("t"))reading=true;
                            if(l.equals("br")&&text.length()<MAX_TEXT)text.append('\n');
                            if(l.equals("blip")&&imageIds.size()<50){
                                String id=relId(a,"embed");if(id!=null)imageIds.add(id);
                            }
                        }
                    }
                    @Override public void characters(char[] c,int start,int len){
                        if(reading&&text.length()<MAX_TEXT)text.append(c,start,Math.min(len,MAX_TEXT-text.length()));
                    }
                    @Override public void endElement(String ns,String l,String q){
                        if(!ns.contains("drawingml"))return;
                        if(l.equals("t"))reading=false;
                        if(l.equals("p")&&text.length()<MAX_TEXT)text.append('\n');
                    }
                });
                int before=b.length();
                String value=text.toString().trim();
                if(!value.isEmpty()){
                    String html=ReaderCore.paragraphs(value);
                    if(b.length()+html.length()<ReaderCore.MAX_HTML-100)b.append(html);
                }
                Map<String,String> images=relations(z,slide,"ppt/media/");
                for(String id:imageIds){
                    String p=images.get(id);
                    if(p==null)continue;
                    String n=p.toLowerCase(Locale.ROOT);
                    String mime=n.endsWith(".png")?"image/png":n.endsWith(".jpg")||n.endsWith(".jpeg")?"image/jpeg":n.endsWith(".gif")?"image/gif":n.endsWith(".webp")?"image/webp":"";
                    if(mime.isEmpty())continue;
                    try{
                        byte[] raw=ReaderCore.readEntry(z,z.getEntry(p),ReaderCore.IMG_LIMIT);
                        if(ReaderCore.validImage(raw,mime)&&b.length()+raw.length*4L/3+100<ReaderCore.MAX_HTML)
                            b.append("<img alt='Slide image' src='data:").append(mime).append(";base64,").append(Base64.getEncoder().encodeToString(raw)).append("'>");
                    }catch(IOException ignored){}
                }
                if(before==b.length())b.append("<p>No compatible text or image preview for this slide.</p>");
                b.append("</section>");
            }
            if(shown<order.size()||order.size()>MAX_SLIDES)b.append("<p class='notice'>Preview limited to the first ").append(shown).append(" slides.</p>");
            return b.toString();
        }
    }

    // PowerPoint 97–2003 stores slide text in nested little-endian records within OLE.
    private static int u16(byte[] b,int i){return (b[i]&255)|((b[i+1]&255)<<8);}
    private static long u32(byte[] b,int i){return ((long)u16(b,i+2)<<16)|u16(b,i);}
    private static int end(byte[] b,int at,int bound)throws IOException{
        long e=at+8L+u32(b,at+4);
        if(e>bound)throw new IOException("Damaged PowerPoint record.");
        return (int)e;
    }
    private static String atom(byte[] b,int start,int limit,int type){
        int n=Math.min(limit-start, MAX_TEXT*2);
        if(type==4000)n-=n%2;
        return new String(b,start,n,type==4000?StandardCharsets.UTF_16LE:Charset.forName("windows-1252"))
            .replace('\r','\n').replace('\u000b','\n').replaceAll("[\\x00-\\x08\\x0C\\x0E-\\x1F]","").trim();
    }
    private static List<String> slideList(byte[] b,int start,int limit)throws IOException{
        List<String> slides=new ArrayList<>();StringBuilder current=null;
        for(int p=start;p+8<=limit;){
            int type=u16(b,p+2),e=end(b,p,limit);
            if(type==1011){
                if(current!=null)slides.add(current.toString());
                if(slides.size()>=MAX_SLIDES)return slides;
                current=new StringBuilder();
            }else if((type==4000||type==4008)&&current!=null&&current.length()<MAX_TEXT){
                String t=atom(b,p+8,e,type);
                if(!t.isEmpty())current.append(t.substring(0,Math.min(t.length(),MAX_TEXT-current.length()))).append('\n');
            }
            p=e;
        }
        if(current!=null&&slides.size()<MAX_SLIDES)slides.add(current.toString());
        return slides;
    }
    private static void collectText(byte[] b,int start,int limit,int depth,StringBuilder out)throws IOException{
        if(depth>24)return;
        for(int p=start;p+8<=limit&&out.length()<MAX_TEXT;){
            int flags=u16(b,p), type=u16(b,p+2),e=end(b,p,limit);
            if(type==4000||type==4008){
                String t=atom(b,p+8,e,type);
                if(!t.isEmpty())out.append(t.substring(0,Math.min(t.length(),MAX_TEXT-out.length()))).append('\n');
            }else if((flags&15)==15||type==0xf00d)collectText(b,p+8,e,depth+1,out);
            p=e;
        }
    }
    private static void findLists(byte[] b,int start,int limit,int depth,List<List<String>> lists,List<String> fallback)throws IOException{
        if(depth>24)return;
        for(int p=start;p+8<=limit;){
            int flags=u16(b,p),type=u16(b,p+2),e=end(b,p,limit);
            if(type==4080&&(flags>>>4)==0){
                List<String> l=slideList(b,p+8,e);
                if(!l.isEmpty()){lists.clear();lists.add(l);}
            }else if(type==1006&&fallback.size()<MAX_SLIDES){
                StringBuilder slide=new StringBuilder();collectText(b,p+8,e,depth+1,slide);fallback.add(slide.toString());
            }else if((flags&15)==15&&type!=4080) findLists(b,p+8,e,depth+1,lists,fallback);
            p=e;
        }
    }
    static String ppt(File file) throws Exception{
        byte[] raw;
        try(InputStream in=new FileInputStream(file)){raw=ReaderCore.bytes(in,64*1024*1024);}
        byte[] b=new LegacyWord.Cfb(raw).stream("PowerPoint Document");
        List<List<String>> lists=new ArrayList<>();
        List<String> fallback=new ArrayList<>();
        findLists(b,0,b.length,0,lists,fallback);
        List<String> slides=lists.isEmpty()?fallback:lists.get(0);
        if(!fallback.isEmpty()&&slides.stream().allMatch(t->t.trim().isEmpty())&&fallback.stream().anyMatch(t->!t.trim().isEmpty()))slides=fallback;
        if(slides.isEmpty())throw new IOException("This legacy or encrypted PowerPoint has no readable slide records.");
        StringBuilder html=new StringBuilder("<p class='notice'>Experimental legacy PowerPoint text preview. Images, layout and animations are not preserved.</p>");
        int i=0;
        for(String slide:slides){
            if(html.length()>ReaderCore.MAX_HTML-2000)break;
            html.append("<section class='slide'><h2>Slide ").append(++i).append("</h2>");
            String value=slide.trim();
            if(value.isEmpty())html.append("<p>No compatible text was recovered.</p>");
            else{
                String body=ReaderCore.paragraphs(value);
                if(html.length()+body.length()<ReaderCore.MAX_HTML-100)html.append(body);
                else html.append("<p>Slide exceeds preview size limit.</p>");
            }
            html.append("</section>");
        }
        return html.toString();
    }
}
