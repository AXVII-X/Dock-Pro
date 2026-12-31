package com.axvii.docpro;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import androidx.core.content.FileProvider;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class PdfToolsActivity extends Activity {
    private static final int PICK=61,CAMERA=62,SAVE=63;
    private enum Mode {
        IMAGES("Images to PDF","Combine photos into a new PDF","＋"),
        SCAN("Camera scan","Capture pages with your camera","◎"),
        TEXT("Text to PDF","Write or paste text","T"),
        MERGE("Merge PDFs","Combine documents in your chosen order","⊞"),
        SPLIT("Split / extract pages","Export a selected page or range","✂"),
        EDIT("Organize pages","Reorder, rotate and remove pages","↻"),
        COMPRESS("Compress PDF","Reduce file size with image compression","↓");
        final String title,detail,icon;
        Mode(String t,String d,String i){title=t;detail=d;icon=i;}
    }
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final List<Uri> sources=new ArrayList<>();
    private Mode mode;private boolean dark,working,disposed;
    private int bg,surface,ink,muted,accent,border;
    private LinearLayout root,body,fileRows,customRow;private EditText textInput,orderInput,rotateInput,widthInput,heightInput;
    private Spinner paper,orientation,rotation,quality;
    private File cameraFile,pending;private String pendingName;private ProgressDialog progress;
    private String priorText="",priorOrder="",priorRotate="",priorWidth="210",priorHeight="297";private int priorPaper,priorOrientation,priorRotation,priorQuality=1;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);PDFBoxResourceLoader.init(getApplicationContext());
        dark=getSharedPreferences("docpro",MODE_PRIVATE).getBoolean("dark",false);
        if(state!=null){
            try{mode=Mode.valueOf(state.getString("mode",""));}catch(Exception ignored){}
            ArrayList<String> saved=state.getStringArrayList("sources");if(saved!=null)for(String u:saved)sources.add(Uri.parse(u));
            priorText=state.getString("text","");priorOrder=state.getString("order","");priorRotate=state.getString("rotate","");
            priorWidth=state.getString("width","210");priorHeight=state.getString("height","297");priorPaper=state.getInt("paper");priorOrientation=state.getInt("orientation");priorRotation=state.getInt("rotation");priorQuality=state.getInt("quality",1);
            String camera=state.getString("camera");if(camera!=null)cameraFile=new File(camera);
            String out=state.getString("pending");if(out!=null){pending=new File(out);pendingName=state.getString("pendingName");}
        }
        if(mode==null)home();else form();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        capture();super.onSaveInstanceState(state);if(mode!=null)state.putString("mode",mode.name());
        ArrayList<String> uris=new ArrayList<>();for(Uri u:sources)uris.add(u.toString());state.putStringArrayList("sources",uris);
        state.putString("text",priorText);state.putString("order",priorOrder);state.putString("rotate",priorRotate);state.putString("width",priorWidth);state.putString("height",priorHeight);
        state.putInt("paper",priorPaper);state.putInt("orientation",priorOrientation);state.putInt("rotation",priorRotation);state.putInt("quality",priorQuality);
        if(cameraFile!=null)state.putString("camera",cameraFile.getAbsolutePath());if(pending!=null){state.putString("pending",pending.getAbsolutePath());state.putString("pendingName",pendingName);}
    }
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private void theme(){
        bg=dark?0xff11131a:0xfff6f7fb;surface=dark?0xff252937:0xffffffff;ink=dark?0xfff0f1fa:0xff171b2c;muted=dark?0xffadb3cd:0xff646c83;accent=dark?0xffaab8ff:0xff4559dc;border=dark?0xff3d4760:0xffd4dff4;
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(bg);getWindow().setNavigationBarColor(bg);
        getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }
    private GradientDrawable glass(boolean selected){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,dark?(selected?new int[]{0xff4c568b,0xff2e385e}:new int[]{0xff3b4359,0xff222839}):(selected?new int[]{0xffffffff,0xffdce4ff}:new int[]{0xffffffff,0xffeaf0fb}));d.setCornerRadius(dp(18));d.setStroke(dp(1),border);return d;
    }
    private LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private TextView label(String s,int sp,int color,boolean bold){TextView v=new TextView(this);v.setText(s);v.setTextSize(sp);v.setTextColor(color);if(bold)v.setTypeface(Typeface.create("sans-serif-medium",0));return v;}
    private void pad(View v,int a,int b,int c,int d){v.setPadding(dp(a),dp(b),dp(c),dp(d));}
    private void gap(LinearLayout l,int n){l.addView(new Space(this),new LinearLayout.LayoutParams(1,dp(n)));}
    private TextView button(String s,Runnable action,boolean primary){
        TextView v=label(s,15,primary?Color.WHITE:ink,true);v.setGravity(Gravity.CENTER);pad(v,12,8,12,8);v.setMinimumHeight(dp(48));
        if(primary){GradientDrawable d=new GradientDrawable();d.setColor(0xff4559dc);d.setCornerRadius(dp(18));v.setBackground(d);}else v.setBackground(glass(false));
        v.setFocusable(true);v.setOnClickListener(x->action.run());return v;
    }
    private void layout(String title,String subtitle,Runnable back){
        theme();root=col();root.setBackgroundColor(bg);
        root.setOnApplyWindowInsetsListener((v,in)->{
            if(Build.VERSION.SDK_INT>=30){android.graphics.Insets bars=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());android.graphics.Insets ime=in.getInsets(WindowInsets.Type.ime());v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));}return in;
        });
        setContentView(root);root.requestApplyInsets();
        LinearLayout head=row();pad(head,16,12,16,8);TextView b=button("‹",back,false);b.setContentDescription("Back");head.addView(b,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout titles=col();pad(titles,12,0,0,0);titles.addView(label(title,23,ink,true));titles.addView(label(subtitle,13,muted,false));head.addView(titles,new LinearLayout.LayoutParams(0,-2,1));root.addView(head);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);body=col();pad(body,16,8,16,20);scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
    }
    private void home(){
        mode=null;layout("PDF Tools","Create & edit documents offline",this::finish);
        for(Mode item:Mode.values()){
            LinearLayout tile=row();pad(tile,14,12,14,12);tile.setBackground(glass(false));tile.setMinimumHeight(dp(72));
            TextView icon=label(item.icon,24,accent,true);icon.setGravity(Gravity.CENTER);tile.addView(icon,new LinearLayout.LayoutParams(dp(44),dp(44)));
            LinearLayout titles=col();pad(titles,8,0,6,0);titles.addView(label(item.title,17,ink,true));titles.addView(label(item.detail,12,muted,false));tile.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
            tile.addView(label("›",24,accent,true));tile.setFocusable(true);tile.setOnClickListener(v->{clearForm();mode=item;form();});body.addView(tile,new LinearLayout.LayoutParams(-1,-2));gap(body,9);
        }
        gap(body,6);body.addView(label("Your original files stay unchanged. Choose where to save each new PDF.",13,muted,false));
    }
    private void clearForm(){
        deleteCameraSources();sources.clear();priorText=priorOrder=priorRotate="";priorWidth="210";priorHeight="297";priorPaper=priorOrientation=priorRotation=0;priorQuality=1;
        textInput=orderInput=rotateInput=widthInput=heightInput=null;paper=orientation=rotation=quality=null;
    }
    private void capture(){
        if(textInput!=null)priorText=textInput.getText().toString();if(orderInput!=null)priorOrder=orderInput.getText().toString();if(rotateInput!=null)priorRotate=rotateInput.getText().toString();
        if(widthInput!=null)priorWidth=widthInput.getText().toString();if(heightInput!=null)priorHeight=heightInput.getText().toString();
        if(paper!=null)priorPaper=paper.getSelectedItemPosition();if(orientation!=null)priorOrientation=orientation.getSelectedItemPosition();if(rotation!=null)priorRotation=rotation.getSelectedItemPosition();if(quality!=null)priorQuality=quality.getSelectedItemPosition();
    }
    private boolean pictures(){return mode==Mode.IMAGES||mode==Mode.SCAN;}
    private boolean multiple(){return pictures()||mode==Mode.MERGE;}
    private void form(){
        layout(mode.title,mode.detail,()->{if(!working){clearForm();home();}});
        textInput=orderInput=rotateInput=widthInput=heightInput=null;paper=orientation=rotation=quality=null;
        if(mode==Mode.TEXT){
            textInput=edit("Write or paste your text",priorText,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            textInput.setMinLines(8);textInput.setGravity(Gravity.TOP|Gravity.START);body.addView(textInput,new LinearLayout.LayoutParams(-1,-2));gap(body,12);
        }else{
            if(pictures()){
                LinearLayout buttons=row();buttons.addView(button("Add images",this::pick,false),new LinearLayout.LayoutParams(0,dp(52),1));
                Space spacer=new Space(this);buttons.addView(spacer,new LinearLayout.LayoutParams(dp(8),1));
                buttons.addView(button("Camera",this::camera,false),new LinearLayout.LayoutParams(0,dp(52),1));body.addView(buttons);
                body.addView(label("Capture or choose multiple images. Move them into the desired page order.",12,muted,false));
            }else body.addView(button(mode==Mode.MERGE?"Add PDFs":"Choose PDF",this::pick,false),new LinearLayout.LayoutParams(-1,dp(52)));
            gap(body,8);fileRows=col();body.addView(fileRows);refreshRows();gap(body,12);
        }
        if(pictures()||mode==Mode.TEXT){
            body.addView(label("Page size",15,ink,true));paper=spinner(new String[]{"A4","A5","Custom (mm)"},priorPaper);body.addView(paper);gap(body,6);
            customRow=row();widthInput=edit("Width mm",priorWidth,InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);heightInput=edit("Height mm",priorHeight,InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
            customRow.addView(widthInput,new LinearLayout.LayoutParams(0,dp(52),1));customRow.addView(heightInput,new LinearLayout.LayoutParams(0,dp(52),1));body.addView(customRow);
            paper.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> a,View v,int pos,long id){customRow.setVisibility(pos==2?View.VISIBLE:View.GONE);}public void onNothingSelected(AdapterView<?> a){}});
            customRow.setVisibility(priorPaper==2?View.VISIBLE:View.GONE);
            body.addView(label("Orientation",15,ink,true));orientation=spinner(new String[]{"Portrait","Landscape"},priorOrientation);body.addView(orientation);
        }else if(mode==Mode.SPLIT||mode==Mode.EDIT){
            body.addView(label(mode==Mode.SPLIT?"Pages to extract":"Page order / pages to keep",15,ink,true));gap(body,5);
            orderInput=edit(mode==Mode.SPLIT?"e.g. 2-5":"e.g. 3,1,2,5-8",priorOrder,InputType.TYPE_CLASS_TEXT);body.addView(orderInput,new LinearLayout.LayoutParams(-1,dp(52)));
            body.addView(label(mode==Mode.SPLIT?"One selected range is exported per PDF.":"Enter page numbers in the new order; omit pages to delete them. Blank = all pages.",12,muted,false));
            if(mode==Mode.EDIT){
                gap(body,12);body.addView(label("Rotate selected pages",15,ink,true));
                rotation=spinner(new String[]{"No rotation","+90°","+180°","+270°"},priorRotation);body.addView(rotation);
                rotateInput=edit("Pages to rotate (blank = all)",priorRotate,InputType.TYPE_CLASS_TEXT);body.addView(rotateInput,new LinearLayout.LayoutParams(-1,dp(52)));
                body.addView(label("Rotation uses the original page numbers, not the new order.",12,muted,false));
            }
        }else if(mode==Mode.COMPRESS){
            body.addView(label("Image quality",15,ink,true));quality=spinner(new String[]{"Smallest file","Balanced","Higher quality"},priorQuality);body.addView(quality);
            gap(body,6);TextView note=label("Compression converts PDF pages to images. Text selection, links, forms and search may be lost. If the result is not smaller, the original content will be copied instead.",13,muted,false);pad(note,12,12,12,12);note.setBackground(glass(false));body.addView(note);
        }
        gap(body,20);body.addView(button("Create PDF",this::create,true),new LinearLayout.LayoutParams(-1,dp(56)));
        gap(body,10);body.addView(label("Offline processing · Save a new file",12,muted,false));
    }
    private EditText edit(String hint,String value,int inputType){
        EditText e=new EditText(this);e.setTextColor(ink);e.setHintTextColor(muted);e.setTextSize(15);e.setHint(hint);e.setInputType(inputType);e.setText(value);e.setBackground(glass(false));pad(e,12,9,12,9);return e;
    }
    private Spinner spinner(String[] options,int selected){
        Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,options){
            @Override public View getView(int p,View c,android.view.ViewGroup par){TextView v=(TextView)super.getView(p,c,par);v.setTextColor(ink);v.setTextSize(15);return v;}
            @Override public View getDropDownView(int p,View c,android.view.ViewGroup par){TextView v=(TextView)super.getDropDownView(p,c,par);v.setTextColor(ink);v.setBackgroundColor(surface);return v;}
        };a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);s.setSelection(Math.max(0,Math.min(options.length-1,selected)));s.setBackground(glass(false));s.setMinimumHeight(dp(48));pad(s,12,4,12,4);return s;
    }
    private String name(Uri u){
        if(isCamera(u))return "Camera scan";
        try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)return c.getString(0);}catch(Exception ignored){}
        String n=u.getLastPathSegment();return n==null?"Selected file":n.substring(n.lastIndexOf('/')+1);
    }
    private void refreshRows(){
        if(fileRows==null)return;fileRows.removeAllViews();
        if(sources.isEmpty()){fileRows.addView(label("No files selected",13,muted,false));return;}
        for(int i=0;i<sources.size();i++){
            final int idx=i;LinearLayout r=row();r.setBackground(glass(false));pad(r,10,5,5,5);
            TextView filename=label((i+1)+". "+name(sources.get(i)),14,ink,true);filename.setMaxLines(2);r.addView(filename,new LinearLayout.LayoutParams(0,-2,1));
            if(multiple()){
                TextView up=button("↑",()->move(idx,-1),false);up.setContentDescription("Move file up");r.addView(up,new LinearLayout.LayoutParams(dp(44),dp(48)));
                TextView down=button("↓",()->move(idx,1),false);down.setContentDescription("Move file down");r.addView(down,new LinearLayout.LayoutParams(dp(44),dp(48)));
            }
            TextView remove=button("×",()->{Uri u=sources.remove(idx);deleteCamera(u);refreshRows();},false);remove.setContentDescription("Remove file");r.addView(remove,new LinearLayout.LayoutParams(dp(44),dp(48)));fileRows.addView(r);gap(fileRows,5);
        }
    }
    private void move(int i,int d){if(i+d>=0&&i+d<sources.size()){Collections.swap(sources,i,i+d);refreshRows();}}
    private void pick(){
        if(working)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType(pictures()?"image/*":"application/pdf");i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multiple());i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try{startActivityForResult(i,PICK);}catch(ActivityNotFoundException e){toast("System picker unavailable.");}
    }
    private void camera(){
        if(working)return;
        try{
            File dir=new File(getCacheDir(),"pdf-camera");if(!dir.exists()&&!dir.mkdirs())throw new IOException("Cannot prepare camera.");
            cameraFile=File.createTempFile("scan-", ".jpg",dir);Uri output=FileProvider.getUriForFile(this,getPackageName()+".camera",cameraFile);
            Intent intent=new Intent(MediaStore.ACTION_IMAGE_CAPTURE);intent.putExtra(MediaStore.EXTRA_OUTPUT,output);intent.setClipData(ClipData.newRawUri("Scan image",output));intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivityForResult(intent,CAMERA);
        }catch(Exception e){if(cameraFile!=null)cameraFile.delete();cameraFile=null;toast("Camera app unavailable.");}
    }
    private boolean isCamera(Uri uri){return (getPackageName()+".camera").equals(uri.getAuthority());}
    private void deleteCamera(Uri uri){if(isCamera(uri))try{getContentResolver().delete(uri,null,null);}catch(Exception ignored){}}
    private void deleteCameraSources(){for(Uri u:sources)deleteCamera(u);}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==CAMERA){
            if(cameraFile!=null){
                if(result==RESULT_OK&&cameraFile.length()>0&&sources.size()<100)sources.add(FileProvider.getUriForFile(this,getPackageName()+".camera",cameraFile));else cameraFile.delete();
                cameraFile=null;refreshRows();
            }return;
        }
        if(request==SAVE){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&pending!=null&&pending.exists())save(data.getData());
            else {if(pending!=null)pending.delete();pending=null;toast("Save cancelled.");}return;
        }
        if(request!=PICK||result!=RESULT_OK||data==null)return;
        if(!multiple()){deleteCameraSources();sources.clear();}
        ArrayList<Uri> selected=new ArrayList<>();
        if(data.getClipData()!=null)for(int i=0;i<data.getClipData().getItemCount();i++)selected.add(data.getClipData().getItemAt(i).getUri());
        else if(data.getData()!=null)selected.add(data.getData());
        for(Uri u:selected){
            if(sources.size()>=(pictures()?100:mode==Mode.MERGE?50:1)){toast("Selection limit reached.");break;}
            if(!sources.contains(u)){try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}sources.add(u);}
        }
        refreshRows();
    }
    private PdfMaker.Size pageSize(){
        int w=595,h=842;
        if(priorPaper==1){w=420;h=595;}
        if(priorPaper==2){
            double mmW=Double.parseDouble(priorWidth),mmH=Double.parseDouble(priorHeight);
            if(!Double.isFinite(mmW)||!Double.isFinite(mmH)||mmW<25.4||mmH<25.4||mmW>882||mmH>882)throw new IllegalArgumentException("Enter page dimensions between 25.4 and 882 mm.");
            w=(int)Math.round(mmW*72/25.4);h=(int)Math.round(mmH*72/25.4);
        }
        if((priorOrientation==1&&h>w)||(priorOrientation==0&&w>h)){int x=w;w=h;h=x;}
        return new PdfMaker.Size(w,h);
    }
    private void create(){
        if(working)return;capture();
        if(mode==Mode.TEXT&&priorText.trim().isEmpty()){toast("Enter text first.");return;}
        if(mode!=Mode.TEXT&&(sources.isEmpty()||(mode==Mode.MERGE&&sources.size()<2))){toast(mode==Mode.MERGE?"Choose at least two PDFs.":"Choose a file first.");return;}
        if(mode==Mode.SPLIT&&priorOrder.trim().isEmpty()){toast("Enter the pages to extract.");return;}
        final PdfMaker.Size size;
        try{size=pictures()||mode==Mode.TEXT?pageSize():null;}catch(Exception e){toast("Check the custom page size.");return;}
        final Mode task=mode;final List<Uri> input=new ArrayList<>(sources);
        final String documentText=priorText,order=priorOrder,rotatePages=priorRotate;final int angle=priorRotation*90,compression=priorQuality;
        showProgress("Creating PDF…");
        worker.execute(()->{
            File output=null,dir=null;
            try{
                dir=new File(getCacheDir(),"pdf-work-"+UUID.randomUUID());if(!dir.mkdirs())throw new IOException("Cannot create temporary workspace.");
                output=File.createTempFile("pdf-result-", ".pdf",getCacheDir());
                PdfMaker.Progress report=s->runOnUiThread(()->{if(progress!=null&&!disposed)progress.setMessage(s);});
                boolean smaller=true;
                switch(task){
                    case IMAGES:case SCAN:PdfMaker.images(this,input,size,output,dir,report);break;
                    case TEXT:PdfMaker.text(documentText,size,output,report);break;
                    case MERGE:PdfMaker.merge(this,input,output,dir,report);break;
                    case SPLIT:PdfMaker.edit(this,input.get(0),order,"",0,output,dir,report);break;
                    case EDIT:PdfMaker.edit(this,input.get(0),order,rotatePages,angle,output,dir,report);break;
                    case COMPRESS:smaller=PdfMaker.compress(this,input.get(0),compression,output,dir,report);break;
                }
                if(output.length()==0)throw new IOException("No output was generated.");
                try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(output,ParcelFileDescriptor.MODE_READ_ONLY);android.graphics.pdf.PdfRenderer check=new android.graphics.pdf.PdfRenderer(fd)){if(check.getPageCount()==0)throw new IOException("Output contains no pages.");}
                File finished=output;boolean reduced=smaller;
                runOnUiThread(()->{
                    dismissProgress();if(disposed){finished.delete();return;}
                    pending=finished;pendingName="Doc-Pro-"+task.name().toLowerCase(Locale.ROOT)+"-"+new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT).format(new Date())+".pdf";
                    if(!reduced)toast("No size reduction; original PDF copied.");
                    Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT);save.addCategory(Intent.CATEGORY_OPENABLE);save.setType("application/pdf");save.putExtra(Intent.EXTRA_TITLE,pendingName);
                    try{startActivityForResult(save,SAVE);}catch(ActivityNotFoundException e){finished.delete();pending=null;toast("File save picker unavailable.");}
                });
            }catch(Exception|OutOfMemoryError e){if(output!=null)output.delete();String message=e.getMessage();runOnUiThread(()->{dismissProgress();if(!disposed)alert("Could not create PDF",message==null?"Unsupported or oversized file.":message);});}
            finally{if(dir!=null){File[] files=dir.listFiles();if(files!=null)for(File f:files)f.delete();dir.delete();}}
        });
    }
    private void save(Uri destination){
        File file=pending;pending=null;showProgress("Saving PDF…");
        worker.execute(()->{
            try{
                try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(destination,"wt")){
                if(out==null)throw new IOException("Cannot write to the selected destination.");
                byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
                }
                runOnUiThread(()->{dismissProgress();if(!disposed)new AlertDialog.Builder(this,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert).setTitle("PDF saved").setMessage("Your new PDF is ready.").setNegativeButton("Done",null).setPositiveButton("Open",(d,w)->{
                    try{getContentResolver().takePersistableUriPermission(destination,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
                    Intent open=new Intent(this,MainActivity.class);open.setDataAndType(destination,"application/pdf");open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_ACTIVITY_CLEAR_TOP);startActivity(open);finish();
                }).show();});
            }catch(Exception e){runOnUiThread(()->{dismissProgress();if(!disposed)alert("Could not save","The destination may contain an incomplete file. Choose a writable location and try again.");});}finally{file.delete();}
        });
    }
    private void showProgress(String text){working=true;progress=new ProgressDialog(this);progress.setMessage(text);progress.setCancelable(false);progress.show();}
    private void dismissProgress(){working=false;if(progress!=null){progress.dismiss();progress=null;}}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void alert(String title,String message){new AlertDialog.Builder(this,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert).setTitle(title).setMessage(message).setPositiveButton("OK",null).show();}
    @Override public void onBackPressed(){if(working)return;if(mode!=null){clearForm();home();}else super.onBackPressed();}
    @Override protected void onDestroy(){disposed=true;dismissProgress();worker.shutdownNow();if(isFinishing()){deleteCameraSources();if(cameraFile!=null)cameraFile.delete();if(pending!=null)pending.delete();}super.onDestroy();}
}
