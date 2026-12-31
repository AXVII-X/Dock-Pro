package com.axvii.docpro;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import java.util.*;

/** Read-only index of document trees explicitly selected by the user. No file contents are read. */
final class StorageIndex {
    private static final int MAX_ENTRIES=6000, MAX_DIRS=240, MAX_FILES=2500, MAX_DEPTH=10;
    private static final String[] PROJECTION={DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE};

    static final class Entry {
        final Uri uri;final String name,kind;
        Entry(Uri u,String n,String k){uri=u;name=n;kind=k;}
    }
    static final class Result {
        final List<Entry> entries=new ArrayList<>();
        boolean limited;
        int inaccessible;
    }
    private static final class Directory {
        final Uri tree;final String id;final int depth;
        Directory(Uri tree,String id,int depth){this.tree=tree;this.id=id;this.depth=depth;}
    }
    /** The picked (single-document) URI and a tree URI for the same provider ID share a key. */
    static String key(Uri uri){
        if(uri==null)return "";
        if("content".equals(uri.getScheme())){
            try{return uri.getAuthority()+"|"+DocumentsContract.getDocumentId(uri);}
            catch(Exception ignored){}
        }
        return uri.normalizeScheme().toString();
    }
    static Result scan(Context context,List<Uri> roots){
        Result result=new Result();
        ArrayDeque<Directory> queue=new ArrayDeque<>();
        for(Uri tree:roots){
            try{queue.add(new Directory(tree,DocumentsContract.getTreeDocumentId(tree),0));}
            catch(Exception ignored){result.inaccessible++;}
        }
        Set<String> visited=new HashSet<>(),files=new HashSet<>();
        int entries=0,dirs=0;
        while(!queue.isEmpty()&&!Thread.currentThread().isInterrupted()){
            if(entries>=MAX_ENTRIES||dirs>=MAX_DIRS||result.entries.size()>=MAX_FILES){result.limited=true;break;}
            Directory dir=queue.removeFirst();
            // Keep tree URI in the visit key so a second authorized root can recover if a provider denies one tree.
            if(!visited.add(dir.tree.toString()+"|"+dir.id))continue;
            dirs++;
            try{
                Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(dir.tree,dir.id);
                try(Cursor cursor=context.getContentResolver().query(children,PROJECTION,null,null,null)){
                    if(cursor==null){result.inaccessible++;continue;}
                    while(cursor.moveToNext()){
                        if(Thread.currentThread().isInterrupted())return result;
                        if(entries++>=MAX_ENTRIES||result.entries.size()>=MAX_FILES){result.limited=true;break;}
                        String id=cursor.getString(0),name=cursor.getString(1),mime=cursor.getString(2);
                        if(id==null)continue;
                        if(DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)){
                            if(dir.depth<MAX_DEPTH&&queue.size()<MAX_DIRS)queue.addLast(new Directory(dir.tree,id,dir.depth+1));
                            else result.limited=true;
                        }else{
                            if(name==null||name.isEmpty())name="Document";
                            String kind=ReaderCore.format(name,mime);
                            if(kind.isEmpty())continue;
                            Uri uri=DocumentsContract.buildDocumentUriUsingTree(dir.tree,id);
                            if(files.add(key(uri)))result.entries.add(new Entry(uri,name,kind));
                        }
                    }
                }
            }catch(Exception ignored){result.inaccessible++;}
        }
        return result;
    }
}
