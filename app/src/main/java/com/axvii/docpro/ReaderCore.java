package com.axvii.docpro;

import java.io.*;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Read-only, offline document preview. All untrusted text is escaped before rendering. */
public final class ReaderCore {
    static final int XML_LIMIT=16*1024*1024, IMG_LIMIT=6*1024*1024;
    static final int MAX_HTML=16*1024*1024;
    private ReaderCore() {}
    public static String escape(String s) {
        return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");
    }
    public static String format(String name, String mime) {
        String n=name.toLowerCase(Locale.ROOT);
        for(String e:new String[]{"sdocx","sdoc","docx","doc","pptx","ppt","xlsx","pdf","txt"}) if(n.endsWith("."+e))return e;
        if(mime!=null) {
            switch(mime) {
                case "application/pdf": return "pdf";
                case "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet": return "xlsx";
                case "application/msword": return "doc";
                case "application/vnd.ms-powerpoint": return "ppt";
                case "application/vnd.openxmlformats-officedocument.presentationml.presentation": return "pptx";
                case "application/vnd.openxmlformats-officedocument.wordprocessingml.document": return "docx";
                case "application/sdocx": case "application/x-sdocx": return "sdocx";
                case "application/sdoc": case "application/x-sdoc": return "sdoc";
                case "text/plain": return "txt";
            }
        }
        return "";
    }
    public static String read(File file,String format) throws Exception {
        switch(format) {
            case "docx": return docx(file);
            case "pptx": return PresentationReader.pptx(file);
            case "xlsx": return SpreadsheetReader.xlsx(file);
            case "ppt": return PresentationReader.ppt(file);
            case "doc": return "<p class='notice'>Word 97–2003 text preview · original page layout is not preserved.</p>"+paragraphs(LegacyWord.read(file));
            case "sdoc": case "sdocx": return samsung(file);
            case "txt": try(InputStream in=new FileInputStream(file)) {return paragraphs(new String(bytes(in,XML_LIMIT),StandardCharsets.UTF_8));}
            default: throw new IOException("This file format is not supported.");
        }
    }
    static String paragraphs(String s) {
        StringBuilder b=new StringBuilder();
        for(String line:s.replace("\r\n","\n").replace('\r','\n').split("\n",-1)) {
            if(b.length()>MAX_HTML)break;
            b.append("<p>").append(line.isEmpty()?"&nbsp;":escape(line)).append("</p>");
        }
        return b.toString();
    }
    static byte[] bytes(InputStream in,int limit) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] buf=new byte[8192]; int n;
        while((n=in.read(buf))!=-1) {
            if(out.size()+n>limit)throw new IOException("File section is too large.");
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }
    static byte[] readEntry(ZipFile z, ZipEntry e, int limit) throws IOException {
        if(e==null||e.isDirectory()||e.getSize()>limit)throw new IOException("Missing or oversized document section.");
        try(InputStream in=z.getInputStream(e)){return bytes(in,limit);}
    }
    static void parse(byte[] data,DefaultHandler handler) throws Exception {
        SAXParserFactory f=SAXParserFactory.newInstance(); f.setNamespaceAware(true);
        for(String feature:new String[]{"http://xml.org/sax/features/external-general-entities","http://xml.org/sax/features/external-parameter-entities","http://apache.org/xml/features/nonvalidating/load-external-dtd"}) {
            try {f.setFeature(feature,false);} catch(Exception ignored){}
        }
        try {f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);} catch(Exception ignored){}
        XMLReader r=f.newSAXParser().getXMLReader();
        r.setEntityResolver((publicId,systemId)->new InputSource(new StringReader("")));
        r.setContentHandler(handler);
        // Reject DTDs even on parsers without the optional security feature.
        String header=new String(data,StandardCharsets.ISO_8859_1).replace("\u0000","").toUpperCase(Locale.ROOT);
        if(header.contains("<!DOCTYPE")||header.contains("<!ENTITY"))throw new IOException("DTD declarations are not allowed.");
        r.parse(new InputSource(new ByteArrayInputStream(data)));
    }
    private static String docx(File f) throws Exception {
        try(ZipFile z=new ZipFile(f)) {
            ZipEntry e=z.getEntry("word/document.xml");
            final StringBuilder b=new StringBuilder("<p class='notice'>Word reading view · page layout may differ from Microsoft Word.</p>");
            parse(readEntry(z,e,XML_LIMIT),new DefaultHandler(){
                boolean text=false,para=false,heading=false,bold=false,italic=false,underline=false;
                StringBuilder p=new StringBuilder();
                @Override public void startElement(String ns,String l,String q,Attributes a) {
                    if(!ns.contains("wordprocessingml"))return;
                    switch(l){
                        case "p": para=true;heading=false;p.setLength(0);break;
                        case "pStyle": String v=a.getValue(ns,"val"); if(v==null)v=a.getValue("w:val"); if(v!=null&&(v.toLowerCase(Locale.ROOT).startsWith("heading")||v.equalsIgnoreCase("title")))heading=true;break;
                        case "r": bold=false;italic=false;underline=false;break;
                        case "b": bold=enabled(a,ns);break;
                        case "i": italic=enabled(a,ns);break;
                        case "u": underline=enabled(a,ns);break;
                        case "t": text=true;break;
                        case "tab": p.append("&emsp;");break;
                        case "br": case "cr": p.append("<br>");break;
                        case "tbl": b.append("<table>");break;
                        case "tr": b.append("<tr>");break;
                        case "tc": b.append("<td>");break;
                    }
                }
                boolean enabled(Attributes a,String ns){String v=a.getValue(ns,"val");return v==null||!(v.equals("0")||v.equalsIgnoreCase("false")||v.equalsIgnoreCase("none"));}
                @Override public void characters(char[] ch,int st,int len){if(text&&para&&p.length()<MAX_HTML){
                    if(bold)p.append("<b>");if(italic)p.append("<i>");if(underline)p.append("<u>");
                    p.append(escape(new String(ch,st,len)));
                    if(underline)p.append("</u>");if(italic)p.append("</i>");if(bold)p.append("</b>");
                }}
                @Override public void endElement(String ns,String l,String q){
                    if(!ns.contains("wordprocessingml"))return;
                    switch(l){
                        case "t": text=false;break;
                        case "p": if(b.length()<MAX_HTML){String tag=heading?"h2":"p";b.append("<").append(tag).append(">").append(p.length()==0?"&nbsp;":p).append("</").append(tag).append(">");}para=false;break;
                        case "tc": b.append("</td>");break;
                        case "tr": b.append("</tr>");break;
                        case "tbl": b.append("</table>");break;
                    }
                }
            });
            addImages(z,b,"word/media/");
            return b.toString();
        }
    }
    private static void addImages(ZipFile z,StringBuilder b,String prefix) throws IOException {
        int count=0; Enumeration<? extends ZipEntry> it=z.entries(); 
        while(it.hasMoreElements()&&count<24&&b.length()<MAX_HTML){
            ZipEntry e=it.nextElement();String n=e.getName().toLowerCase(Locale.ROOT);
            if(!prefix.isEmpty()&&!n.startsWith(prefix))continue;
            String mime=n.endsWith(".png")?"image/png":(n.endsWith(".jpg")||n.endsWith(".jpeg"))?"image/jpeg":n.endsWith(".webp")?"image/webp":n.endsWith(".gif")?"image/gif":"";
            if(mime.isEmpty()||e.isDirectory()||e.getSize()>IMG_LIMIT)continue;
            try {
                byte[] raw=readEntry(z,e,IMG_LIMIT);
                if(!validImage(raw,mime)||b.length()+raw.length*4L/3>MAX_HTML)continue;
                if(count++==0)b.append("<h2>Embedded image previews</h2>");
                b.append("<figure><img alt='Embedded image' src='data:").append(mime).append(";base64,").append(Base64.getEncoder().encodeToString(raw)).append("'><figcaption>").append(escape(e.getName().substring(e.getName().lastIndexOf('/')+1))).append("</figcaption></figure>");
            }catch(IOException ignored){}
        }
    }
    static boolean validImage(byte[] b,String mime) {
        if(b.length<12)return false;
        if(mime.equals("image/png"))return (b[0]&255)==137&&b[1]==80&&b[2]==78&&b[3]==71;
        if(mime.equals("image/jpeg"))return (b[0]&255)==255&&(b[1]&255)==216;
        if(mime.equals("image/gif"))return b[0]==71&&b[1]==73&&b[2]==70;
        return b[0]==82&&b[1]==73&&b[2]==70&&b[3]==70&&b[8]==87&&b[9]==69&&b[10]==66&&b[11]==80;
    }
    private static String samsung(File f) throws Exception {
        StringBuilder b=new StringBuilder("<p class='notice'>Experimental Samsung Notes preview. Text and images are extracted where recognizable. Handwriting, layout, encrypted notes and some Samsung versions are not supported.</p>");
        Set<String> text=new LinkedHashSet<>();int examined=0;
        try(ZipFile z=new ZipFile(f)){
            List<? extends ZipEntry> entries=Collections.list(z.entries());
            for(ZipEntry e:entries){
                if(++examined>500||text.size()>250)break;
                String n=e.getName().toLowerCase(Locale.ROOT);
                if(e.isDirectory()||e.getSize()>XML_LIMIT) continue;
                if(n.endsWith(".txt")||n.endsWith(".xml")||n.endsWith(".page")||n.endsWith(".note")){
                    try{
                        byte[] a=readEntry(z,e,XML_LIMIT);
                        if(n.endsWith(".txt")) addCandidate(text,new String(a,StandardCharsets.UTF_8));
                        else if(n.endsWith(".xml")){
                            StringBuilder t=new StringBuilder();parse(a,new DefaultHandler(){@Override public void characters(char[] c,int s,int l){if(t.length()<300000)t.append(c,s,l);}});
                            addCandidate(text,t.toString());
                        }else recoverUtf16(a,text);
                    }catch(Exception ignored){}
                }
            }
            int chars=0;
            if(!text.isEmpty()){
                b.append("<h2>Recovered text</h2>");
                for(String s:text){if((chars+=s.length())>300000)break;b.append(paragraphs(s));}
            }else b.append("<p>No readable typed text was recovered from this note.</p>");
            int prior=b.length();addImages(z,b,"");
            if(b.length()==prior)b.append("<p>No compatible embedded image was found.</p>");
            return b.toString();
        }
    }
    // Conservative heuristic for length-prefixed UTF-16LE strings. Not a full binary format decoder.
    private static void recoverUtf16(byte[] a,Set<String> out){
        for(int i=0;i+8<=a.length&&out.size()<250;i++){
            int n=(a[i]&255)|((a[i+1]&255)<<8); if(n<4||n>4096||i+2L+2L*n>a.length)continue;
            int letters=0, plausible=0, whitespace=0, latinOrBengali=0;
            for(int j=0;j<n;j++){
                int k=i+2+j*2;char c=(char)((a[k]&255)|((a[k+1]&255)<<8));
                if(Character.isLetterOrDigit(c)){letters++;if(c<256||(c>=0x900&&c<=0xD7F))latinOrBengali++;}
                if(Character.isWhitespace(c))whitespace++;
                if(c>=32&&c<=126||c>=0x900&&c<=0xD7F||Character.isWhitespace(c)||c>=0x2000&&c<=0x206f)plausible++;
            }
            if(letters<3||plausible*10<n*9||latinOrBengali*5<letters*4||n<8&&whitespace==0)continue;
            String s=new String(a,i+2,n*2,StandardCharsets.UTF_16LE);
            int before=out.size();addCandidate(out,s);if(out.size()>before)i+=n*2+1;
        }
    }
    private static void addCandidate(Set<String> out,String raw){
        String s=raw.replace("\u0000","").trim();if(s.length()<3||s.length()>300000||s.matches("(?is)[0-9a-f-]{32,36}"))return;
        long letters=s.codePoints().filter(Character::isLetter).count();if(letters>=2)out.add(s);
    }
}
