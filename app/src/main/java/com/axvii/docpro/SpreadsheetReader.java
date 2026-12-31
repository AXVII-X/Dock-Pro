package com.axvii.docpro;

import java.io.*;
import java.math.*;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.*;
import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

/** Bounded, offline XLSX cell and worksheet preview. No formula execution. */
final class SpreadsheetReader {
    private static final int MAX_SHEETS=20, MAX_ROWS=500, MAX_COLUMNS=40,
        MAX_SHARED=100000, MAX_SHARED_CHARS=4000000, MAX_CELL=1600, MAX_GRID=50000;

    private static boolean spreadsheet(String ns){return ns.contains("spreadsheetml");}
    private static int integer(String value,int fallback){
        try{return Integer.parseInt(value);}catch(Exception e){return fallback;}
    }
    private static String attr(Attributes a,String key,String fallback){
        String v=a.getValue(key);return v==null?fallback:v;
    }
    private static void append(StringBuilder b,char[] c,int start,int len){
        int room=MAX_CELL-b.length();if(room>0)b.append(c,start,Math.min(len,room));
    }
    private static String colName(int col){
        StringBuilder b=new StringBuilder();
        for(int c=col+1;c>0;c=(c-1)/26)b.append((char)('A'+(c-1)%26));
        return b.reverse().toString();
    }
    private static int colIndex(String ref,int fallback){
        if(ref==null||ref.isEmpty())return fallback;
        int n=0,letters=0;
        for(int i=0;i<ref.length();i++){
            char c=Character.toUpperCase(ref.charAt(i));
            if(c<'A'||c>'Z')break;
            n=n*26+c-'A'+1;letters++;
            if(n>MAX_COLUMNS)return MAX_COLUMNS;
        }
        return letters==0?fallback:n-1;
    }

    private static List<String> sharedStrings(ZipFile z)throws Exception{
        List<String> strings=new ArrayList<>();
        ZipEntry e=z.getEntry("xl/sharedStrings.xml");
        if(e==null)return strings;
        ReaderCore.parse(ReaderCore.readEntry(z,e,ReaderCore.XML_LIMIT),new DefaultHandler(){
            boolean inItem,text,phonetic;
            int used;
            StringBuilder b=new StringBuilder();
            @Override public void startElement(String ns,String l,String q,Attributes a){
                if(!spreadsheet(ns))return;
                if(l.equals("si")){inItem=true;b.setLength(0);}
                else if(l.equals("rPh"))phonetic=true;
                else if(l.equals("t")&&inItem&&!phonetic)text=true;
            }
            @Override public void characters(char[] c,int start,int len){
                if(text&&inItem&&strings.size()<MAX_SHARED&&used<MAX_SHARED_CHARS)append(b,c,start,len);
            }
            @Override public void endElement(String ns,String l,String q){
                if(!spreadsheet(ns))return;
                if(l.equals("t"))text=false;
                else if(l.equals("rPh"))phonetic=false;
                else if(l.equals("si")){
                    if(strings.size()<MAX_SHARED){
                        String value=used<MAX_SHARED_CHARS?b.toString():null;
                        strings.add(value);if(value!=null)used+=value.length();
                    }
                    inItem=false;
                }
            }
        });
        return strings;
    }

