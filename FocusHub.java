package studio.leaf.reader;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;

/** The preference holds stable identifiers only. Hiding a site never deletes its data. */
final class FocusHub {
    static final String ORDER="hubOrder1", HIDDEN="hubHidden1";
    static final String[] IDS={"zh","xhs","bili","x","dy"};
    static final String[] TITLES={"知乎","小红书","哔哩哔哩","X","抖音"};
    static final String[] DEST={"我的收藏夹","收藏笔记","稍后再看","喜欢与书签","收藏夹"};
    private static final int[] COLORS={0xff1266bd,0xffce2742,0xff187b9c,0xff383838,0xff33363a};
    private static final int[] NIGHT={0xff7db9ff,0xffff8e9d,0xff73ccea,0xffeeeeee,0xffeeeeee};

    static ArrayList<Integer> order(String value) {
        LinkedHashSet<Integer> result=new LinkedHashSet<>();
        for(String id:value.split(",")){
            int idx=Arrays.asList(IDS).indexOf(id);
            if(idx>=0)result.add(idx);
        }
        for(int i=0;i<IDS.length;i++)result.add(i);
        return new ArrayList<>(result);
    }

    static HashSet<String> hidden(Main a) {
        return new HashSet<>(a.prefs.getStringSet(HIDDEN,Collections.emptySet()));
    }
    static void edit(Main a) {
        ArrayList<Integer> order=order(a.field(ORDER,""));
        Set<String> hidden=hidden(a);
        ScrollView sc=new ScrollView(a);
        LinearLayout rows=a.stack(false);
        sc.addView(rows,Main.MATCH,Main.WRAP);
        class Editor {
            void draw(){
                rows.removeAllViews();
                for(int index=0;index<order.size();index++){
                    int i=order.get(index), pos=index;
                    LinearLayout row=a.stack(true);
                    row.setPadding(a.dp(12),0,a.dp(6),0);
                    CheckBox box=new CheckBox(a);
                    box.setText(TITLES[i]);box.setTextColor(a.INK);box.setTextSize(16);
                    box.setMinHeight(a.dp(52));box.setChecked(!hidden.contains(IDS[i]));
                    box.setOnCheckedChangeListener((b,checked)->{
                        if(checked)hidden.remove(IDS[i]);else hidden.add(IDS[i]);
                    });
                    a.stretch(row,box);
                    for(int delta:new int[]{-1,1}){
                        int dst=pos+delta;
                        ImageView move=a.button("down",(delta<0?"上移":"下移")+TITLES[i],()->{
                            Collections.swap(order,pos,dst);draw();
                            ((LinearLayout)rows.getChildAt(dst)).getChildAt(0).requestFocus();
                        });
                        if(delta<0)move.setRotation(180);
                        if(dst<0||dst>=order.size())move.setVisibility(View.INVISIBLE);
                        row.addView(move,a.dp(48),a.dp(48));
                    }
                    rows.addView(row,Main.MATCH,Main.WRAP);
                }
                TextView tip=a.label("取消勾选只隐藏入口，保留登录和收藏。",13,a.MUTED,false);
                a.pad(tip,20,12);rows.addView(tip);
            }
        }
        Editor editor=new Editor();editor.draw();
        AlertDialog dlg=a.dialogBuilder().setTitle("管理收藏入口").setView(sc)
            .setPositiveButton("完成",(d,k)->{
                ArrayList<String> ids=new ArrayList<>();
                for(int i:order)ids.add(IDS[i]);
                a.prefs.edit().putString(ORDER,String.join(",",ids)).putStringSet(HIDDEN,hidden).apply();
                a.hubScroll=0;a.home();
            }).setNegativeButton("取消",null).setNeutralButton("恢复默认",null).create();
        dlg.show();
        dlg.getButton(-3).setOnClickListener(v->{order.clear();order.addAll(order(""));hidden.clear();editor.draw();});
    }
    static ScrollView build(Main a){
        ScrollView sc=new ScrollView(a);
        sc.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        LinearLayout col=a.stack(false);
        col.setPadding(0,0,0,a.dp(24));sc.addView(col,Main.MATCH,Main.WRAP);
        Runnable[] actions={a::openZhFocus,a::openXhsFocus,a::openBiliFocus,a::openXFocus,a::openDyFocus};
        Set<String> hidden=hidden(a);
        int count=0;
        for(int i:order(a.field(ORDER,""))){
            if(hidden.contains(IDS[i]))continue;
            if(count++==0)heading(a,col,"在线收藏");
            row(a,col,TITLES[i],DEST[i],(a.dark?NIGHT:COLORS)[i],actions[i]);
        }
        if(count==0)row(a,col,"选择在线平台","管理入口",a.INK,()->edit(a));
        heading(a,col,"本地与导入");
        row(a,col,"星标文章","离线阅读",a.INK,()->a.choose(3));
        a.hubSync=row(a,col,"知乎收藏导入",syncText(a),a.INK,a::zhMenu);
        int n=a.links().size();
        a.hubQueue=row(a,col,"待读链接",n==0?"添加链接":n+" 条",a.INK,()->{
            if(a.links().isEmpty())a.input("");else a.pending();
        });
        row(a,col,"网站与登录","",a.INK,a::settings);
        return sc;
    }
    static String syncText(Main a){
        if(a.sync!=null)return a.stateLabel.isEmpty()?"正在导入":a.stateLabel;
        return a.flag("zhAuto","")?"自动导入已开启":"导入到文章";
    }
    private static void heading(Main a,LinearLayout col,String name){
        TextView label=a.label(name,13,a.MUTED,false);
        label.setPadding(a.dp(20),a.dp(22),a.dp(16),a.dp(5));
        if(android.os.Build.VERSION.SDK_INT>=28)label.setAccessibilityHeading(true);
        col.addView(label);
    }
    private static TextView row(Main a,LinearLayout col,String title,String detail,int ink,Runnable click){
        LinearLayout row=a.stack(true);row.setMinimumHeight(a.dp(58));
        row.setPadding(a.dp(20),a.dp(10),a.dp(16),a.dp(10));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(a.dark?0x24ffffff:0x14000000),null,a.shape(Color.WHITE,0)));
        row.setOnClickListener(v->click.run());row.setFocusable(true);
        TextView name=a.label(title,17,ink,true);row.addView(name);
        TextView sub=a.label(detail,14,a.MUTED,false);
        sub.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);sub.setPadding(a.dp(8),0,a.dp(6),0);
        sub.setMaxLines(2);sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        a.stretch(row,sub);
        ImageView arrow=a.icon("down",null,16,a.GRAY,null);arrow.setRotation(-90);
        row.addView(arrow);
        col.addView(row,Main.MATCH,Main.WRAP);
        LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(Main.MATCH,1);
        line.setMargins(a.dp(20),0,a.dp(20),0);col.addView(a.rule(),line);
        return sub;
    }
}
