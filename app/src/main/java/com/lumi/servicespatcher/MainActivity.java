package com.lumi.servicespatcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Status screen for the module. The hooks themselves live in {@link MainHook} and run in
 * system_server; this screen only reads the module's log lines (as root) to show whether
 * they loaded, and offers a soft reboot.
 */
public class MainActivity extends Activity {

    private static final String LOG_TAG = "ServicesPatcher";
    private static final String PREFIX_HOOK = "ProtectedPermissionPrefixList.isInProtectedPrefix";
    /** Same path as {@link MainHook#STATUS_FILE} */
    private static final String STATUS_FILE = "/data/system/servicespatcher_status";
    private static final String PACKAGES_HOOK = "ProtectedPackages.isPackageStateProtected";

    // Same palette as UX Patcher so the Singularity apps look like one family
    private static final int COLOR_BG      = Color.parseColor("#0F0F1A");
    private static final int COLOR_CARD    = Color.parseColor("#1A1A2E");
    private static final int COLOR_ACCENT  = Color.parseColor("#7B68EE");
    private static final int COLOR_LABEL   = Color.parseColor("#B3A6FF");
    private static final int COLOR_TEXT    = Color.WHITE;
    private static final int COLOR_DIM     = Color.parseColor("#9090B0");
    private static final int COLOR_NAV     = Color.parseColor("#C4C4DC");
    private static final int COLOR_LINE    = Color.parseColor("#22223A");
    private static final int COLOR_KILL    = Color.parseColor("#C62828");
    private static final int COLOR_BUTTON2 = Color.parseColor("#2A2A44");
    private static final int COLOR_SUCCESS = Color.parseColor("#66BB6A");
    private static final int COLOR_ERROR   = Color.parseColor("#EF5350");
    private static final int COLOR_WARN_TX = Color.parseColor("#FFCC80");

    private static final int WIDE_DP = 700;
    private static final String STATE_PAGE = "page";

    // ── Pages ─────────────────────────────────────────────────────────────────────────────
    private static final int PAGE_OVERVIEW = 0, PAGE_HELP = 1;
    private static final String[] PAGE_NAMES = {"Overview", "Help"};
    private static final String[] PAGE_DESCS = {
            "What this module changes in the system, and whether its hooks loaded.",
            "Setup, logs and version support."
    };

    /** What the log says about one hook */
    private enum HookState { ACTIVE, FAILED, NOT_LOADED, UNKNOWN, CHECKING }

    private boolean wide;
    private int currentPage = PAGE_OVERVIEW;
    private final LinearLayout[] pages = new LinearLayout[PAGE_NAMES.length];
    private final TextView[] navItems = new TextView[PAGE_NAMES.length];
    private TextView pageTitle, pageDesc, footerText;
    private TextView packagesChip, prefixChip, statusDetail;
    private Button checkBtn;
    private ScrollView scroll;
    private Button rebootBtn;
    private View footer;
    private FrameLayout snackHost;
    private View snackView;
    private final Runnable snackHide = this::hideSnack;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (getActionBar() != null) getActionBar().hide();
        getWindow().setStatusBarColor(COLOR_BG);
        getWindow().setNavigationBarColor(COLOR_BG);

        wide = getResources().getConfiguration().screenWidthDp >= WIDE_DP;
        final int pad = dp(wide ? 28 : 20);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(COLOR_BG);
        root.setBaselineAligned(false);

        // ── Side menu ─────────────────────────────────────────────────────────────────────
        root.addView(buildNav(), new LinearLayout.LayoutParams(
                dp(wide ? 220 : 170), LinearLayout.LayoutParams.MATCH_PARENT));
        View navLine = new View(this);
        navLine.setBackgroundColor(COLOR_LINE);
        root.addView(navLine, new LinearLayout.LayoutParams(dp(1), LinearLayout.LayoutParams.MATCH_PARENT));

