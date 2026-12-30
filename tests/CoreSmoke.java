import com.axvii.docpro.ReaderCore;
import java.io.File;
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
    System.out.println("PASS: DOC, DOCX, synthetic SDOC/SDOCX, TXT, DTD rejection.");
  }
}
