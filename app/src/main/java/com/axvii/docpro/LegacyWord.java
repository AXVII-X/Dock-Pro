package com.axvii.docpro;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/** Minimal OLE/CFB and Word 97+ piece table reader. Text preview only, never executes macros. */
final class LegacyWord {
    private static final int LIMIT=64*1024*1024;
    private static int u16(byte[] b,int p)throws IOException{range(b,p,2);return (b[p]&255)|((b[p+1]&255)<<8);}
    private static int i32(byte[] b,int p)throws IOException{range(b,p,4);return (b[p]&255)|((b[p+1]&255)<<8)|((b[p+2]&255)<<16)|(b[p+3]<<24);}
    private static void range(byte[] b,int p,int l)throws IOException{if(p<0||l<0||p+(long)l>b.length)throw new IOException("Damaged document structure.");}
    static String read(File f)throws IOException{
        byte[] data;try(InputStream in=new FileInputStream(f)){data=ReaderCore.bytes(in,LIMIT);}
        Cfb c=new Cfb(data);byte[] w=c.stream("WordDocument");
        if(u16(w,0)!=0xa5ec)throw new IOException("Unsupported Word version.");
        int flags=u16(w,10);if((flags&0x0100)!=0||(flags&0x8000)!=0)throw new IOException("Encrypted Word documents are not supported.");
        byte[] t=c.stream((flags&0x0200)!=0?"1Table":"0Table");
        int p=32;int csw=u16(w,p);p+=2+csw*2;int cslw=u16(w,p);p+=2;int mainCount=cslw>3?i32(w,p+12):Integer.MAX_VALUE;
        p+=cslw*4;int pairs=u16(w,p);p+=2;if(pairs<=33)throw new IOException("Word piece table not found.");
        int pos=i32(w,p+33*8),length=i32(w,p+33*8+4);range(t,pos,length);int end=pos+length;
        while(pos<end&&(t[pos]&255)==1){int skip=u16(t,pos+1);pos+=3+skip;}
        if(pos>=end||(t[pos]&255)!=2)throw new IOException("Word text table not found.");
        int len=i32(t,pos+1);pos+=5;range(t,pos,len);if(len<4||(len-4)%12!=0||pos+len>end)throw new IOException("Invalid Word piece table.");
        int count=(len-4)/12;StringBuilder out=new StringBuilder();
        for(int i=0;i<count&&out.length()<2000000;i++){
            int cp1=i32(t,pos+i*4),cp2=i32(t,pos+(i+1)*4);
            if(cp1<0||cp2<cp1)throw new IOException("Invalid Word character positions.");
            if(mainCount>0&&cp1>=mainCount)break;
            int chars=Math.min(cp2,mainCount>0?mainCount:cp2)-cp1;
            int fc=i32(t,pos+4*(count+1)+i*8+2);boolean compressed=(fc&0x40000000)!=0;fc&=0x3fffffff;
            if(compressed)fc/=2;long bytes=(long)chars*(compressed?1:2);
            if(bytes>LIMIT)throw new IOException("Word text exceeds preview limits.");
            range(w,fc,(int)bytes);
            out.append(new String(w,fc,(int)bytes,compressed?Charset.forName("windows-1252"):StandardCharsets.UTF_16LE));
        }
        return out.toString().replace('\r','\n').replace('\u0007','\t').replace('\u000b','\n').replaceAll("[\\x00-\\x08\\x0C\\x0E-\\x1F]","");
    }
    private static final class Entry {String name;int type,start,size;Entry(String n,int t,int s,int l){name=n;type=t;start=s;size=l;}}
    static final class Cfb {
        byte[] d;int sec,mini,cutoff;int[] fat,mfat;byte[] miniStream;List<Entry> entries=new ArrayList<>();
        Cfb(byte[] d)throws IOException{
            this.d=d;range(d,0,512);byte[] magic={(byte)0xd0,(byte)0xcf,0x11,(byte)0xe0,(byte)0xa1,(byte)0xb1,0x1a,(byte)0xe1};
            for(int i=0;i<8;i++)if(d[i]!=magic[i])throw new IOException("Not a supported OLE compound document.");
            int shift=u16(d,30),ms=u16(d,32);if((shift!=9&&shift!=12)||ms!=6)throw new IOException("Unsupported compound document.");
            sec=1<<shift;mini=1<<ms;cutoff=i32(d,56);
            int fatCount=i32(d,44);if(fatCount<1||fatCount>LIMIT/sec)throw new IOException("Invalid sector table.");
            List<Integer> ids=new ArrayList<>();for(int i=0;i<109&&ids.size()<fatCount;i++){int id=i32(d,76+4*i);if(id>=0)ids.add(id);}
            int ds=i32(d,68),dc=i32(d,72);if(dc<0||dc>LIMIT/sec)throw new IOException("Invalid extended sector table.");
            Set<Integer> seen=new HashSet<>();
            for(int i=0;i<dc&&ds>=0&&ids.size()<fatCount;i++){
                if(!seen.add(ds))throw new IOException("Sector loop.");int at=sector(ds);
                for(int j=0;j<sec/4-1&&ids.size()<fatCount;j++){int id=i32(d,at+j*4);if(id>=0)ids.add(id);}ds=i32(d,at+sec-4);
            }
            if(ids.size()!=fatCount)throw new IOException("Incomplete sector table.");
            fat=new int[fatCount*(sec/4)];int k=0;
            for(int id:ids){int at=sector(id);for(int j=0;j<sec;j+=4)fat[k++]=i32(d,at+j);}
            byte[] dir=chain(i32(d,48),fat,false,-1);
            for(int p=0;p+128<=dir.length;p+=128){
                int type=dir[p+66]&255,nl=u16(dir,p+64);if(type==0||nl<2||nl>64)continue;
                int size=i32(dir,p+120);if(size<0||size>LIMIT)continue;
                entries.add(new Entry(new String(dir,p,nl-2,StandardCharsets.UTF_16LE),type,i32(dir,p+116),size));
            }
            Entry root=null;for(Entry e:entries)if(e.type==5){root=e;break;}
            if(root==null)throw new IOException("Missing root storage.");
            miniStream=chain(root.start,fat,false,root.size);
            byte[] mf=chain(i32(d,60),fat,false,-1);mfat=new int[mf.length/4];for(int i=0;i<mfat.length;i++)mfat[i]=i32(mf,i*4);
        }
        int sector(int id)throws IOException{long p=(id+1L)*sec;if(id<0||p+sec>d.length)throw new IOException("Out-of-range sector.");return (int)p;}
        byte[] chain(int start,int[] table,boolean small,int size)throws IOException{
            if(size==0)return new byte[0];ByteArrayOutputStream o=new ByteArrayOutputStream();Set<Integer> seen=new HashSet<>();
            for(int id=start;id>=0;id=table[id]){
                if(id>=table.length||!seen.add(id))throw new IOException("Bad compound sector chain.");
                int unit=small?mini:sec;long a=small?(long)id*unit:sector(id);byte[] src=small?miniStream:d;
                if(a<0||a+unit>src.length)throw new IOException("Invalid compound stream.");
                int n=size<0?unit:Math.min(unit,size-o.size());if(o.size()+n>LIMIT)throw new IOException("Stream too large.");
                o.write(src,(int)a,n);if(size>=0&&o.size()==size)break;
            }
            if(size>=0&&o.size()!=size)throw new IOException("Truncated compound stream.");return o.toByteArray();
        }
        byte[] stream(String n)throws IOException{for(Entry e:entries)if(e.type==2&&e.name.equals(n)){boolean small=e.size<cutoff;return chain(e.start,small?mfat:fat,small,e.size);}throw new IOException("Required compound document stream missing.");}
    }
}
