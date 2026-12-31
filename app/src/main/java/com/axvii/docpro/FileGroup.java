package com.axvii.docpro;

/** File format categories appear in this exact display order. */
public enum FileGroup {
    PDF("PDF","pdf"),
    WORD("DOC / DOCX","doc","docx"),
    POWERPOINT("PPT / PPTX","ppt","pptx"),
    EXCEL("XLSX","xlsx"),
    NOTES("SDOC / SDOCX","sdoc","sdocx"),
    TEXT("TXT","txt");

    public final String label;
    private final String[] extensions;
    FileGroup(String label,String... extensions){this.label=label;this.extensions=extensions;}
    public String firstFormat(){return extensions[0];}
    public boolean matches(String format){
        if(format==null)return false;
        for(String extension:extensions)if(extension.equalsIgnoreCase(format))return true;
        return false;
    }
}
