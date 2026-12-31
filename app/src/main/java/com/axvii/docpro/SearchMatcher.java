package com.axvii.docpro;

import java.text.BreakIterator;
import java.text.Normalizer;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Unicode-aware plain-text matching with offsets into the original PDF text stream. */
final class SearchMatcher {
    static final class Span {
        final int start,end;
        Span(int s,int e){start=s;end=e;}
    }
    private static final class Mapped {
        final StringBuilder text=new StringBuilder();
        int[] starts,ends;
        int length=0;
        Mapped(int n){starts=new int[n];ends=new int[n];}
        void add(int cp,int s,int e){
            if(cp==' '&&length>0&&text.charAt(length-1)==' '){ends[length-1]=e;return;}
            char[] chars=Character.toChars(cp);
            if(length+chars.length>starts.length){int next=Math.max(length+chars.length,starts.length*2);starts=Arrays.copyOf(starts,next);ends=Arrays.copyOf(ends,next);}
            for(char c:chars){text.append(c);starts[length]=s;ends[length]=e;length++;}
        }
    }
    private static boolean invisible(int c){return c==0x00ad||c==0x200b||c==0x200c||c==0x200d||c==0x2060||c==0xfeff;}
    private static int canonical(int c){
        int digit=Character.digit(c,10);
        if(Character.getType(c)==Character.DECIMAL_DIGIT_NUMBER&&digit>=0)return '0'+digit;
        if(Character.isWhitespace(c)||Character.isSpaceChar(c))return ' ';
        if(Character.getType(c)==Character.DASH_PUNCTUATION||c==0x2212)return '-';
        return Character.toLowerCase(c);
    }
    private static Mapped normalize(String raw,BooleanSupplier cancelled){
        // NFKC can expand presentation ligatures. Allocate from the normalized size
        // (plus headroom for separate graphemes) and map every UTF-16 position.
        Mapped m=new Mapped(Math.max(16,Math.max(raw.length()*3,Normalizer.normalize(raw,Normalizer.Form.NFKC).length()+16)));
        boolean ascii=true;for(int i=0;i<raw.length();i++)if(raw.charAt(i)>127){ascii=false;break;}
        if(ascii){
            for(int i=0;i<raw.length();i++){if((i&1023)==0&&cancelled.getAsBoolean())break;m.add(canonical(raw.charAt(i)),i,i+1);}
            return m;
        }
        BreakIterator it=BreakIterator.getCharacterInstance(Locale.ROOT);it.setText(raw);
        for(int s=it.first(),e=it.next();e!=BreakIterator.DONE;s=e,e=it.next()){
            if((s&1023)==0&&cancelled.getAsBoolean())break;
            String g=Normalizer.normalize(raw.substring(s,e),Normalizer.Form.NFKC);
            for(int k=0;k<g.length();){int cp=g.codePointAt(k);k+=Character.charCount(cp);if(!invisible(cp))m.add(canonical(cp),s,e);}
        }
        return m;
    }
    private static boolean digit(char c){return c>='0'&&c<='9';}
    private static boolean numericSeparator(char c){return c==' '||c=='-'||c=='.'||c=='/'||c=='('||c==')'||c=='+'||c==',';}
    private static String numericQuery(String q){
        StringBuilder b=new StringBuilder();
        for(int i=0;i<q.length();i++){char c=q.charAt(i);if(digit(c))b.append(c);else if(!numericSeparator(c))return null;}
        return b.length()>=3?b.toString():null;
    }
    static String simpleQuery(String query){return normalize(query,()->false).text.toString().trim();}
    static String bengaliDigits(String query){
        StringBuilder b=new StringBuilder();
        for(int i=0;i<query.length();i++){char c=query.charAt(i);b.append(digit(c)?(char)('০'+c-'0'):c);}
        return b.toString();
    }
    static List<Span> find(String raw,String query,int limit,BooleanSupplier cancelled){
        List<Span> found=new ArrayList<>();if(limit<=0||raw.isEmpty())return found;
        Mapped m=normalize(raw,cancelled);String text=m.text.toString(),q=simpleQuery(query);
        if(q.isEmpty()||cancelled.getAsBoolean())return found;
        String number=numericQuery(q);
        for(int i=0;i<text.length()&&found.size()<limit;){
            if((i&1023)==0&&cancelled.getAsBoolean())break;
            int end=-1;
            if(text.startsWith(q,i))end=i+q.length();
            else if(number!=null&&digit(text.charAt(i))){
                int pos=i,nd=0,separators=0;
                while(pos<text.length()&&nd<number.length()){
                    char c=text.charAt(pos++);
                    if(digit(c)){if(c!=number.charAt(nd))break;nd++;separators=0;if(nd==number.length()){end=pos;break;}}
                    else if(nd==0||!numericSeparator(c)||++separators>4)break;
                }
            }
            if(end>i){found.add(new Span(m.starts[i],m.ends[end-1]));i=end;}else i++;
        }
        return found;
    }
}
