package org.telegram.ui;

import org.telegram.messenger.FileLog;
import android.animation.ValueAnimator;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.Transition;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.SvgHelper;
import org.telegram.messenger.Utilities;
import org.telegram.utils.proxy.WebProxyTransport;
import org.telegram.utils.proxy.ProxySettings;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.SimpleActionBarDoneButton;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.RadioCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.QRCodeBottomSheet;
import org.telegram.ui.Components.SectionsScrollView;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import android.widget.Toast;
import android.graphics.drawable.GradientDrawable;
import org.telegram.messenger.UserConfig;

// Sgram: صفحه‌ی تنظیم سرور (IP، سرورهای قبلی، وضعیت اتصال)
public class ServerSettingsActivity extends BaseFragment {

    public static final String DEFAULT_IP = "192.168.1.4";
    public static final int DEFAULT_PORT = 10443;
    private static final String K_IP = "sg_server_ip";
    private static final String K_PORT = "sg_server_port";
    private static final String K_LIST = "sg_server_list";

    private EditTextBoldCursor ipField;
    private EditTextBoldCursor portField;
    private TextView statusView;
    private LinearLayout listContainer;
    private boolean ticking;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!ticking) {
                return;
            }
            updateStatus();
            AndroidUtilities.runOnUIThread(this, 1000);
        }
    };

    // ---------- ذخیره‌سازی ----------
    private static SharedPreferences prefs() {
        return MessagesController.getGlobalMainSettings();
    }

    public static String currentIp() {
        return prefs().getString(K_IP, DEFAULT_IP);
    }

    public static int currentPort() {
        return prefs().getInt(K_PORT, DEFAULT_PORT);
    }

    public static String currentLabel() {
        return currentIp() + ":" + currentPort();
    }

    private static JSONArray readList() {
        try {
            return new JSONArray(prefs().getString(K_LIST, "[]"));
        } catch (Throwable t) {
            return new JSONArray();
        }
    }

    private static String listWith(String ip, int port) {
        try {
            JSONArray old = readList();
            JSONArray out = new JSONArray();
            JSONObject first = new JSONObject();
            first.put("ip", ip);
            first.put("port", port);
            first.put("t", System.currentTimeMillis());
            out.put(first);
            for (int i = 0; i < old.length() && out.length() < 20; i++) {
                JSONObject o = old.getJSONObject(i);
                if (o.optString("ip").equals(ip) && o.optInt("port") == port) {
                    continue;
                }
                out.put(o);
            }
            return out.toString();
        } catch (Throwable t) {
            return "[]";
        }
    }

    private static boolean validIp(String s) {
        if (s == null || !s.matches("^\\d{1,3}(\\.\\d{1,3}){3}$")) {
            return false;
        }
        for (String p : s.split("\\.")) {
            if (Integer.parseInt(p) > 255) {
                return false;
            }
        }
        return true;
    }

    // ---------- اعمال آدرس روی دیتاسنترهای ۱ تا ۵ (همه‌ی اکانت‌ها) ----------
    private void doConnect(String ip, int port) {
        ip = ip.trim();
        if (!validIp(ip)) {
            toast("IP is not valid (example: 192.168.1.4)");
            return;
        }
        if (port < 1 || port > 65535) {
            toast("Port must be 1-65535");
            return;
        }
        SharedPreferences.Editor ed = prefs().edit();
        ed.putString(K_IP, ip);
        ed.putInt(K_PORT, port);
        ed.putString(K_LIST, listWith(ip, port));
        ed.commit();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            ConnectionsManager cm = ConnectionsManager.getInstance(a);
            for (int dc = 1; dc <= 5; dc++) {
                cm.applyDatacenterAddress(dc, ip, port);
            }
            cm.checkConnection();
        }
        if (ipField != null) {
            ipField.setText(ip);
            portField.setText(String.valueOf(port));
        }
        rebuildList();
        updateStatus();
    }

    private void toast(String s) {
        if (getParentActivity() != null) {
            Toast.makeText(getParentActivity(), s, Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- UI ----------
    private int dp(float v) {
        return AndroidUtilities.dp(v);
    }

    private TextView header(Context c, String t) {
        TextView v = new TextView(c);
        v.setText(t);
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader));
        v.setPadding(dp(21), dp(16), dp(21), dp(6));
        return v;
    }

    private EditTextBoldCursor field(Context c, String hint, int inputType) {
        EditTextBoldCursor e = new EditTextBoldCursor(c);
        e.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        e.setHint(hint);
        e.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        e.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        e.setCursorSize(dp(20));
        e.setCursorWidth(1.5f);
        e.setSingleLine(true);
        e.setInputType(inputType);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(8));
        g.setStroke(dp(1), Theme.getColor(Theme.key_windowBackgroundWhiteInputField));
        e.setBackground(g);
        return e;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        simpleActionBar.setTitle("Server");
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        if (parentLayout != null && parentLayout.isLayersLayout()) {
            simpleActionBar.setOccupyStatusBar(false);
        }
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout frame = new FrameLayout(context);
        fragmentView = frame;

        SectionsScrollView.SectionsLinearLayout content = new SectionsScrollView.SectionsLinearLayout(context);
        SectionsScrollView scroll = new SectionsScrollView(context, content, (Theme.ResourcesProvider) null);
        scroll.setDrawBackground(true);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        AndroidUtilities.setScrollViewEdgeEffectColor(scroll, Theme.getColor(Theme.key_actionBarDefault));
        frame.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // --- بخش اتصال ---
        content.addView(header(context, "Connect to server"), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(4), dp(16), dp(12));
        content.addView(box, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        ipField = field(context, "Server IP (e.g. 192.168.1.4)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_URI);
        ipField.setText(currentIp());
        box.addView(ipField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        portField = field(context, "Port", InputType.TYPE_CLASS_NUMBER);
        portField.setText(String.valueOf(currentPort()));
        box.addView(portField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 12));

        TextView btn = new TextView(context);
        btn.setText("Connect");
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setTextColor(Theme.getColor(Theme.key_featuredStickers_buttonText));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        bg.setColor(Theme.getColor(Theme.key_featuredStickers_addButton));
        btn.setBackground(bg);
        btn.setOnClickListener(v -> doConnect(ipField.getText().toString(), Utilities.parseInt(portField.getText().toString())));
        box.addView(btn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46));

        statusView = new TextView(context);
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        statusView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        statusView.setPadding(dp(2), dp(12), dp(2), 0);
        box.addView(statusView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        content.addView(new ShadowSectionCell(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        // --- بخش سرورهای قبلی ---
        content.addView(header(context, "Previous servers"), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        listContainer = new LinearLayout(context);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(listContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        content.addView(new ShadowSectionCell(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView tip = new TextView(context);
        tip.setText("Tip: if a VPN is on, enter the Wi-Fi IP of the phone running the server, not the VPN address. If the server's database is different, you will need to log in again.");
        tip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        tip.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        tip.setPadding(dp(21), dp(12), dp(21), dp(24));
        content.addView(tip, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        rebuildList();
        updateStatus();

        frame.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                ticking = true;
                AndroidUtilities.runOnUIThread(ticker, 1000);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                ticking = false;
                AndroidUtilities.cancelRunOnUIThread(ticker);
            }
        });
        return fragmentView;
    }

    private void rebuildList() {
        if (listContainer == null) {
            return;
        }
        Context c = listContainer.getContext();
        listContainer.removeAllViews();
        JSONArray arr = readList();
        boolean isDefault = false;
        if (arr.length() == 0) {
            isDefault = true;
            arr = new JSONArray();
            try {
                JSONObject o = new JSONObject();
                o.put("ip", DEFAULT_IP);
                o.put("port", DEFAULT_PORT);
                o.put("t", 0L);
                arr.put(o);
            } catch (Throwable ignore) {
            }
        }
        final String curIp = currentIp();
        final int curPort = currentPort();
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) {
                continue;
            }
            final String ip = o.optString("ip");
            final int port = o.optInt("port", DEFAULT_PORT);
            long t = o.optLong("t", 0);
            boolean cur = ip.equals(curIp) && port == curPort;

            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(21), dp(10), dp(8), dp(10));
            row.setBackground(Theme.getSelectorDrawable(false));

            TextView tv = new TextView(c);
            String sub = isDefault ? "default" : (t > 0 ? "last: " + fmt.format(new Date(t)) : "");
            tv.setText((cur ? "\u25CF " : "") + ip + ":" + port + (sub.isEmpty() ? "" : "\n" + sub));
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            tv.setTextColor(Theme.getColor(cur ? Theme.key_windowBackgroundWhiteBlueText4 : Theme.key_windowBackgroundWhiteBlackText));
            row.addView(tv, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

            if (!isDefault) {
                TextView del = new TextView(c);
                del.setText("\u2715");
                del.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
                del.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
                del.setPadding(dp(14), dp(8), dp(14), dp(8));
                del.setOnClickListener(v -> removeFromList(ip, port));
                row.addView(del, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
            }
            row.setOnClickListener(v -> doConnect(ip, port));
            listContainer.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
    }

    private void removeFromList(String ip, int port) {
        try {
            JSONArray old = readList();
            JSONArray out = new JSONArray();
            for (int i = 0; i < old.length(); i++) {
                JSONObject o = old.getJSONObject(i);
                if (o.optString("ip").equals(ip) && o.optInt("port") == port) {
                    continue;
                }
                out.put(o);
            }
            prefs().edit().putString(K_LIST, out.toString()).commit();
        } catch (Throwable ignore) {
        }
        rebuildList();
    }

    private void updateStatus() {
        if (statusView == null) {
            return;
        }
        int s = ConnectionsManager.getInstance(currentAccount).getConnectionState();
        String label = currentLabel();
        String txt;
        if (s == ConnectionsManager.ConnectionStateConnected || s == ConnectionsManager.ConnectionStateUpdating) {
            txt = "\u2705 Connected to " + label;
        } else if (s == ConnectionsManager.ConnectionStateWaitingForNetwork) {
            txt = "Waiting for network\u2026 (" + label + ")";
        } else if (s == ConnectionsManager.ConnectionStateConnectingToProxy) {
            txt = "Connecting to proxy\u2026";
        } else {
            txt = "Connecting to " + label + "\u2026";
        }
        statusView.setText(txt);
    }
}