    private static final class Formats {
        final List<Integer> styles=new ArrayList<>();
        final Map<Integer,String> custom=new HashMap<>();
        int format(int style){return style>=0&&style<styles.size()?styles.get(style):0;}
        String code(int id){return custom.getOrDefault(id,"");}
    }
    private static Formats styles(ZipFile z)throws Exception{
        Formats f=new Formats();ZipEntry e=z.getEntry("xl/styles.xml");
        if(e==null)return f;
        ReaderCore.parse(ReaderCore.readEntry(z,e,ReaderCore.XML_LIMIT),new DefaultHandler(){
            boolean cells;
            @Override public void startElement(String ns,String l,String q,Attributes a){
                if(!spreadsheet(ns))return;
                if(l.equals("numFmt")&&f.custom.size()<5000){
                    int id=integer(a.getValue("numFmtId"),-1);
                    String code=a.getValue("formatCode");
                    if(id>=0&&code!=null&&code.length()<=500)f.custom.put(id,code);
                }else if(l.equals("cellXfs"))cells=true;
                else if(l.equals("xf")&&cells&&f.styles.size()<20000)f.styles.add(integer(a.getValue("numFmtId"),0));
            }
            @Override public void endElement(String ns,String l,String q){if(spreadsheet(ns)&&l.equals("cellXfs"))cells=false;}
        });
        return f;
    }
    private static String number(String raw,int style,Formats formats,boolean date1904){
        int id=formats.format(style);
        String code=formats.code(id).toLowerCase(Locale.ROOT).replaceAll("\"[^\"]*\"","").replaceAll("\\\\.","");
        boolean percent=id==9||id==10||code.contains("%");
        boolean date=(id>=14&&id<=17)||id==22||code.contains("y")||code.contains("d");
        boolean time=(id>=18&&id<=22)||(id>=45&&id<=47)||code.contains("h")||code.contains("s");
        try{
            if(raw.length()>100)return raw;
            BigDecimal n=new BigDecimal(raw);
            if(n.scale() < -300 || n.scale() > 300)return raw;
            if(percent){
                int decimals=id==10?2:0;
                int dot=code.indexOf('.'),pct=code.indexOf('%');
                if(dot>=0&&pct>dot)decimals=Math.min(8,Math.max(0,pct-dot-1));
                return n.multiply(BigDecimal.valueOf(100)).setScale(decimals,RoundingMode.HALF_UP).toPlainString()+"%";
            }
            if((date||time)&&n.signum()>=0&&n.compareTo(new BigDecimal("2958465"))<=0){
                double serial=n.doubleValue();long day=(long)Math.floor(serial);
                int sec=(int)Math.round((serial-day)*86400);
                if(sec==86400){sec=0;day++;}
                String dayText=(!date1904&&day==60)?"1900-02-29":
                    (date1904?LocalDate.of(1904,1,1).plusDays(day):LocalDate.of(1899,12,31).plusDays(day>=61?day-1:day)).toString();
                String timeText=String.format(Locale.ROOT,"%02d:%02d:%02d",sec/3600,(sec/60)%60,sec%60);
                if(date&&time)return dayText+" "+timeText;
                if(date)return dayText;
                return timeText;
            }
        }catch(Exception ignored){}
        return raw;
    }

    private static final class Sheet {
        final String name,path;
        Sheet(String name,String path){this.name=name;this.path=path;}
    }
    private static final class Cell {
        final String text;final boolean numeric;
        Cell(String t,boolean n){text=t;numeric=n;}
    }
    private static final class Row {
        final int number;final Map<Integer,Cell> cells=new HashMap<>();
        Row(int n){number=n;}
    }
    private static final class Grid {
        final List<Row> rows=new ArrayList<>();
        int columns=0;boolean limited=false;
    }
    private static Grid readGrid(ZipFile z,Sheet sheet,List<String> strings,Formats formats,boolean date1904)throws Exception{
        Grid grid=new Grid();
        ReaderCore.parse(ReaderCore.readEntry(z,z.getEntry(sheet.path),ReaderCore.XML_LIMIT),new DefaultHandler(){
            Row row;
            boolean inData,inCell,inInline,phonetic;
            int lastRow,col=-1,nextCol,style;
            String type="";
            StringBuilder value=new StringBuilder(),formula=new StringBuilder(),inline=new StringBuilder();
            String capture="";
            @Override public void startElement(String ns,String l,String q,Attributes a){
                if(!spreadsheet(ns))return;
                switch(l){
                    case "sheetData": inData=true;break;
                    case "row":
                        if(!inData)return;
                        int rn=integer(a.getValue("r"),lastRow+1);if(rn<1)rn=lastRow+1;lastRow=rn;
                        if(grid.rows.size()>=MAX_ROWS){grid.limited=true;row=null;}
                        else row=new Row(rn);
                        nextCol=0;break;
                    case "c":
                        if(row==null)return;
                        col=colIndex(a.getValue("r"),nextCol);nextCol=Math.min(MAX_COLUMNS,col+1);
                        if(col<0||col>=MAX_COLUMNS){grid.limited=true;return;}
                        inCell=true;type=attr(a,"t","n");style=integer(a.getValue("s"),0);
                        value.setLength(0);formula.setLength(0);inline.setLength(0);capture="";break;
                    case "v": if(inCell)capture="v";break;
                    case "f": if(inCell)capture="f";break;
                    case "is": if(inCell)inInline=true;break;
                    case "rPh": if(inInline)phonetic=true;break;
                    case "t": if(inCell&&inInline&&!phonetic)capture="t";break;
                }
            }
            @Override public void characters(char[] c,int start,int len){
                if(!inCell)return;
                if(capture.equals("v"))append(value,c,start,len);
                else if(capture.equals("f"))append(formula,c,start,len);
                else if(capture.equals("t"))append(inline,c,start,len);
            }
            @Override public void endElement(String ns,String l,String q){
                if(!spreadsheet(ns))return;
                switch(l){
                    case "v": case "f": case "t": capture="";break;
                    case "rPh": phonetic=false;break;
                    case "is": inInline=false;break;
                    case "c":
                        if(inCell&&row!=null){
                            String v=value.toString();boolean numeric=false;
                            if(type.equals("s")){
                                int idx=integer(v,-1);v=idx>=0&&idx<strings.size()&&strings.get(idx)!=null?strings.get(idx):"[Text unavailable]";
                            }else if(type.equals("inlineStr"))v=inline.toString();
                            else if(type.equals("b"))v=v.equals("1")?"TRUE":v.equals("0")?"FALSE":v;
                            else if(type.equals("n")&&!v.isEmpty()){v=number(v,style,formats,date1904);numeric=true;}
                            if(v.isEmpty()&&formula.length()>0){v="="+formula;numeric=false;}
                            if(!v.isEmpty()){
                                row.cells.put(col,new Cell(v,numeric));
                                grid.columns=Math.max(grid.columns,col+1);
                            }
                        }
                        inCell=false;inInline=false;phonetic=false;capture="";break;
                    case "row": if(row!=null&&!row.cells.isEmpty())grid.rows.add(row);row=null;break;
                    case "sheetData":inData=false;break;
                }
            }
        });
        return grid;
    }

