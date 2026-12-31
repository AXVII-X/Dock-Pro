import com.axvii.docpro.ReaderCore;
import com.axvii.docpro.FileGroup;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.zip.*;
public class CoreSmoke {
  static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
  public static void main(String[] args)throws Exception{
    File d=new File(args[0]);
    String docx=ReaderCore.read(new File(d,"sample.docx"),"docx");
    require(docx.contains("Doc Pro test")&&docx.contains("বাংলা")&&docx.contains("&lt;tags&gt;")&&docx.contains("Cell text"),"DOCX heading, Bengali, escaping, table");
    String doc=ReaderCore.read(new File(d,"sample.doc"),"doc");
    require(doc.contains("Doc Pro test")&&doc.contains("বাংলা"),"DOC binary text");
    require(ReaderCore.read(new File(d,"sample.sdoc"),"sdoc").contains("My legacy Samsung note"),"SDOC XML preview");
    require(ReaderCore.read(new File(d,"sample.sdocx"),"sdocx").contains("Modern Samsung note বাংলা test"),"SDOCX synthetic binary preview");
    String txt=ReaderCore.read(new File(d,"sample.txt"),"txt");
    require(txt.contains("&lt;script&gt;")&&txt.contains("বাংলা"),"TXT sanitization");
    boolean rejected=false;
    try{ReaderCore.read(new File(d,"bad.docx"),"docx");}catch(Exception e){rejected=true;}
    require(rejected,"DTD rejection");
    require(ReaderCore.format("example.PPTX",null).equals("pptx"),"PPTX filename");
    require(ReaderCore.format("unknown","application/vnd.ms-powerpoint").equals("ppt"),"PPT MIME");
    presentations();
    spreadsheets();
    String[] formats={"pdf","doc","docx","ppt","pptx","xlsx","sdoc","sdocx","txt"};
    require(FileGroup.values().length==6,"Six file format groups");
    for(String format:formats){
      int matches=0;for(FileGroup group:FileGroup.values())if(group.matches(format))matches++;
      require(matches==1,"One category for "+format);
    }
    require(FileGroup.WORD.matches("DOCX")&&FileGroup.POWERPOINT.matches("ppt")&&FileGroup.NOTES.matches("sdocx")&&!FileGroup.EXCEL.matches("xls"),"Combined categories and XLSX-only Excel");
    System.out.println("PASS: DOC, DOCX, synthetic SDOC/SDOCX, PPT/PPTX slide previews, XLSX worksheets, TXT, format grouping, DTD rejection.");
  }
  static void zip(ZipOutputStream out,String name,String data)throws IOException{
    out.putNextEntry(new ZipEntry(name));out.write(data.getBytes(StandardCharsets.UTF_8));out.closeEntry();
  }
  static byte[] record(int flags,int type,byte[] body){
    return ByteBuffer.allocate(8+body.length).order(ByteOrder.LITTLE_ENDIAN)
      .putShort((short)flags).putShort((short)type).putInt(body.length).put(body).array();
  }
  static byte[] concat(byte[]... arrays)throws IOException{
    ByteArrayOutputStream out=new ByteArrayOutputStream();for(byte[] a:arrays)out.write(a);return out.toByteArray();
  }
  static void directory(ByteBuffer b,int pos,String name,int type,int start,int size){
    byte[] n=(name+"\0").getBytes(StandardCharsets.UTF_16LE);b.position(pos);b.put(n);
    b.putShort(pos+64,(short)n.length);b.put(pos+66,(byte)type);b.putInt(pos+116,start);b.putInt(pos+120,size);
  }
  static void presentations()throws Exception{
    File x=File.createTempFile("docpro-smoke-", ".pptx"), p=File.createTempFile("docpro-smoke-", ".ppt");
    try{
      String rel="http://schemas.openxmlformats.org/officeDocument/2006/relationships";
      String pres="http://schemas.openxmlformats.org/presentationml/2006/main",draw="http://schemas.openxmlformats.org/drawingml/2006/main";
      try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(x))){
        zip(out,"ppt/presentation.xml","<p:presentation xmlns:p='"+pres+"' xmlns:r='"+rel+"'><p:sldIdLst><p:sldId id='260' r:id='r2'/><p:sldId id='261' r:id='r1'/></p:sldIdLst></p:presentation>");
        zip(out,"ppt/_rels/presentation.xml.rels","<Relationships><Relationship Id='r1' Target='slides/slide1.xml'/><Relationship Id='r2' Target='slides/slide2.xml'/></Relationships>");
        zip(out,"ppt/slides/slide1.xml","<p:sld xmlns:p='"+pres+"' xmlns:a='"+draw+"'><a:p><a:t>Second &lt;safe&gt;</a:t></a:p></p:sld>");
        zip(out,"ppt/slides/slide2.xml","<p:sld xmlns:p='"+pres+"' xmlns:a='"+draw+"' xmlns:r='"+rel+"'><a:p><a:t>First বাংলা</a:t></a:p><a:blip r:embed='img'/><a:blip r:embed='ext'/></p:sld>");
        zip(out,"ppt/slides/_rels/slide2.xml.rels","<Relationships><Relationship Id='img' Target='../media/pic.png'/><Relationship Id='ext' Target='https://example.invalid/img.png' TargetMode='External'/></Relationships>");
        out.putNextEntry(new ZipEntry("ppt/media/pic.png"));out.write(Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jR9sAAAAASUVORK5CYII="));out.closeEntry();
      }
      String html=ReaderCore.read(x,"pptx");
      require(html.contains("Slide 1")&&html.contains("Slide 2")&&html.contains("First বাংলা")&&html.contains("Second &lt;safe&gt;")&&html.indexOf("First")<html.indexOf("Second")&&html.contains("data:image/png;base64,")&&!html.contains("example.invalid"),"PPTX order, text, image and external link exclusion");
      byte[] persist=record(0,1011,new byte[20]);
      byte[] list=record(15,4080,concat(persist,record(0,4000,"Legacy বাংলা slide".getBytes(StandardCharsets.UTF_16LE)),persist,record(0,4008,"Second slide".getBytes(StandardCharsets.US_ASCII))));
      byte[] data=record(15,1000,list);
      ByteBuffer b=ByteBuffer.allocate(11*512).order(ByteOrder.LITTLE_ENDIAN);
      b.put(new byte[]{(byte)0xd0,(byte)0xcf,0x11,(byte)0xe0,(byte)0xa1,(byte)0xb1,0x1a,(byte)0xe1});
      b.putShort(30,(short)9);b.putShort(32,(short)6);b.putInt(44,1);b.putInt(48,1);b.putInt(56,4096);b.putInt(60,-2);b.putInt(68,-2);b.putInt(72,0);
      for(int i=0;i<109;i++)b.putInt(76+4*i,-1);b.putInt(76,0);
      for(int i=0;i<128;i++)b.putInt(512+4*i,-1);
      b.putInt(512,-3);b.putInt(516,-2);for(int i=2;i<9;i++)b.putInt(512+4*i,i+1);b.putInt(512+4*9,-2);
      directory(b,1024,"Root Entry",5,-2,0);directory(b,1152,"PowerPoint Document",2,2,4096);
      b.position(1536);b.put(data);Files.write(p.toPath(),b.array());
      html=ReaderCore.read(p,"ppt");
      require(html.contains("Legacy বাংলা slide")&&html.contains("Second slide")&&html.contains("Slide 2"),"PPT legacy slide text");
    }finally{x.delete();p.delete();}
  }
  static void spreadsheets()throws Exception{
    require(ReaderCore.format("Bengali.XLSX",null).equals("xlsx"),"XLSX extension");
    require(ReaderCore.format("unknown","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet").equals("xlsx"),"XLSX MIME");
    File x=File.createTempFile("docpro-test-", ".xlsx");
    try{
      String ns="http://schemas.openxmlformats.org/spreadsheetml/2006/main";
      String rel="http://schemas.openxmlformats.org/officeDocument/2006/relationships";
      try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(x))){
        zip(out,"xl/workbook.xml","<workbook xmlns='"+ns+"' xmlns:r='"+rel+"'><sheets><sheet name='ব্যয়ের তালিকা &amp; আয়' sheetId='1' r:id='r2'/><sheet name='Summary' sheetId='2' r:id='r1'/></sheets></workbook>");
        zip(out,"xl/_rels/workbook.xml.rels","<Relationships><Relationship Id='r1' Target='worksheets/sheet1.xml'/><Relationship Id='r2' Target='worksheets/sheet2.xml'/></Relationships>");
        zip(out,"xl/sharedStrings.xml","<sst xmlns='"+ns+"'><si><t>বাংলা &lt;safe&gt;</t></si><si><r><t>Rich </t></r><r><t>text</t></r></si></sst>");
        zip(out,"xl/styles.xml","<styleSheet xmlns='"+ns+"'><cellXfs count='3'><xf numFmtId='0'/><xf numFmtId='10'/><xf numFmtId='14'/></cellXfs></styleSheet>");
        zip(out,"xl/worksheets/sheet2.xml","<worksheet xmlns='"+ns+"'><sheetData><row r='3'><c r='A3' t='s'><v>0</v></c><c r='C3' t='inlineStr'><is><t>&lt;script&gt;</t></is></c><c r='D3' s='1'><v>0.25</v></c><c r='E3' s='2'><v>45292</v></c><c r='F3' t='b'><v>1</v></c><c r='G3'><f>2+3</f><v>5</v></c><c r='H3'><f>SUM(A3:G3)</f></c><c r='I3' t='s'><v>1</v></c></row></sheetData></worksheet>");
        zip(out,"xl/worksheets/sheet1.xml","<worksheet xmlns='"+ns+"'><sheetData><row r='1'><c r='B1'><v>42.5</v></c></row></sheetData></worksheet>");
      }
      String html=ReaderCore.read(x,"xlsx");
      require(html.contains("ব্যয়ের তালিকা &amp; আয়")&&html.contains("Summary")&&html.indexOf("ব্যয়ের তালিকা")<html.indexOf("Summary"),"XLSX sheet order and names");
      require(html.contains("বাংলা &lt;safe&gt;")&&html.contains("&lt;script&gt;")&&html.contains("Rich text")&&html.contains("25.00%")&&html.contains("2024-01-01")&&html.contains("TRUE")&&html.contains(">5</td>")&&html.contains("=SUM(A3:G3)")&&html.contains("42.5"),"XLSX shared/inline strings, safe text, numbers, percentages, dates, booleans and formulas");
      require(html.contains("<th>B</th>")&&html.contains("<th class='rownum'>3</th>")&&html.contains("<td></td>"),"XLSX row/column headers and sparse cell positions");
    }finally{x.delete();}
  }
}
