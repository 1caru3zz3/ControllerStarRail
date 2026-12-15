package com.controllerstar.x360bridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static final int COLOR_PRIMARY = Color.rgb(24, 95, 165);
    private static final int COLOR_DANGER = Color.rgb(163, 45, 45);
    private static final int COLOR_OK = Color.rgb(29, 158, 117);
    private static final int COLOR_WARN = Color.rgb(186, 117, 23);
    private static final int COLOR_IDLE = Color.rgb(170, 178, 188);
    private static final int COLOR_TEXT = Color.rgb(30, 41, 53);
    private static final int COLOR_MUTED = Color.rgb(110, 122, 136);

    private BridgeManager manager;
    private final Handler handler = new Handler();
    private final List<View> deviceRows = new ArrayList<>();
    private boolean refreshing;
    private boolean logExpanded;
    private boolean shizukuPromptShown;
    private boolean bridgeActionRunning;
    private long lastDeviceListAttempt = 0L;
    private BridgeManager.Status status = new BridgeManager.Status();

    private View lampShizuku, lampBridge, lampPhysical, lampVirtual;
    private TextView valueShizuku, valueBridge, valuePhysical, valueVirtual;
    private TextView summary, logView, logTitle, shizukuHelp;
    private Button mainButton, saveLogButton, shareLogButton;
    private LinearLayout deviceContainer;
    private boolean diagnosticExportRunning;
    private File pendingDiagnostic;
    private String lastPersistentLog = "";
    private long lastPersistentLogAt;
    private static final int REQUEST_SAVE_DIAGNOSTIC = 1003;
    private static final String STATE_PENDING_DIAGNOSTIC = "pending_diagnostic_name";

    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 3000);
        }
    };

    private static final class StatusRow {
        View lamp;
        TextView value;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        manager = BridgeManager.get(this);
        setContentView(buildUi());
        if (savedInstanceState != null) {
            String name = savedInstanceState.getString(STATE_PENDING_DIAGNOSTIC);
            /* Store only a basename in instance state, never an external path. */
            if (name != null && name.equals(new File(name).getName())
                    && name.startsWith("ControllerStarRail-diagnostic-") && name.endsWith(".txt")) {
                File restored = new File(DiagnosticLog.cacheDirectory(this), name);
                if (restored.isFile()) pendingDiagnostic = restored;
            }
        }
        manager.connect();
        refresh();
        handler.post(this::showShizukuPromptIfNeeded);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (pendingDiagnostic != null) {
            outState.putString(STATE_PENDING_DIAGNOSTIC, pendingDiagnostic.getName());
        }
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(refreshTask);
        handler.post(refreshTask);
        if (manager.isShizukuReady() && deviceRows.size() <= 1) refreshDevices();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refreshTask);
        super.onPause();
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(244, 246, 249));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = text("手柄桥", 24, COLOR_TEXT, true);
        root.addView(title);
        TextView subtitle = text("按顺序完成三步，让星铁识别你的手柄", 13, COLOR_MUTED, false);
        subtitle.setPadding(0, dp(4), 0, dp(4));
        root.addView(subtitle);
        TextView flow = text("① 连接 Shizuku  →  ② 检测手柄  →  ③ 启动桥", 14,
                COLOR_PRIMARY, true);
        flow.setPadding(0, dp(4), 0, dp(16));
        root.addView(flow);

        LinearLayout statusCard = card("使用进度");
        StatusRow shizuku = addStatusRow(statusCard, "第 1 步 · Shizuku");
        lampShizuku = shizuku.lamp;
        valueShizuku = shizuku.value;
        StatusRow physical = addStatusRow(statusCard, "第 2 步 · 物理手柄");
        lampPhysical = physical.lamp;
        valuePhysical = physical.value;
        StatusRow bridge = addStatusRow(statusCard, "第 3 步 · 手柄桥");
        lampBridge = bridge.lamp;
        valueBridge = bridge.value;
        StatusRow virtual = addStatusRow(statusCard, "虚拟手柄");
        lampVirtual = virtual.lamp;
        valueVirtual = virtual.value;
        summary = text("尚未启动", 12, COLOR_MUTED, false);
        summary.setPadding(0, dp(8), 0, 0);
        statusCard.addView(summary);
        shizukuHelp = text("Shizuku 未就绪？点这里检查、安装、启动或授权", 12,
                COLOR_PRIMARY, false);
        shizukuHelp.setPadding(0, dp(10), 0, 0);
        shizukuHelp.setOnClickListener(v -> showShizukuPrompt());
        statusCard.addView(shizukuHelp);
        root.addView(statusCard);

        mainButton = new Button(this);
        mainButton.setText("启动手柄桥");
        mainButton.setTextSize(17);
        mainButton.setTextColor(Color.WHITE);
        mainButton.setAllCaps(false);
        mainButton.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        paintButton(mainButton, COLOR_PRIMARY);
        mainButton.setOnClickListener(v -> toggle());
        LinearLayout.LayoutParams mainLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(58));
        mainLp.bottomMargin = dp(12);
        root.addView(mainButton, mainLp);

        LinearLayout deviceCard = card("第 2 步 · 连接并选择手柄");
        deviceContainer = new LinearLayout(this);
        deviceContainer.setOrientation(LinearLayout.VERTICAL);
        deviceContainer.addView(text("完成 Shizuku 连接后会自动检测；也可先连接手柄。",
                12, COLOR_MUTED, false));
        deviceCard.addView(deviceContainer);
        deviceCard.addView(smallButton("重新检测手柄", v -> {
            toast("正在扫描手柄…");
            refreshDevices(true);
        }));
        root.addView(deviceCard);

        LinearLayout settingsCard = card(null);
        TextView advancedTitle = text("▸ 高级设置（通常无需修改）", 14, COLOR_TEXT, true);
        LinearLayout advancedContent = new LinearLayout(this);
        advancedContent.setOrientation(LinearLayout.VERTICAL);
        advancedContent.setVisibility(View.GONE);
        advancedTitle.setOnClickListener(v -> {
            boolean expand = advancedContent.getVisibility() != View.VISIBLE;
            advancedContent.setVisibility(expand ? View.VISIBLE : View.GONE);
            advancedTitle.setText(expand ? "▾ 高级设置" : "▸ 高级设置（通常无需修改）");
        });
        settingsCard.addView(advancedTitle);
        settingsCard.addView(advancedContent);
        advancedContent.addView(text("映射方案（重启桥后生效，保持 auto）", 13, COLOR_MUTED, false));
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, BridgeManager.PROFILE_LABELS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        int selected = 0;
        for (int i = 0; i < BridgeManager.PROFILES.length; ++i) {
            if (BridgeManager.PROFILES[i].equals(manager.getProfile())) selected = i;
        }
        spinner.setSelection(selected);
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                manager.setProfile(BridgeManager.PROFILES[position]);
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });
        advancedContent.addView(spinner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        advancedContent.addView(text("虚拟设备身份（重启桥后生效；星铁用默认，原神 / 鸣潮可试蓝牙型号）",
                13, COLOR_MUTED, false));
        Spinner identitySpinner = new Spinner(this);
        ArrayAdapter<String> identityAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, BridgeManager.IDENTITY_LABELS);
        identityAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        identitySpinner.setAdapter(identityAdapter);
        int identitySelected = 0;
        for (int i = 0; i < BridgeManager.IDENTITIES.length; ++i) {
            if (BridgeManager.IDENTITIES[i].equals(manager.getIdentity())) identitySelected = i;
        }
        identitySpinner.setSelection(identitySelected);
        identitySpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                manager.setIdentity(BridgeManager.IDENTITIES[position]);
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });
        advancedContent.addView(identitySpinner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        advancedContent.addView(text("扳机处理（LT / RT 错位或跳变时调整）", 13, COLOR_MUTED, false));
        Spinner triggerSpinner = new Spinner(this);
        ArrayAdapter<String> triggerAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, BridgeManager.TRIGGER_MODE_LABELS);
        triggerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        triggerSpinner.setAdapter(triggerAdapter);
        int triggerSelected = 0;
        for (int i = 0; i < BridgeManager.TRIGGER_MODES.length; ++i) {
            if (BridgeManager.TRIGGER_MODES[i].equals(manager.getTriggerMode())) triggerSelected = i;
        }
        triggerSpinner.setSelection(triggerSelected);
        triggerSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                manager.setTriggerMode(BridgeManager.TRIGGER_MODES[position]);
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });
        advancedContent.addView(triggerSpinner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        advancedContent.addView(settingSwitch("交换 LT / RT（左右按反时开启）",
                manager.isTriggerSwap(), (button, checked) -> manager.setTriggerSwap(checked)));
        advancedContent.addView(settingSwitch("反转扳机极性（松开却满行程时开启）",
                manager.isTriggerInvert(), (button, checked) -> manager.setTriggerInvert(checked)));
        advancedContent.addView(settingSwitch("摇杆中心防漂移 10%（八爪鱼 3 可尝试，重启桥生效）",
                manager.isStickDeadzoneEnabled(), (button, checked) -> manager.setStickDeadzoneEnabled(checked)));
        advancedContent.addView(settingSwitch("开机后自动恢复（需 Shizuku 可用）",
                manager.isAutostart(), (button, checked) -> manager.setAutostart(checked)));
        advancedContent.addView(settingSwitch("独占物理手柄（避免双重输入）",
                manager.isGrab(), (button, checked) -> manager.setGrab(checked)));
        advancedContent.addView(settingSwitch("启动时关闭游戏中心浮层",
                manager.isCloseOverlay(), (button, checked) -> manager.setCloseOverlay(checked)));
        LinearLayout advancedActions = new LinearLayout(this);
        advancedActions.setOrientation(LinearLayout.HORIZONTAL);
        advancedActions.addView(smallButton("刷新运行状态", v -> {
            toast("正在刷新状态…");
            refresh(true);
        }), weighted());
        advancedActions.addView(smallButton("关闭游戏中心浮层", v -> closeOverlay()), weighted());
        advancedContent.addView(advancedActions);
        root.addView(settingsCard);

        LinearLayout logCard = card(null);
        logTitle = text("▸ 运行日志", 14, COLOR_TEXT, true);
        logTitle.setOnClickListener(v -> {
            logExpanded = !logExpanded;
            logView.setVisibility(logExpanded ? View.VISIBLE : View.GONE);
            logTitle.setText(logExpanded ? "▾ 运行日志" : "▸ 运行日志");
        });
        logCard.addView(logTitle);
        TextView logHint = text("遇到问题时可导出诊断日志，包含版本、设备、设置、连接状态、native 与 Shizuku 上游崩溃日志；仅保存在本机，分享前可先检查。",
                12, COLOR_MUTED, false);
        logHint.setPadding(0, dp(8), 0, dp(4));
        logCard.addView(logHint);
        LinearLayout logActions = new LinearLayout(this);
        logActions.setOrientation(LinearLayout.HORIZONTAL);
        saveLogButton = smallButton("保存诊断日志", v -> exportDiagnostics(false));
        shareLogButton = smallButton("分享诊断日志", v -> exportDiagnostics(true));
        logActions.addView(saveLogButton, weighted());
        logActions.addView(shareLogButton, weighted());
        logCard.addView(logActions);
        logView = text("", 12, COLOR_TEXT, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setPadding(0, dp(8), 0, 0);
        logView.setVisibility(View.GONE);
        logCard.addView(logView);
        root.addView(logCard);

        TextView help = text("提示：启动桥后请完全退出星铁再重进。桥可独立常驻，退出本应用不影响使用；按键异常时再展开高级设置和运行日志。",
                12, COLOR_MUTED, false);
        help.setPadding(dp(4), dp(4), dp(4), dp(24));
        root.addView(help);
        return scroll;
    }

    private LinearLayout card(CharSequence title) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, dp(14), pad, dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(14));
        bg.setStroke(1, Color.rgb(226, 231, 237));
        box.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        box.setLayoutParams(lp);
        if (title != null) {
            TextView heading = text(title.toString(), 15, COLOR_TEXT, true);
            heading.setPadding(0, 0, 0, dp(6));
            box.addView(heading);
        }
        return box;
    }

    private StatusRow addStatusRow(LinearLayout box, String label) {
        StatusRow row = new StatusRow();
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(7), 0, dp(7));
        View lamp = new View(this);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(COLOR_IDLE);
        lamp.setBackground(dot);
        line.addView(lamp, new LinearLayout.LayoutParams(dp(10), dp(10)));
        TextView name = text(label, 14, COLOR_TEXT, false);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nameLp.leftMargin = dp(12);
        line.addView(name, nameLp);
        row.value = text("—", 13, COLOR_MUTED, false);
        row.value.setGravity(Gravity.END);
        line.addView(row.value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.lamp = lamp;
        box.addView(line);
        return row;
    }

    private Switch settingSwitch(String label, boolean checked,
                                 android.widget.CompoundButton.OnCheckedChangeListener listener) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextSize(14);
        sw.setTextColor(COLOR_TEXT);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(listener);
        sw.setPadding(0, dp(10), 0, dp(4));
        return sw;
    }

    private Button smallButton(String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(13);
        button.setAllCaps(false);
        button.setTextColor(COLOR_PRIMARY);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(10));
        bg.setStroke(1, Color.rgb(210, 220, 232));
        button.setBackground(bg);
        button.setOnClickListener(listener);
        return button;
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        lp.rightMargin = dp(6);
        return lp;
    }

    private void paintButton(Button button, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(12));
        button.setBackground(bg);
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private void setLamp(View lamp, int color) {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(color);
        lamp.setBackground(dot);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private Toast currentToast;

    private void toast(String message) {
        /* Cancel the previous toast and create a fresh one: a reused instance
         * keeps stale text on some OEM ROMs, while plain makeText() queues up
         * toasts so rapid taps show the previous action's message. */
        if (currentToast != null) currentToast.cancel();
        currentToast = Toast.makeText(this, message, Toast.LENGTH_SHORT);
        currentToast.show();
    }

    private void showShizukuPromptIfNeeded() {
        if (shizukuPromptShown || manager.isShizukuReady()) return;
        shizukuPromptShown = true;
        showShizukuPrompt();
    }

    private void showShizukuPrompt() {
        if (isFinishing()) return;
        if (manager.isShizukuReady()) {
            if (manager.isCommandReady()) {
                toast(manager.isRemoteProcessFallback()
                        ? manager.getBackendName() + " 已连接（远程进程兼容模式）"
                        : manager.getBackendName() + " 已连接");
            } else if (manager.isServiceConnecting()) {
                toast("UserService 正在连接，请最多等待约 35 秒");
            } else {
                manager.retryConnection();
                toast("正在重新连接 Shizuku 服务，请稍候…");
            }
            refresh();
            return;
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        if (!manager.isShizukuInstalled() && manager.isSheveryInstalled()) {
            builder.setTitle("需要启用 Shevery 兼容存根")
                    .setMessage("检测到 Shevery，但手柄桥需要 Shizuku 兼容存根才能识别旧版接口。"
                            + "请在 Shevery 的「设置 → 应用 → 兼容性存根」中安装 Shizuku 存根，"
                            + "启动 Shevery 并授权手柄桥，然后返回重新检查。")
                    .setPositiveButton("打开 Shevery", (dialog, which) -> launchShizuku());
        } else if (!manager.isShizukuInstalled() && manager.shouldRecommendShevery()) {
            builder.setTitle("Android 17 建议使用 Shevery")
                    .setMessage("当前设备为 Android " + Build.VERSION.RELEASE + "（API "
                            + Build.VERSION.SDK_INT + "）。建议优先使用 Shevery 14.6.5 或更新版本，"
                            + "它包含 Android 17 接口和联发科 HyperOS UserService 兼容修复。"
                            + "普通 Shizuku 13.6 仍可在部分设备使用，但出现 UserService 启动失败时无需降级。\n\n"
                            + "安装 Shevery 后还需在「设置 → 应用 → 兼容性存根」中安装 Shizuku 存根，"
                            + "再启动并授权手柄桥。")
                    .setPositiveButton("前往 Shevery 官方下载", (dialog, which) -> openShizukuDownload());
        } else if (!manager.isShizukuInstalled()) {
            builder.setTitle("需要安装 Shizuku")
                    .setMessage("手柄桥必须借助 Shizuku 获得创建虚拟手柄所需的 shell 权限。"
                            + "本应用自身不能替代它，也不会收集数据。\n\n"
                            + "请从官方 Releases 下载安装，安装后返回本页重新检查。")
                    .setPositiveButton("前往官方下载", (dialog, which) -> openShizukuDownload());
        } else if (!manager.isShizukuRunning()) {
            builder.setTitle("需要启动 Shizuku")
                    .setMessage("已检测到 Shizuku，但它的服务尚未运行。请打开 Shizuku，"
                            + "按其界面指引完成「启动」。未 root 设备通常需要无线调试；"
                            + "启动成功后返回本应用。\n\n如果切到后台后经常停止，小米 / HyperOS 请在系统设置中"
                            + "允许 Shizuku 自启动和后台运行，将省电策略设为「无限制」；不要关闭开发者选项或 "
                            + "USB 调试，默认 USB 配置选择「不传输数据」。Android 11+ 可开启「停用 ADB 授权超时」。"
                            + "系统停止 Shizuku 后，本应用无法代替它重启。\n\n"
                            + "仅安装 Shizuku 而不启动服务，手柄桥仍无法工作。")
                    .setPositiveButton("打开 Shizuku", (dialog, which) -> launchShizuku());
        } else {
            builder.setTitle("需要授权 Shizuku")
                    .setMessage("Shizuku 已运行，但手柄桥尚未获得授权。请在接下来的系统弹窗中允许，"
                            + "授权一次后会长期记住。")
                    .setPositiveButton("申请授权", (dialog, which) -> {
                        manager.retryConnection();
                        toast("请在 Shizuku 弹窗中允许授权");
                    });
        }
        builder.setNegativeButton("稍后", null)
                .setNeutralButton("重新检查", (dialog, which) -> handler.postDelayed(() -> {
                    refresh();
                    showShizukuPrompt();
                }, 500))
                .show();
    }

    private void launchShizuku() {
        String packageName = manager.isShizukuInstalled()
                ? BridgeManager.SHIZUKU_PACKAGE : BridgeManager.SHEVERY_PACKAGE;
        Intent intent = getPackageManager().getLaunchIntentForPackage(packageName);
        if (intent == null) {
            toast("无法打开 Shizuku，请手动从桌面启动");
            return;
        }
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            toast("无法打开 Shizuku，请手动从桌面启动");
        }
    }

    private void openShizukuDownload() {
        boolean shevery = manager.shouldRecommendShevery();
        String url = shevery
                ? "https://github.com/HmnDev-Tech/shevery/releases"
                : "https://github.com/RikkaApps/Shizuku/releases";
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            toast("未找到浏览器，请访问 " + url);
        }
    }

    private void showControllerHelp() {
        new AlertDialog.Builder(this)
                .setTitle("第 2 步：先连接手柄")
                .setMessage("请先让手柄进入 Android 原生 HID 模式，再点「重新检测手柄」。\n\n"
                        + "• 蓝牙手柄：在系统设置中完成配对。\n"
                        + "• Type-C / USB 手柄：插好接口，部分设备需开启 OTG。\n"
                        + "• 盖世小鸡 X5 / X5 Lite：使用深蓝灯的原生直连模式，"
                        + "不要使用触屏映射模式；休眠后按 A/B/X/Y/Home 唤醒。\n"
                        + "• 九尾狐一代 / T3 Pro：有线 DS4 可直接检测；若 X/Y 相反，"
                        + "在高级设置中把映射方案改为 t3pro，星铁的虚拟身份仍保持 Xbox 360。\n\n"
                        + "检测到后点选手柄，普通手柄的映射方案保持 auto，再启动手柄桥。")
                .setPositiveButton("重新检测", (dialog, which) -> refreshDevices(true))
                .setNegativeButton("取消", null)
                .show();
    }

    private void toggle() {
        if (bridgeActionRunning) return;
        if (!manager.isShizukuReady() || !manager.isCommandReady()) {
            showShizukuPrompt();
            refresh();
            return;
        }
        if (!status.running() && deviceRows.size() <= 1) {
            refreshDevices(true);
            showControllerHelp();
            return;
        }
        if (!status.running() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 1002);
        }
        boolean starting = !status.running();
        String command;
        try {
            if (starting) {
                command = manager.buildStartCommand();
                if (command != null && manager.isCloseOverlay()) {
                    command += "; " + manager.buildOverlayCommand();
                }
            } else {
                command = manager.buildStopCommand();
            }
        } catch (IOException e) {
            toast("准备二进制失败：" + e.getMessage());
            return;
        }
        if (command == null) {
            toast("找不到当前 ABI 的手柄桥程序");
            return;
        }
        bridgeActionRunning = true;
        mainButton.setEnabled(false);
        mainButton.setText(starting ? "正在启动…" : "正在停止…");
        appendLog("$ " + command);
        manager.execAsync(command, result -> {
            bridgeActionRunning = false;
            mainButton.setEnabled(true);
            appendLog(result);
            refresh();
        });
    }

    private void closeOverlay() {
        toast("正在关闭游戏中心浮层…");
        manager.execAsync(manager.buildOverlayCommand(), result -> {
            appendLog(result);
            String first = result == null ? "" : result.trim().split("\\r?\\n")[0];
            toast(first.isEmpty() ? "已发送关闭浮层命令" : first);
        });
    }

    private void refresh() {
        refresh(false);
    }

    /** A manual tap must never be swallowed by the 3s auto-refresh in flight. */
    private void refresh(boolean manual) {
        if (!manual && refreshing) return;
        if (!manager.isCommandReady() && manager.isServiceConnecting()) {
            updateStatusUi();
            if (manual) toast("UserService 正在连接，请最多等待约 35 秒");
            return;
        }
        refreshing = true;
        manager.execAsync(manager.buildStatusCommand(), result -> {
            refreshing = false;
            if (result != null && result.startsWith("ERROR:")) {
                appendLog(result);
                if (manual) toast("刷新失败：" + result);
            }
            status = manager.parseStatus(result);
            updateStatusUi();
            if (manual) toast("状态已刷新");
        });
    }

    private void updateStatusUi() {
        boolean binder = manager.isShizukuRunning();
        boolean authorized = manager.isShizukuReady();
        boolean ready = authorized && manager.isCommandReady();
        String connectionError = manager.getConnectionError();
        setLamp(lampShizuku, ready ? COLOR_OK : (binder ? COLOR_WARN : COLOR_IDLE));
        valueShizuku.setText(ready
                ? (manager.isRemoteProcessFallback() ? "已连接 · 兼容模式" : "已连接") : binder
                ? (authorized ? (connectionError.isEmpty() ? "连接中" : "连接失败") : "待授权")
                : (manager.isShizukuInstalled() ? "已安装未启动" : "未安装"));
        shizukuHelp.setText(authorized && !ready
                ? (manager.isServiceConnecting()
                        ? "Shizuku UserService 连接中，最长等待约 35 秒"
                        : "Shizuku 服务未连接，点这里重试")
                : "Shizuku 未就绪？点这里检查、安装、启动或授权");
        shizukuHelp.setVisibility(ready ? View.GONE : View.VISIBLE);

        boolean running = status.running();
        int detected = Math.max(0, deviceRows.size() - 1);
        boolean bridgePhysical = running && status.physical != null && !status.physical.isEmpty();
        boolean hasPhysical = bridgePhysical || detected > 0;
        setLamp(lampPhysical, hasPhysical ? COLOR_OK : (authorized ? COLOR_WARN : COLOR_IDLE));
        valuePhysical.setText(bridgePhysical ? status.physical : detected > 0
                ? "已检测到 " + detected + " 个" : (authorized ? "未检测到" : "等待第 1 步"));

        setLamp(lampBridge, running ? COLOR_OK : COLOR_IDLE);
        valueBridge.setText(running ? (bridgePhysical ? "运行中" : "等待手柄") : "未启动");
        setLamp(lampVirtual, running ? COLOR_OK : COLOR_IDLE);
        valueVirtual.setText(running ? status.virtualId : "未创建");

        if (!running && ("running".equals(status.state) || "waiting".equals(status.state)
                || "starting".equals(status.state))) {
            summary.setText("桥进程已退出，请重新启动");
        } else if (running) {
            String manualHint = "auto".equals(manager.getProfile())
                    ? "" : " · 当前为手动映射，异常时请改回 auto";
            summary.setText((bridgePhysical ? "桥已就绪：完全退出星铁后重新进入即可。"
                    : "桥已启动，正在等待手柄连接。")
                    + "\n已转发 " + status.events + " 个事件 · 运行 " + status.uptime
                    + " 秒 · 方案 " + status.profile + manualHint);
        } else if (!authorized) {
            summary.setText("先完成第 1 步：安装、启动并授权 Shizuku");
        } else if (!ready) {
            summary.setText(connectionError.isEmpty()
                    ? "Shizuku 已授权，正在连接服务"
                    : connectionError + "。点击上方链接重试");
        } else if (detected == 0) {
            summary.setText(manager.getBackendName() + " 已就绪。下一步连接手柄，然后重新检测");
        } else {
            summary.setText("手柄已就绪。保持映射为 auto，点击「③ 启动手柄桥」");
        }

        if (!bridgeActionRunning) {
            mainButton.setText(running ? "停止手柄桥" : !ready
                    ? "① 检查并连接 Shizuku" : detected == 0 ? "② 检测手柄" : "③ 启动手柄桥");
            paintButton(mainButton, running ? COLOR_DANGER : COLOR_PRIMARY);
        }
        if (status.log != null && !status.log.isEmpty()) logView.setText(status.log);

        if (ready && System.currentTimeMillis() - lastDeviceListAttempt > 10000L) {
            lastDeviceListAttempt = System.currentTimeMillis();
            handler.post(() -> refreshDevices(false));
        }
    }

    private void appendLog(String message) {
        if (message == null || message.isEmpty()) return;
        String merged = logView.getText().toString() + "\n" + message;
        if (merged.length() > 12000) merged = merged.substring(merged.length() - 12000);
        logView.setText(merged);
        long now = System.currentTimeMillis();
        if (!message.equals(lastPersistentLog) || now - lastPersistentLogAt >= 60000L) {
            DiagnosticLog.record(this, "APP", message);
            lastPersistentLog = message;
            lastPersistentLogAt = now;
        }
    }

    private void exportDiagnostics(boolean share) {
        if (diagnosticExportRunning) return;
        diagnosticExportRunning = true;
        saveLogButton.setEnabled(false);
        shareLogButton.setEnabled(false);
        toast("正在生成诊断日志…");
        DiagnosticLog.record(this, "REPORT", share ? "用户请求分享诊断日志" : "用户请求保存诊断日志");
        final BridgeManager.Status statusSnapshot = status;
        final String devicesSnapshot = deviceListCache;
        manager.execAsync(manager.buildDiagnosticsCommand(), nativeResult ->
                new Thread(() -> {
                    try {
                        File report = DiagnosticLog.writeReport(getApplicationContext(), manager,
                                statusSnapshot, devicesSnapshot, nativeResult);
                        runOnUiThread(() -> {
                            pendingDiagnostic = report;
                            diagnosticExportRunning = false;
                            saveLogButton.setEnabled(true);
                            shareLogButton.setEnabled(true);
                            if (share) shareDiagnostic(report); else saveDiagnostic(report);
                        });
                    } catch (Exception e) {
                        DiagnosticLog.record(getApplicationContext(), "REPORT", "生成失败：" + e);
                        runOnUiThread(() -> {
                            diagnosticExportRunning = false;
                            saveLogButton.setEnabled(true);
                            shareLogButton.setEnabled(true);
                            toast("生成日志失败：" + e.getMessage());
                        });
                    }
                }, "x360bridge-diagnostic").start());
    }

    private void shareDiagnostic(File report) {
        android.net.Uri uri = DiagnosticProvider.uriFor(this, report);
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, "ControllerStarRail 诊断日志")
                .putExtra(Intent.EXTRA_TEXT, "请附上异常现象与复现步骤。")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newUri(getContentResolver(), "诊断日志", uri));
        Intent chooser = Intent.createChooser(send, "分享诊断日志")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(chooser);
            toast("请选择反馈工具或联系人");
        } catch (ActivityNotFoundException e) {
            toast("没有可分享日志的应用，可改用保存到设备");
        }
    }

    private void saveDiagnostic(File report) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, report.getName());
        try {
            startActivityForResult(intent, REQUEST_SAVE_DIAGNOSTIC);
        } catch (ActivityNotFoundException e) {
            toast("系统文件保存界面不可用，请改用分享日志");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_SAVE_DIAGNOSTIC) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            pendingDiagnostic = null;
            return;
        }
        if (pendingDiagnostic == null) {
            DiagnosticLog.record(this, "REPORT", "保存失败：待保存报告已失效");
            toast("待保存日志已失效，请重新生成");
            return;
        }
        final File source = pendingDiagnostic;
        final android.net.Uri target = data.getData();
        pendingDiagnostic = null;
        toast("正在保存日志…");
        new Thread(() -> {
            String error = null;
            try (InputStream in = new FileInputStream(source);
                 OutputStream out = getContentResolver().openOutputStream(target, "wt")) {
                if (out == null) throw new IOException("无法打开目标文件");
                byte[] buffer = new byte[16384];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                out.flush();
                DiagnosticLog.record(getApplicationContext(), "REPORT",
                        "保存成功：" + source.getName());
            } catch (Exception e) {
                error = e.getMessage();
                DiagnosticLog.record(getApplicationContext(), "REPORT", "保存失败：" + e);
            }
            final String failure = error;
            runOnUiThread(() -> toast(failure == null ? "诊断日志已保存" : "保存失败：" + failure));
        }, "x360bridge-save-log").start();
    }

    private void refreshDevices() {
        refreshDevices(false);
    }

    private void refreshDevices(boolean showToast) {
        lastDeviceListAttempt = System.currentTimeMillis();
        if (!manager.isShizukuReady() || !manager.isCommandReady()) {
            if (showToast) showShizukuPrompt();
            updateStatusUi();
            return;
        }
        String command;
        try {
            command = manager.buildListCommand();
        } catch (IOException e) {
            appendLog("准备二进制失败：" + e);
            return;
        }
        if (command == null) {
            appendLog("找不到当前 ABI 的手柄桥程序");
            return;
        }
        manager.execAsync(command, result -> renderDevices(result, showToast));
    }

    private void renderDevices(String result, boolean showToast) {
        deviceListCache = result == null ? "" : result;
        deviceContainer.removeAllViews();
        deviceRows.clear();
        if (result != null && result.startsWith("ERROR:")) {
            deviceContainer.addView(text(result, 12, COLOR_DANGER, false));
            if (showToast) toast("扫描失败：" + result);
            return;
        }
        addDeviceRow(null);
        if (result != null) {
            String[] lines = result.split("\\r?\\n");
            for (String line : lines) {
                if (line.isEmpty() || line.startsWith("#") || !line.contains("\t")) continue;
                String[] fields = line.split("\\t");
                if (fields.length >= 3) addDeviceRow(fields);
            }
        }
        if (deviceRows.size() <= 1) {
            deviceContainer.addView(text("未发现手柄：请确认已连接并处于标准 HID 手柄模式（有线手柄需开启 OTG），然后点「刷新设备列表」",
                    12, COLOR_MUTED, false));
        }
        if (showToast) {
            int found = deviceRows.size() - 1;
            toast(found > 0 ? "发现 " + found + " 个手柄，点选后启动桥" : "未发现手柄，请确认连接与模式");
        }
        updateStatusUi();
    }

    private void addDeviceRow(String[] fields) {
        boolean automatic = fields == null;
        String path = automatic ? "auto" : fields[0];
        String name = automatic ? "自动选择第一个手柄" : fields[1];
        String vidpid = automatic ? "" : fields[2];
        String selection = automatic || !vidpid.matches("[0-9a-fA-F]{4}:[0-9a-fA-F]{4}")
                || "0000:0000".equals(vidpid) ? path : vidpid;
        String saved = manager.getDevice();
        boolean selected = selection.equals(saved) || path.equals(saved);
        if (selected && !automatic && path.equals(saved)) manager.setDevice(selection);

        String label = (selected ? "✓ " : "   ") + name;
        if (!automatic) {
            String bus = deviceField(fields, "bus=");
            String connection = "5".equals(bus) ? "蓝牙" : "3".equals(bus) ? "USB 有线" : "总线 " + bus;
            label += "\n" + connection + " · " + vidpid + " · " + path;
            label += "\n建议 " + deviceField(fields, "profile=") + " · 扳机 "
                    + deviceField(fields, "triggers=");
        }
        TextView row = text(label, 13, selected ? COLOR_PRIMARY : COLOR_TEXT, selected);
        row.setPadding(dp(8), dp(10), dp(8), dp(10));
        if (selected) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.rgb(230, 241, 251));
            bg.setCornerRadius(dp(8));
            row.setBackground(bg);
        }
        row.setOnClickListener(v -> {
            manager.setDevice(selection);
            toast((automatic ? "自动选择" : name) + " 已选为物理手柄，下次启动桥生效");
            renderDevicesFromCache();
        });
        deviceContainer.addView(row);
        deviceRows.add(row);
    }

    private String deviceField(String[] fields, String prefix) {
        for (String field : fields) {
            if (field.startsWith(prefix)) return field.substring(prefix.length());
        }
        return "-";
    }

    private String deviceListCache = "";

    private void renderDevicesFromCache() {
        renderDevices(deviceListCache, false);
    }
}