    static String xlsx(File file)throws Exception{
        try(ZipFile z=new ZipFile(file)){
            String workbook="xl/workbook.xml";
            Map<String,String> links=PresentationReader.relations(z,workbook,"xl/worksheets/");
            List<Sheet> sheets=new ArrayList<>();
            boolean[] date1904={false},more={false};
            ReaderCore.parse(ReaderCore.readEntry(z,z.getEntry(workbook),ReaderCore.XML_LIMIT),new DefaultHandler(){
                @Override public void startElement(String ns,String l,String q,Attributes a){
                    if(!spreadsheet(ns))return;
                    if(l.equals("workbookPr")){
                        String v=attr(a,"date1904","0");date1904[0]=v.equals("1")||v.equalsIgnoreCase("true");
                    }else if(l.equals("sheet")){
                        String p=links.get(PresentationReader.relId(a,"id"));
                        if(p==null||!p.endsWith(".xml"))return;
                        if(sheets.size()>=MAX_SHEETS){more[0]=true;return;}
                        String name=attr(a,"name","Sheet "+(sheets.size()+1));
                        sheets.add(new Sheet(name.length()>200?name.substring(0,200):name,p));
                    }
                }
            });
            if(sheets.isEmpty())throw new IOException("No readable worksheets found in this Excel file.");
            List<String> strings=sharedStrings(z);Formats formats=styles(z);
            StringBuilder html=new StringBuilder("<p class='notice'>Excel reading preview. Cached values are shown without recalculating formulas. Charts, merged-cell layout and original styling are not reproduced.</p>");
            int remaining=MAX_GRID,shown=0;
            for(Sheet sheet:sheets){
                if(remaining<2||html.length()>ReaderCore.MAX_HTML-10000){more[0]=true;break;}
                Grid grid=readGrid(z,sheet,strings,formats,date1904[0]);
                html.append("<section class='sheet'><h2>").append(ReaderCore.escape(sheet.name)).append("</h2>");
                shown++;
                if(grid.rows.isEmpty()||grid.columns==0){
                    html.append("<p>No readable cells in this worksheet.</p>");
                }else{
                    html.append("<div class='sheet-scroll' tabindex='0'><table class='worksheet'><thead><tr><th class='rownum'>#</th>");
                    for(int c=0;c<grid.columns;c++)html.append("<th>").append(colName(c)).append("</th>");
                    html.append("</tr></thead><tbody>");
                    for(Row row:grid.rows){
                        if(remaining<grid.columns||html.length()>ReaderCore.MAX_HTML-400000){grid.limited=true;break;}
                        html.append("<tr><th class='rownum'>").append(row.number).append("</th>");
                        for(int c=0;c<grid.columns;c++){
                            Cell cell=row.cells.get(c);
                            html.append(cell!=null&&cell.numeric?"<td class='numeric'>":"<td>");
                            if(cell!=null)html.append(ReaderCore.escape(cell.text));
                            html.append("</td>");
                        }
                        html.append("</tr>");remaining-=grid.columns;
                    }
                    html.append("</tbody></table></div>");
                }
                if(grid.limited)html.append("<p class='sheet-note'>Large worksheet: preview shows a limited set of rows and columns.</p>");
                html.append("</section>");
            }
            if(more[0]||shown<sheets.size())html.append("<p class='notice'>Workbook preview limited to ").append(shown).append(" worksheets.</p>");
            return html.toString();
        }
    }
}
