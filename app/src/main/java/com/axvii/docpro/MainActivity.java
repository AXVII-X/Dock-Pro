package com.axvii.docpro;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.webkit.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    static { System.loadLibrary("docpro_abi"); }
    private static final int PICK=11, MAX_RECENT=40;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private android.content.SharedPreferences prefs;
    private final List<Item> items=new ArrayList<>();
    private boolean dark,reading=false,onlyFavorites=false,pdfNight=false,zoomLock=false,disposed=false;
    private String kindFilter="All",query="",currentFormat="",currentName="",htmlBody="";
    private Uri currentUri;private File currentFile;private int generation,page=0,total=0;
    private LinearLayout root,list;private FrameLayout content;
    private PdfCanvas pdf;private WebView web;private TextView pageLabel,titleLabel;private ProgressBar busy;
    private int bg,surface,surface2,ink,muted,accent,accentSoft,border;
    private static class Item{
        String uri,name,kind;long opened;boolean favorite;int page;
        Item(String u,String n,String k,long t,boolean f,int p){uri=u;name=n;kind=k;opened=t;favorite=f;page=p;}
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);prefs=getSharedPreferences("docpro",MODE_PRIVATE);
        File[] leftover=getCacheDir().listFiles((dir,n)->n.startsWith("document-"));if(leftover!=null)for(File tmp:leftover)tmp.delete();
        dark=prefs.getBoolean("dark",(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES);
        pdfNight=prefs.getBoolean("pdfNight",false);loadItems();theme();showHome();
        Uri data=getIntent().getData();if(data!=null)open(data);
        else if(state!=null&&state.getString("uri")!=null)open(Uri.parse(state.getString("uri")));
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);if(i.getData()!=null)open(i.getData());}
    @Override protected void onSaveInstanceState(Bundle o){if(reading&&currentUri!=null)o.putString("uri",currentUri.toString());super.onSaveInstanceState(o);}
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);}
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private void theme(){
        bg=dark?0xff11131a:0xfff6f7fb;surface=dark?0xff1b1e29:0xffffffff;surface2=dark?0xff252937:0xffeef0f8;
        ink=dark?0xfff0f1fa:0xff171b2c;muted=dark?0xffadb3cd:0xff646c83;accent=dark?0xffaab8ff:0xff4559dc;
        accentSoft=dark?0xff333d67:0xffe3e8ff;border=dark?0xff34394a:0xffdde2f0;
        if(android.os.Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(bg);getWindow().setNavigationBarColor(bg);
        getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }
    private GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private GradientDrawable outlined(int color,int radius){GradientDrawable d=shape(color,radius);d.setStroke(dp(1),border);return d;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private TextView text(String s,int sp,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(sp);t.setFontFeatureSettings("kern");if(bold)t.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));return t;}
    private void padding(View v,int a,int b,int c,int d){v.setPadding(dp(a),dp(b),dp(c),dp(d));}
    private void gap(LinearLayout l,int h){l.addView(new Space(this),new LinearLayout.LayoutParams(1,dp(h)));}
    private TextView control(String label,boolean selected,Runnable r){
        TextView b=text(label,14,selected?accent:ink,true);b.setGravity(Gravity.CENTER);b.setMinHeight(dp(48));padding(b,13,9,13,9);b.setBackground(shape(selected?accentSoft:surface2,15));b.setOnClickListener(v->r.run());b.setClickable(true);b.setFocusable(true);return b;
    }
    private void addControl(LinearLayout bar,TextView b){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.setMargins(dp(3),0,dp(3),0);bar.addView(b,p);}
    private void layout(){
        root=column();root.setBackgroundColor(bg);
        // Target 35 edge-to-edge: keep controls inside safe system-bar insets.
        root.setOnApplyWindowInsetsListener((v,in)->{
            if(android.os.Build.VERSION.SDK_INT>=30){android.graphics.Insets bars=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(bars.left,bars.top,bars.right,bars.bottom);}
            else v.setPadding(0,0,0,0);
            return in;
        });
        setContentView(root);root.requestApplyInsets();
    }
    private void loadItems(){
        try{JSONArray a=new JSONArray(prefs.getString("items","[]"));for(int i=0;i<a.length();i++){
            JSONObject x=a.getJSONObject(i);items.add(new Item(x.getString("uri"),x.getString("name"),x.getString("kind"),x.optLong("opened"),x.optBoolean("favorite"),x.optInt("page")));
        }}catch(Exception ignored){}
    }
    private void saveItems(){
        JSONArray a=new JSONArray();for(Item i:items)try{
            JSONObject x=new JSONObject();x.put("uri",i.uri);x.put("name",i.name);x.put("kind",i.kind);x.put("opened",i.opened);x.put("favorite",i.favorite);x.put("page",i.page);a.put(x);
        }catch(Exception ignored){}prefs.edit().putString("items",a.toString()).apply();
    }
    private Item findItem(Uri u){if(u==null)return null;for(Item i:items)if(i.uri.equals(u.toString()))return i;return null;}
    private void remember(){
        Item i=findItem(currentUri);if(i==null){i=new Item(currentUri.toString(),currentName,currentFormat,System.currentTimeMillis(),false,0);items.add(i);}
        i.name=currentName;i.kind=currentFormat;i.opened=System.currentTimeMillis();
        items.sort((a,b)->Long.compare(b.opened,a.opened));
        for(int j=items.size()-1;j>=MAX_RECENT;j--)if(!items.get(j).favorite)items.remove(j);
        saveItems();
    }
    private void showHome(){
        reading=false;theme();layout();
        LinearLayout header=row();padding(header,20,16,20,8);
        TextView mark=text("DOC",16,0xffffffff,true);mark.setGravity(Gravity.CENTER);mark.setBackground(shape(0xff4559dc,15));header.addView(mark,new LinearLayout.LayoutParams(dp(50),dp(50)));
        LinearLayout headings=column();padding(headings,12,0,0,0);headings.addView(text("Doc Pro",26,ink,true));headings.addView(text("Your documents",13,muted,false));
        header.addView(headings,new LinearLayout.LayoutParams(0,-2,1));
        TextView mode=control(dark?"Light":"Dark",false,()->{dark=!dark;prefs.edit().putBoolean("dark",dark).apply();showHome();});header.addView(mode);root.addView(header);
        LinearLayout main=column();padding(main,20,4,20,0);root.addView(main,new LinearLayout.LayoutParams(-1,0,1));
        TextView open=text("＋   Open a document",17,0xffffffff,true);open.setGravity(Gravity.CENTER);open.setBackground(shape(0xff4559dc,20));padding(open,14,20,14,20);open.setOnClickListener(v->pick());main.addView(open,new LinearLayout.LayoutParams(-1,dp(62)));
        gap(main,14);EditText search=new EditText(this);search.setSingleLine(true);search.setTextSize(15);search.setTextColor(ink);search.setHintTextColor(muted);search.setHint("Search recent documents");search.setBackground(outlined(surface,17));padding(search,16,6,16,6);search.setText(query);main.addView(search,new LinearLayout.LayoutParams(-1,dp(54)));
        gap(main,12);
        HorizontalScrollView filterScroll=new HorizontalScrollView(this);filterScroll.setHorizontalScrollBarEnabled(false);LinearLayout filters=row();
        for(String k:new String[]{"All","PDF","Word","Notes","TXT"})addControl(filters,control(k,kindFilter.equals(k),()->{kindFilter=k;showHome();}));filterScroll.addView(filters);main.addView(filterScroll);
        gap(main,12);
        LinearLayout section=row();TextView title=text(onlyFavorites?"Favourites":"Recent documents",19,ink,true);section.addView(title,new LinearLayout.LayoutParams(0,-2,1));TextView star=control(onlyFavorites?"All recent":"Favourites",onlyFavorites,()->{onlyFavorites=!onlyFavorites;showHome();});section.addView(star);main.addView(section);
        ScrollView sv=new ScrollView(this);sv.setFillViewport(true);sv.setClipToPadding(false);list=column();gap(list,10);sv.addView(list);main.addView(sv,new LinearLayout.LayoutParams(-1,0,1));
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){query=s.toString();updateList();}public void afterTextChanged(Editable e){}});
        updateList();
    }
    private void updateList(){
        if(list==null)return;list.removeAllViews();int count=0;
        for(Item i:items){
            if(onlyFavorites&&!i.favorite)continue;
            if(!i.name.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))continue;
            boolean ok=kindFilter.equals("All")||kindFilter.equals("PDF")&&i.kind.equals("pdf")||kindFilter.equals("Word")&&i.kind.startsWith("doc")||kindFilter.equals("Notes")&&i.kind.startsWith("sdoc")||kindFilter.equals("TXT")&&i.kind.equals("txt");
            if(!ok)continue;count++;
            LinearLayout cell=row();padding(cell,12,11,10,11);cell.setBackground(outlined(surface,18));
            int iconColor=i.kind.equals("pdf")?0xffb84355:i.kind.startsWith("sdoc")?0xffbd7928:0xff4559dc;
            TextView icon=text(i.kind.toUpperCase(Locale.ROOT),11,0xffffffff,true);icon.setGravity(Gravity.CENTER);icon.setBackground(shape(iconColor,13));cell.addView(icon,new LinearLayout.LayoutParams(dp(54),dp(52)));
            LinearLayout names=column();padding(names,12,2,6,2);TextView name=text(i.name,15,ink,true);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);names.addView(name);names.addView(text(i.kind.toUpperCase(Locale.ROOT)+(i.kind.equals("pdf")?"  ·  Page "+(i.page+1):"  ·  Document"),12,muted,false));cell.addView(names,new LinearLayout.LayoutParams(0,-2,1));
            TextView st=control(i.favorite?"★":"☆",i.favorite,()->{i.favorite=!i.favorite;saveItems();updateList();});st.setContentDescription(i.favorite?"Remove favourite":"Add favourite");cell.addView(st);
            cell.setOnClickListener(v->open(Uri.parse(i.uri)));cell.setOnLongClickListener(v->{dialog().setTitle(i.name).setItems(new String[]{"Remove from recent files","Open document"},(d,w)->{if(w==0){items.remove(i);saveItems();updateList();}else open(Uri.parse(i.uri));}).show();return true;});
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(9);list.addView(cell,p);
        }
        if(count==0){
            LinearLayout empty=column();empty.setGravity(Gravity.CENTER);padding(empty,24,35,24,35);
            TextView glyph=text("DOC",22,accent,true);glyph.setGravity(Gravity.CENTER);glyph.setBackground(shape(accentSoft,22));empty.addView(glyph,new LinearLayout.LayoutParams(dp(78),dp(78)));gap(empty,16);
            empty.addView(text(items.isEmpty()?"No documents yet":"No matching documents",17,ink,true));
            TextView hint=text(items.isEmpty()?"Open a PDF, Word or Samsung Notes file to get started.":"Try another search or filter.",13,muted,false);hint.setGravity(Gravity.CENTER);gap(empty,6);empty.addView(hint);list.addView(empty,new LinearLayout.LayoutParams(-1,-2));
        }
    }
    private void pick(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);try{startActivityForResult(i,PICK);}catch(ActivityNotFoundException e){toast("No system file picker found.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==PICK&&result==RESULT_OK&&data!=null&&data.getData()!=null){
        Uri u=data.getData();try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}open(u);
    }}
    private String name(Uri u){
        if("content".equals(u.getScheme()))try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)return c.getString(0);}catch(Exception ignored){}
        String n=u.getLastPathSegment();return n==null?"Document":n.substring(n.lastIndexOf('/')+1);
    }
    private void open(Uri u){
        if(!"content".equals(u.getScheme())&&!"file".equals(u.getScheme())){toast("Choose a local document.");return;}
        String n=name(u),mime=null;try{mime=getContentResolver().getType(u);}catch(Exception ignored){}
        String f=ReaderCore.format(n,mime);if(f.isEmpty()){toast("Choose PDF, DOC, DOCX, SDOC, SDOCX or TXT.");return;}
        abandon();currentUri=u;currentName=n;currentFormat=f;page=0;total=0;htmlBody="";
        Item previous=findItem(u);if(previous!=null)page=Math.max(0,previous.page);
        reading=true;showReader();final int token=++generation;final int restored=page;
        worker.execute(()->{
            File local=null;
            try{
                local=File.createTempFile("document-", "."+f,getCacheDir());
                try(InputStream in=getContentResolver().openInputStream(u);OutputStream out=new FileOutputStream(local)){
                    if(in==null)throw new IOException("Cannot read this file.");byte[] buf=new byte[32768];int k;long size=0,limit=f.equals("pdf")?512L*1024*1024:96L*1024*1024;
                    while((k=in.read(buf))!=-1){if((size+=k)>limit)throw new IOException("File exceeds this reader's size limit.");out.write(buf,0,k);}
                }
                final File completed=local;
                if(f.equals("pdf")){
                    int count;
                    try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(local,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer renderer=new PdfRenderer(fd)){count=renderer.getPageCount();}
                    if(count<1)throw new IOException("This PDF contains no pages.");
                    final int c=count;
                    runOnUiThread(()->{if(stale(token)){completed.delete();return;}currentFile=completed;remember();total=c;page=Math.min(restored,total-1);renderPage();});
                }else{
                    String body=ReaderCore.read(local,f);runOnUiThread(()->{if(stale(token)){completed.delete();return;}currentFile=completed;remember();htmlBody=body;presentText();});
                }
            }catch(Exception|OutOfMemoryError e){if(local!=null)local.delete();String message=e.getMessage();runOnUiThread(()->{if(!stale(token))error(message==null?"Unable to open the document.":message);});}
        });
    }
    private boolean stale(int token){return disposed||!reading||token!=generation;}
    private void showReader(){
        theme();layout();
        LinearLayout head=row();padding(head,10,8,10,8);head.addView(control("‹",false,this::returnHome));
        LinearLayout titleCol=column();padding(titleCol,10,0,4,0);titleLabel=text(currentName,16,ink,true);titleLabel.setSingleLine();titleLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);titleCol.addView(titleLabel);titleCol.addView(text(currentFormat.toUpperCase(Locale.ROOT)+"  ·  Read only",12,muted,false));head.addView(titleCol,new LinearLayout.LayoutParams(0,-2,1));
        head.addView(control("⋯",false,this::readerMenu));root.addView(head);
        content=new FrameLayout(this);content.setBackgroundColor(surface2);root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        busy=new ProgressBar(this);FrameLayout.LayoutParams bp=new FrameLayout.LayoutParams(dp(40),dp(40),Gravity.CENTER);content.addView(busy,bp);
        if(currentFormat.equals("pdf")){
            LinearLayout bottom=column();padding(bottom,7,5,7,8);root.addView(bottom);
            LinearLayout pages=row();pages.addView(control("‹ Prev",false,()->go(-1)));
            pageLabel=text("Opening…",15,ink,true);pageLabel.setGravity(Gravity.CENTER);pageLabel.setMinHeight(dp(48));pageLabel.setOnClickListener(v->jump());pages.addView(pageLabel,new LinearLayout.LayoutParams(0,-2,1));pages.addView(control("Next ›",false,()->go(1)));bottom.addView(pages);
            HorizontalScrollView hsv=new HorizontalScrollView(this);hsv.setHorizontalScrollBarEnabled(false);LinearLayout tools=row();
            addControl(tools,control("−",false,()->{if(pdf!=null)pdf.zoomBy(.8f);}));addControl(tools,control("+",false,()->{if(pdf!=null)pdf.zoomBy(1.25f);}));
            addControl(tools,control("Fit",false,()->{if(pdf!=null)pdf.fit();}));
            TextView lock=control(zoomLock?"Unlock zoom":"Lock zoom",zoomLock,()->{zoomLock=!zoomLock;if(pdf!=null)pdf.lock(zoomLock);refreshTools(tools);});
            addControl(tools,lock);addControl(tools,control("Night",pdfNight,()->{pdfNight=!pdfNight;prefs.edit().putBoolean("pdfNight",pdfNight).apply();if(pdf!=null)pdf.night(pdfNight);refreshTools(tools);}));
            hsv.addView(tools);bottom.addView(hsv);
        }else{
            LinearLayout bottom=row();padding(bottom,10,7,10,9);addControl(bottom,control("Find",false,this::findInText));addControl(bottom,control("A−",false,()->font(-10)));addControl(bottom,control("A+",false,()->font(10)));root.addView(bottom);
        }
    }
    private void refreshTools(LinearLayout tools){
        // Update the visible toggle controls without rebuilding the current page.
        for(int i=0;i<tools.getChildCount();i++){
            View v=tools.getChildAt(i);if(!(v instanceof TextView))continue;TextView t=(TextView)v;
            if(t.getText().toString().contains("zoom")){t.setText(zoomLock?"Unlock zoom":"Lock zoom");t.setTextColor(zoomLock?accent:ink);t.setBackground(shape(zoomLock?accentSoft:surface2,15));}
            if(t.getText().toString().equals("Night")){t.setTextColor(pdfNight?accent:ink);t.setBackground(shape(pdfNight?accentSoft:surface2,15));}
        }
    }
    private void renderPage(){
        if(currentFile==null||total<1)return;final int token=++generation, index=page, count=total;final File file=currentFile;
        pageLabel.setText((page+1)+" / "+total+"  ·  Go to");busy.setVisibility(View.VISIBLE);
        worker.execute(()->{
            Bitmap bm=null;
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer renderer=new PdfRenderer(fd);PdfRenderer.Page p=renderer.openPage(index)){
                float scale=Math.min(4f,3200f/Math.max(p.getWidth(),p.getHeight()));int w=Math.max(1,Math.round(p.getWidth()*scale)),h=Math.max(1,Math.round(p.getHeight()*scale));
                bm=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);bm.eraseColor(Color.WHITE);p.render(bm,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                Bitmap result=bm;
                runOnUiThread(()->{if(stale(token)){result.recycle();return;}if(pdf==null){pdf=new PdfCanvas(this,this::go);pdf.background(surface2);content.addView(pdf,0,new FrameLayout.LayoutParams(-1,-1));}pdf.page(result);pdf.night(pdfNight);pdf.lock(zoomLock);busy.setVisibility(View.GONE);Item i=findItem(currentUri);if(i!=null){i.page=index;saveItems();}});
            }catch(Exception|OutOfMemoryError e){if(bm!=null&&!bm.isRecycled())bm.recycle();String message=e.getMessage();runOnUiThread(()->{if(!stale(token))error(message==null?"Cannot render PDF.":message);});}
        });
    }
    private void go(int delta){if(total==0)return;int p=page+delta;if(p>=0&&p<total){page=p;renderPage();}}
    private void jump(){if(total==0)return;EditText e=new EditText(this);e.setTextColor(ink);e.setHintTextColor(muted);e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);e.setText(String.valueOf(page+1));e.selectAll();dialog().setTitle("Go to page (1–"+total+")").setView(e).setNegativeButton("Cancel",null).setPositiveButton("Go",(d,w)->{try{int n=Integer.parseInt(e.getText().toString());if(n>=1&&n<=total){page=n-1;renderPage();}else toast("Page out of range.");}catch(Exception ex){toast("Enter a valid page.");}}).show();}
    private String documentHtml(){
        String fg=dark?"#ecedf7":"#192033",paper=dark?"#1b1e29":"#ffffff",sub=dark?"#aab8ff":"#4559dc";
        return "<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; style-src 'unsafe-inline'; img-src data:;\"><style>body{background:"+paper+";color:"+fg+";font:17px/1.7 sans-serif;padding:20px;overflow-wrap:anywhere;margin:0}p{margin:0 0 15px;white-space:pre-wrap}h2{font-size:21px;line-height:1.3;margin:24px 0 12px}.notice{background:"+(dark?"#30354a":"#edf0ff")+";border-radius:12px;padding:13px;color:"+sub+";white-space:normal;font-size:13px}img{max-width:100%;height:auto;border-radius:8px}figure{margin:16px 0}figcaption{font-size:12px;color:"+sub+"}table{border-collapse:collapse;width:100%;margin:14px 0}td{border:1px solid #9299ae;padding:7px;vertical-align:top}td p{margin:0 0 5px}</style></head><body>"+htmlBody+"</body></html>";
    }
    private void presentText(){
        busy.setVisibility(View.GONE);web=new WebView(this);web.setBackgroundColor(surface);
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(false);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setBlockNetworkLoads(true);s.setBuiltInZoomControls(true);s.setDisplayZoomControls(false);s.setTextZoom(prefs.getInt("textZoom",100));
        web.setWebViewClient(new WebViewClient(){@Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){return true;}});
        content.addView(web,0,new FrameLayout.LayoutParams(-1,-1));web.loadDataWithBaseURL(null,documentHtml(),"text/html","UTF-8",null);
    }
    private void font(int d){if(web==null)return;int size=Math.max(70,Math.min(200,web.getSettings().getTextZoom()+d));web.getSettings().setTextZoom(size);prefs.edit().putInt("textZoom",size).apply();}
    private void findInText(){if(web==null)return;EditText e=new EditText(this);e.setTextColor(ink);e.setHintTextColor(muted);e.setSingleLine();e.setHint("Text to find");dialog().setTitle("Find in document").setView(e).setNegativeButton("Cancel",null).setPositiveButton("Find",(d,w)->{String q=e.getText().toString();if(q.isEmpty())return;web.setFindListener((active,count,done)->{if(done)toast(count+" matches");});web.findAllAsync(q);dialog().setTitle("Find: "+q).setItems(new String[]{"Next match","Previous match","Clear search"},(x,i)->{if(web==null)return;if(i==2)web.clearMatches();else web.findNext(i==0);}).setPositiveButton("Close",null).show();}).show();}
    private void readerMenu(){
        Item i=findItem(currentUri);String favorite=i!=null&&i.favorite?"Remove favourite":"Add favourite";
        dialog().setTitle("Document tools").setItems(new String[]{favorite,"Open another document","Return to library"},(d,k)->{if(k==0){if(i!=null){i.favorite=!i.favorite;saveItems();toast(i.favorite?"Added to favourites":"Removed from favourites");}}else if(k==1)pick();else returnHome();}).show();
    }
    private void error(String reason){if(busy!=null)busy.setVisibility(View.GONE);dialog().setTitle("Could not open document").setMessage(reason).setPositiveButton("Back to library",(d,w)->returnHome()).setCancelable(false).show();}
    private AlertDialog.Builder dialog(){return new AlertDialog.Builder(this,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert);}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private void abandon(){
        generation++;if(pdf!=null){pdf.close();pdf=null;}if(web!=null){web.destroy();web=null;}
        File old=currentFile;currentFile=null;if(old!=null)worker.execute(old::delete);
    }
    private void returnHome(){abandon();currentUri=null;showHome();}
    @Override public void onBackPressed(){if(reading)returnHome();else super.onBackPressed();}
    @Override protected void onDestroy(){disposed=true;abandon();worker.shutdown();super.onDestroy();}
}
