package com.axvii.docpro;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.provider.DocumentsContract;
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
    private static final int PICK=11, PICK_TREE=12, MAX_RECENT=40;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ExecutorService indexWorker=Executors.newSingleThreadExecutor();
    private android.content.SharedPreferences prefs;
    private final List<Item> items=new ArrayList<>();
    private final List<Item> indexedFiles=new ArrayList<>();
    private final List<Uri> selectedFolders=new ArrayList<>();
    private final EnumMap<FileGroup,TextView> groupCounts=new EnumMap<>(FileGroup.class);
    private FileGroup activeGroup;
    private boolean formatsExpanded=false,indexing=false,indexLimited=false;
    private int indexVersion,indexErrors;
    private long lastScan;
    private Future<?> indexTask;
    private String categoryQuery="";
    private TextView categoryStatus;
    private ListView categoryList;
    private TextView categoryEmpty;
    private FileListAdapter categoryAdapter;
    private boolean dark,reading=false,onlyFavorites=false,pdfNight=false,zoomLock=false,disposed=false;
    private String query="",currentFormat="",currentName="",htmlBody="";
    private Uri currentUri;private File currentFile;private int generation,page=0,total=0;
    private LinearLayout root,list;private FrameLayout content;
    private PdfCanvas pdf;private WebView web;private TextView titleLabel;private ReaderToolbar toolbar;private ProgressBar busy;
    private int bg,surface,surface2,ink,muted,accent,accentSoft,border;
    private volatile int searchGeneration;
    private LinearLayout pdfSearchPanel;
    private EditText pdfSearchInput;
    private TextView pdfSearchStatus,pdfSearchPrev,pdfSearchNext;
    private List<PdfSearch.Hit> pdfHits=Collections.emptyList();
    private int activeHit=-1,shownPdfPage=-1;
    private boolean pdfSearchLimited;
    private static class Item{
        String uri,name,kind;long opened;boolean favorite;int page;
        Item(String u,String n,String k,long t,boolean f,int p){uri=u;name=n;kind=k;opened=t;favorite=f;page=p;}
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(getApplicationContext());prefs=getSharedPreferences("docpro",MODE_PRIVATE);
        File[] leftover=getCacheDir().listFiles((dir,n)->n.startsWith("document-"));if(leftover!=null)for(File tmp:leftover)tmp.delete();
        dark=prefs.getBoolean("dark",(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES);
        pdfNight=prefs.getBoolean("pdfNight",false);loadItems();loadFolders();
        if(state!=null)formatsExpanded=state.getBoolean("formatsExpanded",false);
        theme();showHome();
        if(state!=null&&state.getString("fileGroup")!=null){
            try{categoryQuery=state.getString("categoryQuery","");showCategory(FileGroup.valueOf(state.getString("fileGroup")),false);}catch(IllegalArgumentException ignored){}
        }
        Uri data=getIntent().getData();if(data!=null)open(data);
        else if(state!=null&&state.getString("uri")!=null)open(Uri.parse(state.getString("uri")));
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);if(i.getData()!=null)open(i.getData());}
    @Override protected void onSaveInstanceState(Bundle o){
        if(reading&&currentUri!=null)o.putString("uri",currentUri.toString());
        if(activeGroup!=null){o.putString("fileGroup",activeGroup.name());o.putString("categoryQuery",categoryQuery);}
        o.putBoolean("formatsExpanded",formatsExpanded);super.onSaveInstanceState(o);
    }
    @Override protected void onResume(){super.onResume();if(!selectedFolders.isEmpty()&&!indexing&&(lastScan==0||SystemClock.elapsedRealtime()-lastScan>5000))refreshIndex();}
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
    private Drawable glassTile(boolean selected){
        int[] colors=dark?(selected?new int[]{0xe04c568b,0xe32e385e}:new int[]{0xd93b4359,0xee222839})
                         :(selected?new int[]{0xffffffff,0xffdce4ff}:new int[]{0xffffffff,0xffeaf0fb});
        GradientDrawable panel=new GradientDrawable(GradientDrawable.Orientation.TL_BR,colors);
        panel.setCornerRadius(dp(18));
        panel.setStroke(dp(1),selected?(dark?0xff8c9fff:0xff8093e9):(dark?0x55c6d5ff:0xffd4dff4));
        GradientDrawable mask=shape(Color.WHITE,18);
        return new RippleDrawable(ColorStateList.valueOf(dark?0x33e0e6ff:0x337080cc),panel,mask);
    }
    /** Simple vector folder glyph, rendered at the phone's actual density. */
    private final class FolderGlyph extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;
        FolderGlyph(int color){super(MainActivity.this);this.color=color;setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);canvas.save();canvas.scale(getWidth()/32f,getHeight()/32f);
            Path folder=new Path();folder.moveTo(3,8);folder.quadTo(3,6,5,6);folder.lineTo(12,6);folder.lineTo(15,10);folder.lineTo(27,10);
            folder.quadTo(29,10,29,12);folder.lineTo(29,24);folder.quadTo(29,26,27,26);folder.lineTo(5,26);folder.quadTo(3,26,3,24);folder.close();
            paint.setStyle(Paint.Style.FILL);paint.setColor((color&0x00ffffff)|0x30000000);canvas.drawPath(folder,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.8f);paint.setStrokeJoin(Paint.Join.ROUND);paint.setColor(color);canvas.drawPath(folder,paint);
            canvas.restore();
        }
    }
    private int groupColor(FileGroup group){
        if(!dark)return formatColor(group.firstFormat());
        switch(group){
            case PDF:return 0xfff28b9a;
            case WORD:return 0xff91b1ff;
            case POWERPOINT:return 0xffffa96e;
            case EXCEL:return 0xff70d2a0;
            case NOTES:return 0xffebbc6d;
            case TEXT:default:return 0xffb3b4ff;
        }
    }
    private LinearLayout groupRow(FileGroup group){
        LinearLayout cell=row();padding(cell,14,8,14,8);cell.setBackground(glassTile(false));cell.setMinimumHeight(dp(54));
        cell.addView(new FolderGlyph(groupColor(group)),new LinearLayout.LayoutParams(dp(30),dp(30)));
        TextView label=text(group.label,15,ink,true);padding(label,12,0,4,0);label.setSingleLine(true);
        cell.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        TextView count=text(String.valueOf(filesFor(group).size()),12,muted,false);groupCounts.put(group,count);
        cell.addView(count);TextView next=text("›",24,muted,false);padding(next,10,0,0,0);cell.addView(next);
        cell.setOnClickListener(v->showCategory(group,true));cell.setFocusable(true);
        return cell;
    }
    private void updateGroupCounts(){
        if(reading||activeGroup!=null)return;
        for(Map.Entry<FileGroup,TextView> e:groupCounts.entrySet())e.getValue().setText(String.valueOf(filesFor(e.getKey()).size()));
    }
    private int formatColor(String kind){
        if(kind.equals("pdf"))return 0xffb84355;
        if(kind.startsWith("sdoc"))return 0xffbd7928;
        if(kind.startsWith("ppt"))return 0xffc45f35;
        if(kind.equals("xlsx"))return 0xff22845b;
        if(kind.startsWith("doc"))return 0xff3668c9;
        return 0xff5260ba;
    }
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private TextView text(String s,int sp,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(sp);t.setFontFeatureSettings("kern");if(bold)t.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));return t;}
    private void padding(View v,int a,int b,int c,int d){v.setPadding(dp(a),dp(b),dp(c),dp(d));}
    private void gap(LinearLayout l,int h){l.addView(new Space(this),new LinearLayout.LayoutParams(1,dp(h)));}
    private TextView control(String label,boolean selected,Runnable r){
        TextView b=text(label,14,selected?accent:ink,true);b.setGravity(Gravity.CENTER);b.setMinHeight(dp(48));padding(b,13,9,13,9);b.setBackground(shape(selected?accentSoft:surface2,15));b.setOnClickListener(v->r.run());b.setClickable(true);b.setFocusable(true);return b;
    }
    private View searchIcon(boolean selected,String description,Runnable action){
        View glyph=new View(this){
            private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                super.onDraw(c);
                float d=dp(25),x=(getWidth()-d)/2f,y=(getHeight()-d)/2f;
                c.save();c.translate(x,y);c.scale(d/24f,d/24f);
                paint.setColor(selected?accent:ink);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2f);paint.setStrokeCap(Paint.Cap.ROUND);
                c.drawCircle(10.3f,10.3f,6.3f,paint);c.drawLine(15f,15f,21f,21f,paint);c.restore();
            }
            @Override public CharSequence getAccessibilityClassName(){return android.widget.Button.class.getName();}
        };
        glyph.setContentDescription(description);glyph.setBackground(glassTile(selected));glyph.setMinimumHeight(dp(48));glyph.setMinimumWidth(dp(48));glyph.setFocusable(true);glyph.setOnClickListener(v->action.run());return glyph;
    }
    private void addControl(LinearLayout bar,View b){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.setMargins(dp(3),0,dp(3),0);bar.addView(b,p);}
    private void layout(){
        root=column();root.setBackgroundColor(bg);
        // Target 37 edge-to-edge: keep controls inside safe system-bar insets.
        root.setOnApplyWindowInsetsListener((v,in)->{
            if(android.os.Build.VERSION.SDK_INT>=30){android.graphics.Insets bars=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());android.graphics.Insets ime=in.getInsets(WindowInsets.Type.ime());v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));}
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
    private Item findItem(Uri u){
        if(u==null)return null;String key=StorageIndex.key(u);
        for(Item i:items)if(StorageIndex.key(Uri.parse(i.uri)).equals(key))return i;return null;
    }
    private List<Item> filesFor(FileGroup group){
        Map<String,Item> unique=new LinkedHashMap<>();
        // Prefer a currently authorized tree URI when a file also appears in recents.
        for(Item i:items)if(group.matches(i.kind))unique.put(StorageIndex.key(Uri.parse(i.uri)),i);
        for(Item file:indexedFiles)if(group.matches(file.kind)){
            String key=StorageIndex.key(Uri.parse(file.uri));
            Item old=unique.get(key);
            if(old==null)unique.put(key,file);
            else unique.put(key,new Item(file.uri,file.name,file.kind,old.opened,old.favorite,old.page));
        }
        List<Item> result=new ArrayList<>(unique.values());
        result.sort((a,b)->{int c=a.name.compareToIgnoreCase(b.name);return c!=0?c:a.uri.compareTo(b.uri);});
        return result;
    }
    private void toggleFavorite(Item item){
        Item saved=findItem(Uri.parse(item.uri));
        if(saved==null){saved=new Item(item.uri,item.name,item.kind,0,false,0);items.add(saved);}
        saved.favorite=!saved.favorite;
        if(!saved.favorite&&saved.opened==0)items.remove(saved);
        saveItems();updateList();updateGroupCounts();
    }
    private void loadFolders(){
        try{JSONArray a=new JSONArray(prefs.getString("documentTrees","[]"));
            for(int i=0;i<a.length()&&selectedFolders.size()<12;i++){
                Uri u=Uri.parse(a.getString(i));if(!selectedFolders.contains(u))selectedFolders.add(u);
            }
        }catch(Exception ignored){}
    }
    private void saveFolders(){
        JSONArray a=new JSONArray();for(Uri u:selectedFolders)a.put(u.toString());
        prefs.edit().putString("documentTrees",a.toString()).apply();
    }
    private void refreshIndex(){
        if(disposed)return;
        int token=++indexVersion;lastScan=SystemClock.elapsedRealtime();
        if(indexTask!=null)indexTask.cancel(true);
        if(selectedFolders.isEmpty()){
            indexing=false;indexLimited=false;indexErrors=0;indexedFiles.clear();
            if(!reading){updateGroupCounts();updateList();}return;
        }
        indexing=true;if(!reading){updateGroupCounts();updateCategoryStatus();}
        List<Uri> roots=new ArrayList<>(selectedFolders);
        indexTask=indexWorker.submit(()->{
            StorageIndex.Result result=StorageIndex.scan(getApplicationContext(),roots);
            runOnUiThread(()->{
                if(disposed||token!=indexVersion)return;
                indexedFiles.clear();
                for(StorageIndex.Entry f:result.entries)indexedFiles.add(new Item(f.uri.toString(),f.name,f.kind,0,false,0));
                indexLimited=result.limited;indexErrors=result.inaccessible;indexing=false;
                if(!reading){updateGroupCounts();updateList();}
            });
        });
    }
    private void pickFolder(){
        if(selectedFolders.size()>=12){toast("Folder limit reached. Remove a folder first.");return;}
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try{startActivityForResult(i,PICK_TREE);}catch(ActivityNotFoundException e){toast("No system folder picker found.");}
    }
    private String folderName(Uri uri){
        try{return DocumentsContract.getTreeDocumentId(uri);}catch(Exception e){return "Selected folder";}
    }
    private void manageFolders(){
        if(selectedFolders.isEmpty()){pickFolder();return;}
        List<String> options=new ArrayList<>();options.add("Add a folder");
        for(Uri u:selectedFolders)options.add("Remove: "+folderName(u));
        dialog().setTitle("Selected storage folders").setItems(options.toArray(new String[0]),(d,k)->{
            if(k==0){pickFolder();return;}
            if(k-1>=selectedFolders.size())return;
            Uri u=selectedFolders.get(k-1);
            dialog().setTitle("Remove folder access?").setMessage("This only removes Doc Pro's folder access. Your files are not deleted.")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove",(dd,ww)->{
                    selectedFolders.remove(u);saveFolders();
                    try{getContentResolver().releasePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
                    indexedFiles.clear();if(activeGroup!=null&&!reading)showCategory(activeGroup,false);refreshIndex();
                }).show();
        }).setNegativeButton("Close",null).show();
    }
    private void remember(){
        Item i=findItem(currentUri);if(i==null){i=new Item(currentUri.toString(),currentName,currentFormat,System.currentTimeMillis(),false,0);items.add(i);}
        i.uri=currentUri.toString();i.name=currentName;i.kind=currentFormat;i.opened=System.currentTimeMillis();
        items.sort((a,b)->Long.compare(b.opened,a.opened));
        for(int j=items.size()-1;j>=MAX_RECENT;j--)if(!items.get(j).favorite)items.remove(j);
        saveItems();
    }
    private void showHome(){
        reading=false;activeGroup=null;categoryList=null;categoryStatus=null;categoryEmpty=null;categoryAdapter=null;groupCounts.clear();theme();layout();
        LinearLayout header=row();padding(header,20,16,20,8);
        TextView mark=text("DOC",16,0xffffffff,true);mark.setGravity(Gravity.CENTER);mark.setBackground(shape(0xff4559dc,15));header.addView(mark,new LinearLayout.LayoutParams(dp(50),dp(50)));
        LinearLayout headings=column();padding(headings,12,0,0,0);headings.addView(text("Doc Pro",26,ink,true));headings.addView(text("Your documents",13,muted,false));
        header.addView(headings,new LinearLayout.LayoutParams(0,-2,1));
        TextView mode=control(dark?"Light":"Dark",false,()->{dark=!dark;prefs.edit().putBoolean("dark",dark).apply();showHome();});header.addView(mode);root.addView(header);
        ScrollView library=new ScrollView(this);library.setFillViewport(true);library.setVerticalScrollBarEnabled(false);
        LinearLayout main=column();padding(main,20,4,20,14);library.addView(main,new ScrollView.LayoutParams(-1,-2));root.addView(library,new LinearLayout.LayoutParams(-1,0,1));
        TextView open=text("＋   Open a document",17,0xffffffff,true);open.setGravity(Gravity.CENTER);open.setBackground(shape(0xff4559dc,20));padding(open,14,20,14,20);open.setOnClickListener(v->pick());main.addView(open,new LinearLayout.LayoutParams(-1,dp(62)));
        gap(main,8);TextView tools=control("PDF Tools   ·   Create & edit   ›",false,()->startActivity(new Intent(this,PdfToolsActivity.class)));
        tools.setBackground(glassTile(false));main.addView(tools,new LinearLayout.LayoutParams(-1,dp(52)));
        gap(main,14);EditText search=new EditText(this);search.setSingleLine(true);search.setTextSize(15);search.setTextColor(ink);search.setHintTextColor(muted);search.setHint("Search recent documents");search.setBackground(outlined(surface,17));padding(search,16,6,16,6);search.setText(query);main.addView(search,new LinearLayout.LayoutParams(-1,dp(54)));
        gap(main,12);
        LinearLayout formatHead=row();padding(formatHead,14,8,14,8);formatHead.setBackground(glassTile(false));formatHead.setMinimumHeight(dp(56));
        formatHead.addView(new FolderGlyph(accent),new LinearLayout.LayoutParams(dp(30),dp(30)));
        TextView formatTitle=text("All File Formats",17,ink,true);padding(formatTitle,12,0,6,0);
        formatHead.addView(formatTitle,new LinearLayout.LayoutParams(0,-2,1));
        TextView arrow=text(formatsExpanded?"⌃":"⌄",23,accent,true);formatHead.addView(arrow);
        main.addView(formatHead,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout formatRows=column();padding(formatRows,8,8,0,0);
        for(FileGroup group:FileGroup.values()){
            formatRows.addView(groupRow(group),new LinearLayout.LayoutParams(-1,-2));gap(formatRows,6);
        }
        formatRows.setVisibility(formatsExpanded?View.VISIBLE:View.GONE);
        formatHead.setContentDescription("All File Formats, "+(formatsExpanded?"expanded":"collapsed"));
        formatHead.setFocusable(true);formatHead.setOnClickListener(v->{
            formatsExpanded=!formatsExpanded;formatRows.setVisibility(formatsExpanded?View.VISIBLE:View.GONE);
            arrow.setText(formatsExpanded?"⌃":"⌄");formatHead.setContentDescription("All File Formats, "+(formatsExpanded?"expanded":"collapsed"));
        });
        main.addView(formatRows);gap(main,12);
        LinearLayout section=row();String sectionName=onlyFavorites?"Favourites":"Recent documents";
        TextView title=text(sectionName,18,ink,true);section.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView star=control(onlyFavorites?"All recent":"Favourites",onlyFavorites,()->{onlyFavorites=!onlyFavorites;showHome();});
        star.setBackground(glassTile(onlyFavorites));section.addView(star);main.addView(section);
        gap(main,8);list=column();main.addView(list,new LinearLayout.LayoutParams(-1,-2));
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){query=s.toString();updateList();}public void afterTextChanged(Editable e){}});
        updateList();
    }
    private void showCategory(FileGroup group,boolean reset){
        reading=false;activeGroup=group;list=null;groupCounts.clear();if(reset)categoryQuery="";
        theme();layout();
        LinearLayout head=row();padding(head,12,12,12,10);
        TextView back=control("‹",false,this::showHome);back.setContentDescription("Back to all documents");head.addView(back);
        LinearLayout headings=column();padding(headings,14,0,8,0);
        headings.addView(text(group.label,23,ink,true));headings.addView(text("Files",13,muted,false));
        head.addView(headings,new LinearLayout.LayoutParams(0,-2,1));
        head.addView(new FolderGlyph(groupColor(group)),new LinearLayout.LayoutParams(dp(34),dp(34)));root.addView(head);
        LinearLayout body=column();padding(body,16,4,16,8);root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        EditText search=new EditText(this);search.setSingleLine(true);search.setTextSize(15);search.setTextColor(ink);search.setHintTextColor(muted);search.setHint("Search "+group.label+" files");search.setText(categoryQuery);search.setBackground(outlined(surface,17));padding(search,16,6,16,6);
        body.addView(search,new LinearLayout.LayoutParams(-1,dp(52)));gap(body,10);
        LinearLayout actions=row();
        TextView folders=control(selectedFolders.isEmpty()?"Choose folder":"Folders",false, this::manageFolders);
        folders.setBackground(glassTile(false));actions.addView(folders,new LinearLayout.LayoutParams(0,dp(48),1));
        TextView open=control("Open file",false,this::pick);open.setBackground(glassTile(false));
        LinearLayout.LayoutParams openParams=new LinearLayout.LayoutParams(0,dp(48),1);openParams.setMargins(dp(8),0,dp(8),0);actions.addView(open,openParams);
        TextView refresh=control("↻",false,this::refreshIndex);refresh.setContentDescription("Refresh selected folders");refresh.setBackground(glassTile(false));actions.addView(refresh,new LinearLayout.LayoutParams(dp(48),dp(48)));body.addView(actions);
        categoryStatus=text("",12,muted,false);padding(categoryStatus,2,10,2,8);body.addView(categoryStatus);
        FrameLayout fileArea=new FrameLayout(this);body.addView(fileArea,new LinearLayout.LayoutParams(-1,0,1));
        categoryList=new ListView(this);categoryList.setDivider(null);categoryList.setDividerHeight(0);categoryList.setClipToPadding(false);categoryList.setItemsCanFocus(true);
        categoryAdapter=new FileListAdapter();categoryList.setAdapter(categoryAdapter);
        fileArea.addView(categoryList,new FrameLayout.LayoutParams(-1,-1));
        categoryEmpty=text("",14,muted,false);categoryEmpty.setGravity(Gravity.CENTER);padding(categoryEmpty,20,18,20,18);fileArea.addView(categoryEmpty,new FrameLayout.LayoutParams(-1,-1));categoryList.setEmptyView(categoryEmpty);
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){categoryQuery=s.toString();updateList();}public void afterTextChanged(Editable e){}});
        updateList();
    }
    private void updateCategoryStatus(){
        if(activeGroup==null||categoryStatus==null||reading)return;
        int count=filesFor(activeGroup).size();
        String status=count+" file"+(count==1?"":"s");
        if(indexing)status+="  ·  Scanning folders…";
        else if(indexLimited)status+="  ·  Scan limit reached";
        if(indexErrors>0&&!indexing)status+="  ·  Some folders unavailable";
        if(selectedFolders.isEmpty())status+="  ·  Opened files only";
        categoryStatus.setText(status);
    }
    private final class FileListAdapter extends BaseAdapter {
        private final List<Item> data=new ArrayList<>();
        void replace(List<Item> files){data.clear();data.addAll(files);notifyDataSetChanged();}
        @Override public int getCount(){return data.size();}
        @Override public Object getItem(int position){return data.get(position);}
        @Override public long getItemId(int position){return position;}
        @Override public View getView(int position,View old,android.view.ViewGroup parent){
            LinearLayout wrap=column();padding(wrap,0,0,0,8);wrap.addView(fileCell(data.get(position),false),new LinearLayout.LayoutParams(-1,-2));return wrap;
        }
    }
    private LinearLayout fileCell(Item i,boolean recent){
        LinearLayout cell=row();padding(cell,12,11,10,11);cell.setBackground(glassTile(false));
        int iconColor=formatColor(i.kind);
        TextView icon=text(i.kind.toUpperCase(Locale.ROOT),11,0xffffffff,true);icon.setGravity(Gravity.CENTER);icon.setBackground(shape(iconColor,13));cell.addView(icon,new LinearLayout.LayoutParams(dp(54),dp(52)));
        LinearLayout names=column();padding(names,12,2,6,2);TextView name=text(i.name,15,ink,true);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);names.addView(name);
        names.addView(text(i.kind.toUpperCase(Locale.ROOT)+(i.kind.equals("pdf")&&i.opened>0?"  ·  Page "+(i.page+1):"  ·  File"),12,muted,false));cell.addView(names,new LinearLayout.LayoutParams(0,-2,1));
        TextView st=control(i.favorite?"★":"☆",i.favorite,()->toggleFavorite(i));st.setContentDescription(i.favorite?"Remove favourite":"Add favourite");cell.addView(st);
        cell.setOnClickListener(v->open(Uri.parse(i.uri)));
        if(recent)cell.setOnLongClickListener(v->{dialog().setTitle(i.name).setItems(new String[]{"Remove from recent files","Open document"},(d,w)->{if(w==0){items.remove(i);saveItems();updateList();updateGroupCounts();}else open(Uri.parse(i.uri));}).show();return true;});
        return cell;
    }
    private void updateList(){
        if(reading)return;
        if(activeGroup!=null){
            if(categoryAdapter==null)return;
            List<Item> selected=new ArrayList<>();
            String q=categoryQuery.toLowerCase(Locale.ROOT);
            for(Item i:filesFor(activeGroup))if(i.name.toLowerCase(Locale.ROOT).contains(q))selected.add(i);
            categoryEmpty.setText(indexing?"Scanning selected folders…":!q.isEmpty()?"No matching files.":selectedFolders.isEmpty()?"No files here yet. Open a file or choose a storage folder.":"No matching files in the selected folders or recent documents.");
            categoryAdapter.replace(selected);updateCategoryStatus();return;
        }
        if(list==null)return;list.removeAllViews();int count=0;
        for(Item i:items){
            if(onlyFavorites?!i.favorite:i.opened<=0)continue;
            if(!i.name.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))continue;
            count++;
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(9);list.addView(fileCell(i,true),p);
        }
        if(count==0){
            LinearLayout empty=column();empty.setGravity(Gravity.CENTER);padding(empty,24,32,24,32);
            TextView glyph=text("DOC",22,accent,true);glyph.setGravity(Gravity.CENTER);glyph.setBackground(shape(accentSoft,22));empty.addView(glyph,new LinearLayout.LayoutParams(dp(70),dp(70)));gap(empty,14);
            empty.addView(text(onlyFavorites?"No favourites yet":query.isEmpty()?"No recent documents":"No matching documents",17,ink,true));
            TextView hint=text(onlyFavorites?"Tap a star beside a file to save it here.":query.isEmpty()?"Open a document or choose a file format.":"Try another search.",13,muted,false);hint.setGravity(Gravity.CENTER);gap(empty,6);empty.addView(hint);list.addView(empty,new LinearLayout.LayoutParams(-1,-2));
        }
    }
    private void pick(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);try{startActivityForResult(i,PICK);}catch(ActivityNotFoundException e){toast("No system file picker found.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri u=data.getData();
        if(request==PICK_TREE){
            try{
                getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if(!selectedFolders.contains(u)){selectedFolders.add(u);saveFolders();}
                if(activeGroup!=null&&!reading)showCategory(activeGroup,false);
                refreshIndex();
            }catch(Exception e){toast("This folder could not grant persistent read access. Try another folder.");}
        }else if(request==PICK){
            try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
            open(u);
        }
    }
    private String name(Uri u){
        if("content".equals(u.getScheme()))try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)return c.getString(0);}catch(Exception ignored){}
        String n=u.getLastPathSegment();return n==null?"Document":n.substring(n.lastIndexOf('/')+1);
    }
    private void open(Uri u){
        if(!"content".equals(u.getScheme())&&!"file".equals(u.getScheme())){toast("Choose a local document.");return;}
        String n=name(u),mime=null;try{mime=getContentResolver().getType(u);}catch(Exception ignored){}
        String f=ReaderCore.format(n,mime);if(f.isEmpty()){toast("Choose PDF, DOC, DOCX, PPT, PPTX, XLSX, SDOC, SDOCX or TXT.");return;}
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
        if(currentFormat.equals("pdf")){
            head.addView(searchIcon(false,"Search in PDF",this::togglePdfSearch),new LinearLayout.LayoutParams(dp(48),dp(48)));
        }
        head.addView(control("⋯",false,this::readerMenu));root.addView(head);
        if(currentFormat.equals("pdf"))buildPdfSearchPanel();
        content=new FrameLayout(this);content.setBackgroundColor(surface2);root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        busy=new ProgressBar(this);FrameLayout.LayoutParams bp=new FrameLayout.LayoutParams(dp(40),dp(40),Gravity.CENTER);content.addView(busy,bp);
        if(currentFormat.equals("pdf")){
            LinearLayout bottom=column();bottom.setBackgroundColor(surface2);padding(bottom,10,4,10,8);
            toolbar=new ReaderToolbar(this,dark,ink,muted,accent,this::selectPage,this::jump,
                ()->{if(pdf!=null)pdf.zoomBy(.8f);},()->{if(pdf!=null)pdf.zoomBy(1.25f);},
                ()->{if(pdf!=null)pdf.fit();},
                ()->{zoomLock=!zoomLock;if(pdf!=null)pdf.lock(zoomLock);toolbar.setModes(zoomLock,pdfNight);},
                ()->{pdfNight=!pdfNight;prefs.edit().putBoolean("pdfNight",pdfNight).apply();if(pdf!=null)pdf.night(pdfNight);toolbar.setModes(zoomLock,pdfNight);});
            toolbar.setModes(zoomLock,pdfNight);
            bottom.addView(toolbar,new LinearLayout.LayoutParams(-1,-2));root.addView(bottom);
        }else{
            LinearLayout bottom=row();padding(bottom,10,7,10,9);bottom.addView(searchIcon(false,"Search in document",this::findInText),new LinearLayout.LayoutParams(dp(48),dp(48)));addControl(bottom,control("A−",false,()->font(-10)));addControl(bottom,control("A+",false,()->font(10)));root.addView(bottom);
        }
    }
    private void renderPage(){
        if(currentFile==null||total<1)return;final int token=++generation, index=page, count=total;final File file=currentFile;
        toolbar.setPage(page,total);busy.setVisibility(View.VISIBLE);
        worker.execute(()->{
            Bitmap bm=null;
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);PdfRenderer renderer=new PdfRenderer(fd);PdfRenderer.Page p=renderer.openPage(index)){
                float scale=BitmapBudget.scale(p.getWidth(),p.getHeight(),4f,3200);int w=Math.max(1,Math.round(p.getWidth()*scale)),h=Math.max(1,Math.round(p.getHeight()*scale));
                bm=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);bm.eraseColor(Color.WHITE);p.render(bm,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                Bitmap result=bm;
                runOnUiThread(()->{if(stale(token)){result.recycle();return;}if(pdf==null){pdf=new PdfCanvas(this,this::go);pdf.background(surface2);content.addView(pdf,0,new FrameLayout.LayoutParams(-1,-1));}pdf.page(result);shownPdfPage=index;updatePdfHighlights();pdf.night(pdfNight);pdf.lock(zoomLock);busy.setVisibility(View.GONE);Item i=findItem(currentUri);if(i!=null){i.page=index;saveItems();}});
            }catch(Exception|OutOfMemoryError e){if(bm!=null&&!bm.isRecycled())bm.recycle();String message=e.getMessage();runOnUiThread(()->{if(!stale(token))error(message==null?"Cannot render PDF.":message);});}
        });
    }
    private void selectPage(int index){
        if(total>0&&index>=0&&index<total){
            if(index!=page){page=index;renderPage();}
            else if(toolbar!=null){toolbar.setPage(page,total);updatePdfHighlights();}
        }
    }
    private void go(int delta){selectPage(page+delta);}
    private void jump(){if(total==0)return;EditText e=new EditText(this);e.setTextColor(ink);e.setHintTextColor(muted);e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);e.setText(String.valueOf(page+1));e.selectAll();dialog().setTitle("Go to page (1–"+total+")").setView(e).setNegativeButton("Cancel",null).setPositiveButton("Go",(d,w)->{try{int n=Integer.parseInt(e.getText().toString());if(n>=1&&n<=total){selectPage(n-1);}else toast("Page out of range.");}catch(Exception ex){toast("Enter a valid page.");}}).show();}
    private String documentHtml(){
        String fg=dark?"#ecedf7":"#192033",paper=dark?"#1b1e29":"#ffffff",sub=dark?"#aab8ff":"#4559dc";
        return "<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; style-src 'unsafe-inline'; img-src data:;\"><style>body{background:"+paper+";color:"+fg+";font:17px/1.7 sans-serif;padding:20px;overflow-wrap:anywhere;margin:0}p{margin:0 0 15px;white-space:pre-wrap}h2{font-size:21px;line-height:1.3;margin:24px 0 12px}.notice{background:"+(dark?"#30354a":"#edf0ff")+";border-radius:12px;padding:13px;color:"+sub+";white-space:normal;font-size:13px}img{max-width:100%;height:auto;border-radius:8px}figure{margin:16px 0}figcaption{font-size:12px;color:"+sub+"}table{border-collapse:collapse;width:100%;margin:14px 0}td{border:1px solid #9299ae;padding:7px;vertical-align:top}td p{margin:0 0 5px}.sheet{margin:0 0 22px}.sheet h2{font-size:17px;color:"+sub+";margin:0 0 9px}.sheet-scroll{width:100%;overflow-x:auto;border:1px solid #9299ae77;border-radius:12px}.worksheet{width:max-content;min-width:100%;border-collapse:collapse;font-size:14px;table-layout:auto}.worksheet th,.worksheet td{border:1px solid #9299ae55;padding:7px 10px;min-width:72px;max-width:340px;vertical-align:top;white-space:pre-wrap;overflow-wrap:anywhere}.worksheet th{color:"+sub+";background:"+(dark?"#30354a":"#e9edfc")+";font-weight:600;text-align:center;min-width:36px}.worksheet .rownum{min-width:26px;width:26px;font-variant-numeric:tabular-nums}.worksheet td.numeric{text-align:right;font-variant-numeric:tabular-nums}.sheet-note{font-size:12px;color:"+sub+";margin-top:9px}.slide{border:1px solid #9299ae55;border-radius:16px;padding:16px;margin:0 0 20px}.slide h2{font-size:13px;color:"+sub+";margin:0 0 12px;border-bottom:1px solid #9299ae55;padding-bottom:8px}.slide p{margin:0 0 9px}.slide img{display:block;margin:10px auto;max-height:70vh;object-fit:contain}</style></head><body>"+htmlBody+"</body></html>";
    }
    private void presentText(){
        busy.setVisibility(View.GONE);web=new WebView(this);web.setBackgroundColor(surface);
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(false);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setBlockNetworkLoads(true);s.setBuiltInZoomControls(true);s.setDisplayZoomControls(false);s.setTextZoom(prefs.getInt("textZoom",100));
        web.setWebViewClient(new WebViewClient(){@Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){return true;}});
        content.addView(web,0,new FrameLayout.LayoutParams(-1,-1));web.loadDataWithBaseURL(null,documentHtml(),"text/html","UTF-8",null);
    }
    private void font(int d){if(web==null)return;int size=Math.max(70,Math.min(200,web.getSettings().getTextZoom()+d));web.getSettings().setTextZoom(size);prefs.edit().putInt("textZoom",size).apply();}
    private void findInText(){if(web==null)return;EditText e=new EditText(this);e.setTextColor(ink);e.setHintTextColor(muted);e.setSingleLine();e.setHint("Text to find");dialog().setTitle("Find in document").setView(e).setNegativeButton("Cancel",null).setPositiveButton("Find",(d,w)->{String q=e.getText().toString();if(q.isEmpty())return;web.setFindListener((active,count,done)->{if(done)toast(count+" matches");});web.findAllAsync(q);dialog().setTitle("Find: "+q).setItems(new String[]{"Next match","Previous match","Clear search"},(x,i)->{if(web==null)return;if(i==2)web.clearMatches();else web.findNext(i==0);}).setPositiveButton("Close",null).show();}).show();}
    private void buildPdfSearchPanel(){
        pdfSearchPanel=column();padding(pdfSearchPanel,10,4,10,8);pdfSearchPanel.setBackground(glassTile(false));
        LinearLayout inputRow=row();
        pdfSearchInput=new EditText(this);pdfSearchInput.setSingleLine(true);pdfSearchInput.setTextColor(ink);pdfSearchInput.setHintTextColor(muted);pdfSearchInput.setHint("Search name, number…");pdfSearchInput.setTextSize(15);
        pdfSearchInput.setBackground(outlined(surface,14));padding(pdfSearchInput,12,4,12,4);
        pdfSearchInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        pdfSearchInput.setOnEditorActionListener((v,action,event)->{if(action==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH||(event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_DOWN)){startPdfSearch();return true;}return false;});
        inputRow.addView(pdfSearchInput,new LinearLayout.LayoutParams(0,dp(48),1));
        LinearLayout.LayoutParams searchParams=new LinearLayout.LayoutParams(dp(48),dp(48));searchParams.setMargins(dp(5),0,dp(2),0);inputRow.addView(searchIcon(true,"Search",this::startPdfSearch),searchParams);
        addControl(inputRow,control("×",false,this::closePdfSearch));pdfSearchPanel.addView(inputRow);
        LinearLayout results=row();pdfSearchStatus=text("Search the entire PDF",12,muted,false);padding(pdfSearchStatus,4,0,4,0);results.addView(pdfSearchStatus,new LinearLayout.LayoutParams(0,-2,1));
        pdfSearchPrev=control("‹",false,()->stepPdfHit(-1));pdfSearchPrev.setContentDescription("Previous search result");results.addView(pdfSearchPrev,new LinearLayout.LayoutParams(dp(48),dp(48)));
        pdfSearchNext=control("›",false,()->stepPdfHit(1));pdfSearchNext.setContentDescription("Next search result");results.addView(pdfSearchNext,new LinearLayout.LayoutParams(dp(48),dp(48)));
        pdfSearchPanel.addView(results);pdfSearchPanel.setVisibility(View.GONE);root.addView(pdfSearchPanel);
        pdfSearchInput.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                searchGeneration++;pdfHits=Collections.emptyList();activeHit=-1;pdfSearchLimited=false;updatePdfHighlights();
                if(pdfSearchStatus!=null)pdfSearchStatus.setText(s.toString().trim().isEmpty()?"Search the entire PDF":"Tap search or press Search");
            }
            public void afterTextChanged(Editable e){}
        });
    }
    private void togglePdfSearch(){
        if(pdfSearchPanel==null)return;
        if(pdfSearchPanel.getVisibility()==View.VISIBLE){closePdfSearch();return;}
        pdfSearchPanel.setVisibility(View.VISIBLE);pdfSearchInput.requestFocus();
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(pdfSearchInput,InputMethodManager.SHOW_IMPLICIT);
    }
    private void closePdfSearch(){
        searchGeneration++;pdfHits=Collections.emptyList();activeHit=-1;pdfSearchLimited=false;
        if(pdfSearchPanel!=null){pdfSearchPanel.setVisibility(View.GONE);((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(pdfSearchInput.getWindowToken(),0);pdfSearchInput.setText("");pdfSearchStatus.setText("Search the entire PDF");}
        updatePdfHighlights();
    }
    private void startPdfSearch(){
        if(currentFile==null||total==0){toast("Wait for the PDF to open.");return;}
        String query=pdfSearchInput.getText().toString().trim();if(query.isEmpty()){toast("Enter a keyword.");return;}
        if(query.length()>256){toast("Use a shorter keyword.");return;}
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(pdfSearchInput.getWindowToken(),0);
        final int token=++searchGeneration;final File file=currentFile;
        pdfHits=Collections.emptyList();activeHit=-1;updatePdfHighlights();pdfSearchStatus.setText("Searching PDF…");
        worker.execute(()->{
            try{
                PdfSearch.Results found=PdfSearch.find(file,query,()->token!=searchGeneration||Thread.currentThread().isInterrupted());
                runOnUiThread(()->{
                    if(token!=searchGeneration||currentFile!=file||!reading||disposed)return;
                    pdfHits=found.hits;pdfSearchLimited=found.limited;
                    if(pdfHits.isEmpty()){pdfSearchStatus.setText("No text matches · scanned PDFs need OCR");return;}
                    activeHit=0;for(int i=0;i<pdfHits.size();i++)if(pdfHits.get(i).page>=page){activeHit=i;break;}
                    showPdfHit();
                });
            }catch(Exception|OutOfMemoryError e){runOnUiThread(()->{if(token==searchGeneration&&currentFile==file&&reading&&!disposed)pdfSearchStatus.setText("Search unavailable for this PDF");});}
        });
    }
    private void stepPdfHit(int change){
        if(pdfHits.isEmpty())return;
        activeHit=(activeHit+change+pdfHits.size())%pdfHits.size();showPdfHit();
    }
    private void showPdfHit(){
        if(activeHit<0||activeHit>=pdfHits.size())return;
        PdfSearch.Hit hit=pdfHits.get(activeHit);
        pdfSearchStatus.setText((activeHit+1)+" / "+pdfHits.size()+(pdfSearchLimited?"+":"")+"  ·  Page "+(hit.page+1));
        selectPage(hit.page);
    }
    private void updatePdfHighlights(){
        if(pdf==null)return;
        List<PdfSearch.Hit> onPage=new ArrayList<>();
        for(PdfSearch.Hit hit:pdfHits)if(hit.page==shownPdfPage)onPage.add(hit);
        pdf.highlights(onPage,activeHit>=0&&activeHit<pdfHits.size()?pdfHits.get(activeHit):null);
    }
    private void readerMenu(){
        Item i=findItem(currentUri);String favorite=i!=null&&i.favorite?"Remove favourite":"Add favourite";
        dialog().setTitle("Document tools").setItems(new String[]{favorite,"Open another document","Return to library"},(d,k)->{if(k==0){if(i!=null){i.favorite=!i.favorite;saveItems();toast(i.favorite?"Added to favourites":"Removed from favourites");}}else if(k==1)pick();else returnHome();}).show();
    }
    private void error(String reason){if(busy!=null)busy.setVisibility(View.GONE);dialog().setTitle("Could not open document").setMessage(reason).setPositiveButton("Back to library",(d,w)->returnHome()).setCancelable(false).show();}
    private AlertDialog.Builder dialog(){return new AlertDialog.Builder(this,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert);}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private void abandon(){
        generation++;searchGeneration++;pdfHits=Collections.emptyList();activeHit=-1;shownPdfPage=-1;pdfSearchPanel=null;toolbar=null;if(pdf!=null){pdf.close();pdf=null;}if(web!=null){web.destroy();web=null;}
        File old=currentFile;currentFile=null;if(old!=null)worker.execute(old::delete);
    }
    private void returnHome(){abandon();currentUri=null;if(activeGroup!=null)showCategory(activeGroup,false);else showHome();}
    @Override public void onBackPressed(){if(reading)returnHome();else if(activeGroup!=null)showHome();else super.onBackPressed();}
    @Override protected void onDestroy(){disposed=true;abandon();worker.shutdown();indexWorker.shutdownNow();super.onDestroy();}
}

