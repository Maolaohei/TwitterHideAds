package me.yg.xadslim;

import android.app.Activity;
import android.content.ContentValues;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** X Pro 设置：Brainfuck + render-boundary 引擎，只保留用户规则与媒体开关。 */
public class ConfigActivity extends Activity {

    static final String TARGET = "com.twitter.android";

    CheckBox cAccount, cPost, cReply, cLongPress;
    EditText eAccounts, ePost, eReply;
    TextView tvStatus, tvStat, tvSrc;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sc = new ScrollView(this);
        sc.setBackgroundColor(0xFFF5F6F7);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(24));
        sc.addView(root);

        tvSrc = new TextView(this);
        tvSrc.setTextSize(12);
        tvSrc.setTextColor(0xFF8A8F98);
        tvSrc.setPadding(0, dp(4), 0, dp(10));
        root.addView(tvSrc);

        LinearLayout st = card(root);
        head(st, "运行状态");
        tvStatus = line(st, "引擎：Brainfuck AOT + render-boundary");
        tvStat = line(st, "本进程统计：—");

        LinearLayout c1 = card(root);
        head(c1, "屏蔽范围");
        cAccount = check(c1, "屏蔽指定账户（整条不显示）", true);
        cPost = check(c1, "屏蔽正文关键词", true);
        cReply = check(c1, "屏蔽回复里的关键词", false);
        hint(c1, "推广/广告由 Brainfuck 策略核心始终过滤；以上规则只作用于普通帖子。");

        LinearLayout c2 = card(root);
        head(c2, "账户黑名单");
        hint(c2, "一行一个，@ 可省略；例：BlackMelooo");
        eAccounts = area(c2, 3);
        head(c2, "正文关键词");
        hint(c2, "空格或逗号分隔；命中正文/昵称/账号名即隐藏");
        ePost = area(c2, 3);
        head(c2, "回复关键词");
        hint(c2, "只作用于回复推文");
        eReply = area(c2, 2);

        LinearLayout c3 = card(root);
        head(c3, "下载与触发");
        cLongPress = check(c3, "长按媒体弹出「X Pro 保存」菜单", true);
        hint(c3, "保存要求重开 X 后生效。");

        LinearLayout c4 = card(root);
        head(c4, "高级");
        hint(c4, "旧版「追加推广前缀 / 追加屏蔽类名」输入框已移除；广告判定由 Brainfuck + render-boundary 固定策略完成。");

        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(0, dp(18), 0, dp(8));
        Button save = btn("保存并生效", 0xFF1D9BF0, Color.WHITE);
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { saveNow(); }
        });
        bar.addView(save, new LinearLayout.LayoutParams(0, dp(48), 1f));
        root.addView(bar);

        LinearLayout bar2 = new LinearLayout(this);
        Button reload = btn("刷新状态", 0xFFFFFFFF, 0xFF1D9BF0);
        reload.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshStatus(); }
        });
        bar2.addView(reload, new LinearLayout.LayoutParams(0, dp(44), 1f));
        Button reset = btn("恢复默认", 0xFFFFFFFF, 0xFF536471);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { resetDefaults(); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.leftMargin = dp(8);
        bar2.addView(reset, lp);
        root.addView(bar2);

        TextView foot = new TextView(this);
        foot.setText("保存会同步到 X；账户/关键词规则即时刷新，长按媒体开关需重开 X。\n"
                + "引擎：Brainfuck AOT 策略 + Compose render-boundary，失败时保留原条目。");
        foot.setTextSize(11);
        foot.setTextColor(0xFF9AA0A6);
        foot.setPadding(0, dp(12), 0, 0);
        root.addView(foot);

        setContentView(sc);
        loadPrefs();
        refreshStatus();
    }

    void refreshStatus() {
        try {
            android.database.Cursor c = getContentResolver().query(CfgProvider.URI, null, null, null, null);
            String stat = "";
            if (c != null) {
                while (c.moveToNext()) {
                    if ("stat".equals(c.getString(0))) stat = c.getString(1);
                }
                c.close();
            }
            tvStat.setText(stat == null || stat.length() == 0
                    ? "本进程统计：暂无（打开 X 滚动一次）"
                    : "X 进程统计：" + stat);
        } catch (Throwable t) {
            tvStat.setText("本进程统计：读取失败");
        }
        tvStatus.setText("引擎：Brainfuck AOT + render-boundary");
    }

    void loadPrefs() {
        SharedPreferences p = getSharedPreferences(CfgProvider.PREF, MODE_PRIVATE);
        String raw = p.getString("cfg", null);
        if (raw == null) raw = CfgProvider.dump(this);
        tvSrc.setText("v" + versionName() + "　配置 " + raw.length() + " 字节");
        for (String ln : raw.split("\n")) {
            int i = ln.indexOf('=');
            if (i < 0) continue;
            String k = ln.substring(0, i).trim();
            String v = ln.substring(i + 1).trim();
            if ("account".equals(k)) cAccount.setChecked(!"0".equals(v));
            else if ("post_block".equals(k) || "post".equals(k)) cPost.setChecked(!"0".equals(v));
            else if ("reply_block".equals(k) || "reply".equals(k)) cReply.setChecked(!"0".equals(v));
            else if ("longpress".equals(k)) cLongPress.setChecked(!"0".equals(v));
            else if ("accounts".equals(k)) eAccounts.setText(v.replace(',', '\n'));
            else if ("post_kw".equals(k)) ePost.setText(v.replace(',', ' '));
            else if ("reply_kw".equals(k)) eReply.setText(v.replace(',', ' '));
        }
    }

    String collect() {
        StringBuilder sb = new StringBuilder();
        sb.append("account=").append(cAccount.isChecked() ? 1 : 0).append('\n');
        sb.append("post_block=").append(cPost.isChecked() ? 1 : 0).append('\n');
        sb.append("reply_block=").append(cReply.isChecked() ? 1 : 0).append('\n');
        sb.append("longpress=").append(cLongPress.isChecked() ? 1 : 0).append('\n');
        sb.append("accounts=").append(join(eAccounts.getText().toString())).append('\n');
        sb.append("post_kw=").append(join(ePost.getText().toString())).append('\n');
        sb.append("reply_kw=").append(join(eReply.getText().toString())).append('\n');
        return sb.toString();
    }

    static String join(String s) {
        StringBuilder b = new StringBuilder();
        for (String x : CfgProvider.tokens(s)) {
            if (x.length() == 0) continue;
            if (b.length() > 0) b.append(',');
            b.append(x.startsWith("@") ? x.substring(1) : x);
        }
        return b.toString();
    }

    void saveNow() {
        final String raw = collect();
        CfgProvider.save(this, raw);
        try {
            ContentValues v = new ContentValues();
            v.put("cfg", raw);
            getContentResolver().update(CfgProvider.URI, v, null, null);
        } catch (Throwable ignored) { }
        toast("已保存；账户/关键词即时生效，长按媒体开关需重开 X");
        tvSrc.setText("v" + versionName() + "　已保存 " + raw.length() + " 字节");
    }

    void resetDefaults() {
        eAccounts.setText("");
        ePost.setText("");
        eReply.setText("");
        cAccount.setChecked(true);
        cPost.setChecked(true);
        cReply.setChecked(false);
        cLongPress.setChecked(true);
        toast("已恢复默认，记得保存");
    }

    String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Throwable t) { return "?"; }
    }

    int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    LinearLayout card(LinearLayout root) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(12), dp(14), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(14));
        c.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        root.addView(c, lp);
        return c;
    }

    void head(LinearLayout parent, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(15);
        t.setTextColor(0xFF111111);
        t.setPadding(0, dp(4), 0, dp(6));
        parent.addView(t);
    }

    TextView line(LinearLayout parent, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(0xFF536471);
        t.setPadding(0, dp(2), 0, dp(2));
        parent.addView(t);
        return t;
    }

    void hint(LinearLayout parent, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11);
        t.setTextColor(0xFF9AA0A6);
        t.setPadding(0, 0, 0, dp(4));
        parent.addView(t);
    }

    CheckBox check(LinearLayout parent, String text, boolean def) {
        CheckBox c = new CheckBox(this);
        c.setText(text);
        c.setTextSize(14);
        c.setTextColor(0xFF111111);
        c.setChecked(def);
        c.setPadding(0, dp(2), 0, dp(2));
        parent.addView(c);
        return c;
    }

    EditText area(LinearLayout parent, int lines) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setMinLines(lines);
        e.setMaxLines(lines + 2);
        e.setTextSize(13);
        e.setGravity(Gravity.TOP | Gravity.START);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFF2F4F5);
        bg.setCornerRadius(dp(8));
        e.setBackground(bg);
        e.setPadding(dp(10), dp(8), dp(10), dp(8));
        parent.addView(e, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return e;
    }

    Button btn(String text, int bgColor, int fgColor) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(14);
        b.setTextColor(fgColor);
        b.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(10));
        bg.setStroke(dp(1), bgColor == Color.WHITE ? 0xFFD5D9DD : bgColor);
        b.setBackground(bg);
        return b;
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