        // ── Page area: header, scrolling page, bottom bar ─────────────────────────────────
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        root.addView(main, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(pad, dp(20), pad, dp(12));
        pageTitle = new TextView(this);
        pageTitle.setTextColor(COLOR_TEXT);
        pageTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        pageTitle.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(pageTitle);
        pageDesc = new TextView(this);
        pageDesc.setTextColor(COLOR_DIM);
        pageDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(4);
        header.addView(pageDesc, descLp);
        main.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout pageHost = new LinearLayout(this);
        pageHost.setOrientation(LinearLayout.VERTICAL);
        pageHost.setPadding(pad, dp(4), pad, dp(32));
        scroll.addView(pageHost, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        main.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        for (int i = 0; i < pages.length; i++) {
            pages[i] = new LinearLayout(this);
            pages[i].setOrientation(LinearLayout.VERTICAL);
            pages[i].setVisibility(View.GONE);
            pageHost.addView(pages[i], new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        buildOverviewPage(pages[PAGE_OVERVIEW]);
        buildHelpPage(pages[PAGE_HELP]);

        View footLine = new View(this);
        footLine.setBackgroundColor(COLOR_LINE);
        main.addView(footLine, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
        footer = buildFooter(pad);
        main.addView(footer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // keep the bottom bar above any bottom system bar
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(0, 0, 0, insets.getSystemWindowInsetBottom());
            return insets;
        });

        snackHost = new FrameLayout(this);
        snackHost.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(snackHost);

        int start = savedInstanceState != null ? savedInstanceState.getInt(STATE_PAGE, PAGE_OVERVIEW) : PAGE_OVERVIEW;
        showPage(start);
        checkHooks();   // also brings up the root prompt on first open
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(STATE_PAGE, currentPage);
    }

    // ── Side menu ─────────────────────────────────────────────────────────────────────────

    private View buildNav() {
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setPadding(dp(12), dp(20), dp(12), dp(16));

        TextView titleTv = new TextView(this);
        titleTv.setText("Services Patcher");
        titleTv.setTextColor(COLOR_TEXT);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setPadding(dp(14), 0, dp(14), dp(16));
        nav.addView(titleTv);

        for (int i = 0; i < PAGE_NAMES.length; i++) {
            final int page = i;
            TextView item = new TextView(this);
            item.setText(PAGE_NAMES[i]);
            item.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(14), 0, dp(14), 0);
            item.setFocusable(true);
            item.setClickable(true);
            item.setOnClickListener(v -> showPage(page));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
            lp.bottomMargin = dp(4);
            nav.addView(item, lp);
            navItems[i] = item;
        }

        View spacer = new View(this);
        nav.addView(spacer, new LinearLayout.LayoutParams(0, 0, 1f));

        TextView version = new TextView(this);
        version.setText("Version " + versionName());
        version.setTextColor(COLOR_DIM);
        version.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        version.setPadding(dp(14), 0, dp(14), 0);
        nav.addView(version);
        return nav;
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private void showPage(int page) {
        if (page < 0 || page >= pages.length) page = PAGE_OVERVIEW;
        currentPage = page;
        for (int i = 0; i < pages.length; i++) {
            boolean sel = i == page;
            pages[i].setVisibility(sel ? View.VISIBLE : View.GONE);
            navItems[i].setTextColor(sel ? COLOR_TEXT : COLOR_NAV);
            navItems[i].setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            navItems[i].setBackground(sel ? rounded(COLOR_BUTTON2, 10) : null);
        }
        pageTitle.setText(PAGE_NAMES[page]);
        pageDesc.setText(PAGE_DESCS[page]);
        scroll.scrollTo(0, 0);
    }

    // ── Bottom bar ────────────────────────────────────────────────────────────────────────

    private View buildFooter(int pad) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(pad, dp(12), pad, dp(16));

        footerText = new TextView(this);
        footerText.setText("The module loads into the system at boot");
        footerText.setTextColor(COLOR_DIM);
        footerText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.rightMargin = dp(16);
        bar.addView(footerText, tlp);

        rebootBtn = new Button(this);
        rebootBtn.setText("Soft reboot");
        rebootBtn.setTextColor(COLOR_TEXT);
        rebootBtn.setAllCaps(false);
        rebootBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        rebootBtn.setTypeface(Typeface.DEFAULT_BOLD);
        rebootBtn.setBackground(rounded(COLOR_KILL, 8));
        rebootBtn.setPadding(dp(24), dp(12), dp(24), dp(12));
        rebootBtn.setOnClickListener(v -> confirmSoftReboot());
        bar.addView(rebootBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return bar;
    }

    // ── Overview page ─────────────────────────────────────────────────────────────────────

    private void buildOverviewPage(LinearLayout page) {
        LinearLayout patches = card(page);
        sectionLabel(patches, "PATCHES");
        packagesChip = featureRow(patches, "Protected packages",
                "Any app Meta marks as protected can be disabled or changed like a normal app.");
        divider(patches);
        prefixChip = featureRow(patches, "Protected permission prefixes",
                "No permission is blocked just because its name starts with a protected prefix.");

        checkBtn = flatButton("Check again", COLOR_BUTTON2);
        checkBtn.setOnClickListener(v -> checkHooks());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(10);
        patches.addView(checkBtn, blp);
        statusDetail = hint(patches, "The module records each hook's result when the system starts.");

        LinearLayout device = card(page);
        sectionLabel(device, "DEVICE");
        row(device, "Build incremental", Build.VERSION.INCREMENTAL);
        row(device, "Android API", String.valueOf(Build.VERSION.SDK_INT));
    }

    /** A patch line: name and what it does on the left, a status pill on the right */
    private TextView featureRow(LinearLayout parent, String title, String desc) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(COLOR_TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        text.addView(t);
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextColor(COLOR_DIM);
        d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        d.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(2);
        text.addView(d, dlp);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textLp.rightMargin = dp(12);
        row.addView(text, textLp);

        TextView chip = new TextView(this);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setPadding(dp(10), dp(4), dp(10), dp(4));
        setChip(chip, HookState.CHECKING);
        row.addView(chip, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return chip;
    }

    private void setChip(TextView chip, HookState state) {
        int color;
        switch (state) {
            case ACTIVE:   chip.setText("Active");    color = COLOR_SUCCESS; break;
            case FAILED:   chip.setText("Failed");    color = COLOR_ERROR;   break;
            case NOT_LOADED: chip.setText("Not loaded"); color = COLOR_ERROR; break;
            case CHECKING: chip.setText("Checking…"); color = COLOR_DIM;     break;
            default:       chip.setText("Unknown");   color = COLOR_WARN_TX; break;
        }
        chip.setTextColor(color);
        chip.setBackground(rounded(Color.argb(0x33, Color.red(color), Color.green(color), Color.blue(color)), 12));
    }

    // ── Help page ─────────────────────────────────────────────────────────────────────────

    private void buildHelpPage(LinearLayout page) {
        LinearLayout setup = card(page);
        sectionLabel(setup, "SETUP");
        hint(setup, "1. Turn on Services Patcher in Vector (LSPosed).\n"
                + "2. Scope it to System Framework (android).\n"
                + "3. Soft reboot so the system loads it.");

        LinearLayout logs = card(page);
        sectionLabel(logs, "LOGS");
        hint(logs, "To see each check the module answers, grab its log over adb:");
        TextView cmd = new TextView(this);
        cmd.setText("adb logcat -s ServicesPatcher:D");
        cmd.setTextColor(COLOR_TEXT);
        cmd.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        cmd.setTypeface(Typeface.MONOSPACE);
        cmd.setTextIsSelectable(true);
        cmd.setPadding(dp(12), dp(10), dp(12), dp(10));
        cmd.setBackground(rounded(Color.parseColor("#22FFFFFF"), 8));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(8);
        logs.addView(cmd, clp);

        LinearLayout versions = card(page);
        sectionLabel(versions, "VERSION SUPPORT");
        hint(versions, "The module hooks by class and method name rather than patching code offsets, "
                + "so it should keep working on new firmware as long as those names stay the same.");
    }

    // ── Hook status ───────────────────────────────────────────────────────────────────────

    /** Reads the module's status file (or, failing that, its log lines) as root */
    private void checkHooks() {
        setChip(packagesChip, HookState.CHECKING);
        setChip(prefixChip, HookState.CHECKING);
        checkBtn.setEnabled(false);
        new Thread(() -> {
            HookState packages, prefix;
            String detail;
            boolean noRoot = false;
            String status = readStatus();
            if (status != null && status.contains("prefix=")) {
                // "pid of the running system_server" on the first line, then the file
                String[] lines = status.split("\n");
                String runningPid = lines[0].contains("=") ? "" : lines[0].trim();
                String filePid = value(status, "pid");
                if (!runningPid.isEmpty() && !filePid.isEmpty()
                        && !java.util.Arrays.asList(runningPid.split("\\s+")).contains(filePid)) {
                    // written by an earlier system_server: the module didn't load this time
                    packages = HookState.NOT_LOADED;
                    prefix = HookState.NOT_LOADED;
                    detail = "The system restarted without the module. Check it's on and scoped "
                            + "to System Framework in Vector, then soft reboot.";
                } else {
                    packages = fromStatus(value(status, "packages"));
                    prefix = fromStatus(value(status, "prefix"));
                    detail = "From the module's record of this system start.";
                }
            } else {
                // no status file yet (module not updated, or no soft reboot since): try the log
                String log = readModuleLog();
                noRoot = log == null && status == null;
                packages = stateFor(log, PACKAGES_HOOK);
                prefix = stateFor(log, PREFIX_HOOK);
                if (noRoot) {
                    detail = "Couldn't run root commands, so the hooks can't be checked.";
                } else if (packages == HookState.UNKNOWN && prefix == HookState.UNKNOWN) {
                    detail = "No record from the module yet. Soft reboot once after installing "
                            + "or updating Services Patcher, then check again.";
                } else {
                    detail = "From the module's lines in the system log.";
                }
            }
            final HookState p = packages, x = prefix;
            final boolean rootFailed = noRoot;
            final String detailText = detail;
            runOnUiThread(() -> {
                checkBtn.setEnabled(true);
                statusDetail.setText(detailText);
                setChip(packagesChip, p);
                setChip(prefixChip, x);
                if (rootFailed) snack("Couldn't check the hooks. Is root granted?", true);
            });
        }, "ServicesPatcher-check").start();
    }

    private static HookState fromStatus(String v) {
        if ("hooked".equals(v)) return HookState.ACTIVE;
        if ("failed".equals(v)) return HookState.FAILED;
        return HookState.UNKNOWN;
    }

    /** The value of a key=value line, or "" if missing */
    private static String value(String text, String key) {
        for (String line : text.split("\n")) {
            line = line.trim();
            if (line.startsWith(key + "=")) return line.substring(key.length() + 1);
        }
        return "";
    }

    /**
     * As root: the running system_server's pid, then the module's status file.
     * @return null if su failed; no "prefix=" line if the file doesn't exist
     */
    private static String readStatus() {
        try {
            Process su = Runtime.getRuntime().exec(new String[]{"su", "-c",
                    "pidof system_server; cat " + STATUS_FILE + " 2>/dev/null"});
            StringBuilder out = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(su.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) out.append(line).append('\n');
            su.waitFor();
            return out.length() == 0 ? null : out.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** The newest result wins: a hook that failed and later loaded shows as active */
    private static HookState stateFor(String log, String hook) {
        if (log == null) return HookState.UNKNOWN;
        int ok = log.lastIndexOf("Hooked com.android.server.pm." + hook);
        if (ok < 0) ok = log.lastIndexOf("Hooked com.android.server.pm.permission." + hook);
        int bad = log.lastIndexOf("Failed to hook ");
        int badThis = -1;
        while (bad >= 0) {
            int eol = log.indexOf('\n', bad);
            String line = eol < 0 ? log.substring(bad) : log.substring(bad, eol);
            if (line.contains(hook)) { badThis = bad; break; }
            bad = log.lastIndexOf("Failed to hook ", bad - 1);
        }
        if (ok < 0 && badThis < 0) return HookState.UNKNOWN;
        return ok > badThis ? HookState.ACTIVE : HookState.FAILED;
    }

    /** `logcat -d` filtered to this module's tag, as root. @return null if su failed */
    private static String readModuleLog() {
        try {
            Process su = Runtime.getRuntime().exec(new String[]{"su", "-c",
                    "logcat -d -s " + LOG_TAG + ":I"});
            StringBuilder out = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(su.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) {
                // only the load and hook lines matter; skip the per-call debug lines
                if (line.contains("Hooked ") || line.contains("Failed to hook ")) {
                    out.append(line).append('\n');
                }
            }
            int exit = su.waitFor();
            // logcat can exit non-zero over one unreadable buffer and still print the rest
            return exit == 0 || out.length() > 0 ? out.toString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    // ── Soft reboot ───────────────────────────────────────────────────────────────────────

    private void confirmSoftReboot() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Soft reboot?")
                .setMessage("This restarts the system without a full reboot, so the module loads. Open apps will close.")
                .setPositiveButton("Soft reboot", (d, w) -> softReboot())
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Same command UX Patcher uses for its soft reboot */
    private void softReboot() {
        rebootBtn.setEnabled(false);
        rebootBtn.setText("Rebooting…");
        new Thread(() -> {
            int exit;
            try {
                Process su = Runtime.getRuntime().exec(new String[]{"su", "-c", "killall zygote64"});
                exit = su.waitFor();
            } catch (Exception e) {
                exit = -1;
            }
            final int code = exit;
            runOnUiThread(() -> {
                rebootBtn.setEnabled(true);
                rebootBtn.setText("Soft reboot");
                if (code != 0) snack("Soft reboot failed (exit " + code + "). Is root granted?", true);
            });
        }, "ServicesPatcher-reboot").start();
    }

    // ── Snackbar ──────────────────────────────────────────────────────────────────────────

    /** A short message bar above the Apply bar; a new one replaces the one showing */
    private void snack(String msg, boolean longer) {
        if (snackHost == null) return;
        if (snackView != null) {
            snackView.animate().cancel();
            snackHost.removeView(snackView);
        }
        snackHost.removeCallbacks(snackHide);

        TextView t = new TextView(this);
        t.setText(msg);
        t.setTextColor(COLOR_TEXT);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setMaxWidth(dp(520));
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        t.setBackground(rounded(Color.parseColor("#33334F"), 8));
        t.setElevation(dp(6));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.leftMargin = dp(16);
        lp.rightMargin = dp(16);
        lp.bottomMargin = (footer != null && footer.getHeight() > 0 ? footer.getHeight() : dp(72)) + dp(8);
        snackHost.addView(t, lp);
        t.setAlpha(0f);
        t.setTranslationY(dp(16));
        t.animate().alpha(1f).translationY(0f).setDuration(180).start();
        snackView = t;
        snackHost.postDelayed(snackHide, longer ? 4000 : 2500);
    }

    private void hideSnack() {
        final View v = snackView;
        if (v == null || snackHost == null) return;
        snackView = null;
        v.animate().alpha(0f).translationY(dp(16)).setDuration(150)
                .withEndAction(() -> snackHost.removeView(v)).start();
    }

    // ── View helpers ──────────────────────────────────────────────────────────────────────

    /** A card that is not yet added to a parent */
    private LinearLayout newCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        card.setPadding(p, p, p, p);
        card.setBackground(rounded(COLOR_CARD, 14));
        return card;
    }

    private void addCard(LinearLayout parent, LinearLayout card) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(10));
        parent.addView(card, lp);
    }

    /** A full-width card added to {@code parent} */
    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = newCard();
        addCard(parent, card);
        return card;
    }

    private void sectionLabel(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(COLOR_LABEL);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(6));
        parent.addView(tv, lp);
    }

    private TextView hint(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(COLOR_DIM);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setLineSpacing(0, 1.2f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        parent.addView(tv, lp);
        return tv;
    }

    private void divider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(COLOR_LINE);
        parent.addView(line, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)));
    }

    private void row(LinearLayout parent, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(4), 0, dp(4));

        TextView labelTv = new TextView(this);
        labelTv.setText(label);
        labelTv.setTextColor(COLOR_DIM);
        labelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        row.addView(labelTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView valueTv = new TextView(this);
        valueTv.setText(value);
        valueTv.setTextColor(COLOR_TEXT);
        valueTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        valueTv.setTextIsSelectable(true);
        row.addView(valueTv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private Button flatButton(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(COLOR_TEXT);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setBackground(rounded(color, 8));
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        return b;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private int dp(int dp) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp,
                getResources().getDisplayMetrics()));
    }
}
