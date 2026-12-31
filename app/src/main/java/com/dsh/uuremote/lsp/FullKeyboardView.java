package com.dsh.uuremote.lsp;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.Log;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.CheckBox;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * UU远程“电脑键盘”页使用的全键盘视图（纯 Android 原生 View，无 AndroidX/Compose 依赖）。
 *
 * <p>布局：顶部独立一行“组合键模式”“长按连发”开关 + 锁存状态；下方 6 行主键盘
 * （Esc/F1-F12、数字行、QWERTY、符号、Tab/Caps/Shift、Ctrl/Win/Alt/Space 等）；
 * 右侧约 26% 宽的侧栏顶行为“控制键/数字键”切换，下面分别是导航簇与数字小键盘
 * （均从主键盘第 2 行开始对齐，与 UU 4.52 自带的
 * {@code assets/keyboard/remote_keyboard_landscape_win.json} sidebar 一致）。</p>
 *
 * <p>本视图只负责按键视觉与触摸状态机，通过 {@link KeyEventListener#onKey(int, boolean)}
 * 回调 Android KeyEvent 键码；编码/发送远端事件由集成方完成。</p>
 */
public class FullKeyboardView extends ViewGroup {

    /** 按键回调。只在主线程调用；只回调，不直接发送网络事件。 */
    public interface KeyEventListener {
        /**
         * @param androidKeyCode Android KeyEvent 键码（如 KeyEvent.KEYCODE_A、KEYCODE_DEL=67）
         * @param down           true=按下，false=松开
         */
        void onKey(int androidKeyCode, boolean down);
    }

    /** 组合键模式切换回调（用户操作或 setComboMode 真正改变模式时触发）。 */
    public interface ComboModeChangeListener {
        void onComboModeChange(boolean comboMode);
    }

    private static final String TAG = "FullKeyboardView";

    // ---- 颜色：对齐 UU 深色键盘风格（custom_1=#111114, bg400=#28282F, brand6=#3A7BFC） ----
    private static final int COLOR_BACKGROUND = 0xFF111114;
    private static final int COLOR_KEY = 0xFF28282F;
    private static final int COLOR_KEY_PRESSED = 0xFF3F3F4A;
    private static final int COLOR_KEY_LATCHED = 0xFF3A7BFC;
    private static final int COLOR_KEY_TEXT = 0xFFE6E6EA;
    private static final int COLOR_KEY_TEXT_PRESSED = 0xFFFFFFFF;
    private static final int COLOR_KEY_TEXT_LATCHED = 0xFF111114;
    private static final int COLOR_MODIFIER_BORDER = 0xFF3A7BFC;
    private static final int COLOR_STATUS_IDLE = 0xFF8C8C96;
    private static final int COLOR_STATUS_ACTIVE = 0xFF9DBBFF;
    private static final int COLOR_CHECKBOX_UNCHECKED = 0xFF9A9AA6;

    // ---- 文案 ----
    private static final String LABEL_COMBO_MODE = "组合键模式";
    private static final String LABEL_TAB_CONTROL = "控制键";
    private static final String LABEL_TAB_NUMBER = "数字键";
    private static final String STATUS_NORMAL_MODE = "普通模式";
    private static final String STATUS_NO_LATCH = "未锁存修饰键";
    private static final String STATUS_PREFIX_LATCHED = "已锁存: ";
    private static final String GLYPH_BACKSPACE = "\u232B"; // ⌫

    // ---- 布局参数 ----
    /** 侧栏（导航簇 / 数字小键盘 + 顶部切换）占总宽度约 26%。 */
    private static final float SIDEBAR_WIDTH_FRACTION = 0.26f;
    /** 侧栏第 1 行（PrtScr / Num）对齐主键盘第 2 行（数字行）；0 表示对齐 F 行。 */
    private static final int SIDEBAR_ROW_OFFSET = 1;
    private static final float HEADER_GAP_DP = 4f;
    private static final float KEY_TEXT_SIZE_SP = 11.5f;
    private static final float TAB_TEXT_SIZE_SP = 11f;
    /** 主键盘行内宽度计算基准：UU fullkeyboard 资源里标准键宽 36dp、标准间距 6dp。 */
    private static final float KEY_WIDTH_UNIT_DP = 36f;
    private static final float KEY_GAP_UNIT_DP = 6f;

    // ---- 头部子 View / 绘制 ----
    private static final int REPEAT_DELAY_MS = 400;
    private static final int REPEAT_INTERVAL_MS = 60;
    private final Handler repeatHandler = new Handler(Looper.getMainLooper());
    private final int touchSlop;
    private final CheckBox comboCheck;
    private final CheckBox repeatCheck;
    private final TextView latchedStatus;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tempRect = new RectF();

    // ---- 键位与布局 ----
    private final List<List<Key>> mainRows = new ArrayList<>(6);
    private final List<Key> mainKeys = new ArrayList<>();
    private final List<Key> controlKeys = new ArrayList<>();
    private final List<Key> numberKeys = new ArrayList<>();
    private final List<Key> latchedModifiers = new ArrayList<>();
    private final RectF controlTabRect = new RectF();
    private final RectF numberTabRect = new RectF();
    private float controlTabTextSize;
    private float controlTabTextScaleX = 1f;
    private float numberTabTextSize;
    private float numberTabTextScaleX = 1f;

    // ---- 状态 ----
    private final SparseArray<PointerState> pointers = new SparseArray<>();
    private final ArrayDeque<PendingKey> pendingEvents = new ArrayDeque<>();
    private boolean flushing;
    private boolean syncingCheckBox;
    private boolean comboMode;
    private boolean numericSidebar;
    private int measuredHeaderHeight;
    private KeyEventListener keyEventListener;
    private ComboModeChangeListener comboModeChangeListener;

    // =====================================================================================
    // 构造 / 公开 API
    // =====================================================================================

    public FullKeyboardView(Context context) {
        this(context, null, false);
    }

    public FullKeyboardView(Context context, AttributeSet attrs) {
        this(context, null, false);
    }

    /**
     * @param context    Context
     * @param listener   按键回调，可后置 setOnKeyEventListener
     * @param comboMode  初始组合键模式；原 App 默认 false，可由集成方从 ViewModel 读取后传入
     */
    public FullKeyboardView(Context context, KeyEventListener listener, boolean comboMode) {
        super(context);
        this.keyEventListener = listener;
        this.comboMode = comboMode;

        setWillNotDraw(false);
        setBackgroundColor(COLOR_BACKGROUND);
        setPadding(dpInt(6f), dpInt(3f), dpInt(6f), dpInt(4f));

        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        // 系统 sans-serif-medium；不存在时回退默认字体
        textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        comboCheck = headerCheck(context, LABEL_COMBO_MODE);
        comboCheck.setChecked(comboMode);
        comboCheck.setOnCheckedChangeListener((buttonView, isChecked) -> {
            // 程序同步勾选状态时不回灌 setComboMode，避免递归
            if (syncingCheckBox || this.comboMode == isChecked) {
                return;
            }
            setComboMode(isChecked);
        });
        addView(comboCheck);

        repeatCheck = headerCheck(context, "长按连发");
        repeatCheck.setChecked(true);
        repeatCheck.setOnCheckedChangeListener((button, enabled) -> {
            if (!enabled) stopRepeats();
        });
        addView(repeatCheck);

        latchedStatus = new TextView(context);
        latchedStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        latchedStatus.setTextColor(COLOR_STATUS_IDLE);
        latchedStatus.setIncludeFontPadding(false);
        latchedStatus.setSingleLine(true);
        latchedStatus.setEllipsize(TextUtils.TruncateAt.END);
        latchedStatus.setGravity(Gravity.CENTER_VERTICAL);
        addView(latchedStatus);

        buildKeyLayout();
        refreshStatus();
    }

    private CheckBox headerCheck(Context context, String label) {
        CheckBox check = new CheckBox(context);
        check.setText(label);
        check.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        check.setTextColor(COLOR_KEY_TEXT);
        check.setIncludeFontPadding(false);
        check.setSingleLine(true);
        check.setEllipsize(TextUtils.TruncateAt.END);
        check.setGravity(Gravity.CENTER_VERTICAL);
        // Material 主题的 CheckBox 默认 minHeight=48dp；这里压到 30dp 以节省键盘高度，
        // 但保留 30dp 是为了让 24dp 左右的按钮图标不被上下裁掉（设成 0 会只剩文字高度）。
        final int checkMinHeight = dpInt(30f);
        check.setMinHeight(checkMinHeight);
        check.setMinimumHeight(checkMinHeight);
        check.setPadding(0, 0, 0, 0);
        check.setButtonTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{COLOR_KEY_LATCHED, COLOR_CHECKBOX_UNCHECKED}));
        return check;
    }

    /** 改用新的发送器前，先通过旧发送器释放已按下的键。 */
    public void setOnKeyEventListener(KeyEventListener listener) {
        if (keyEventListener != listener) releaseAllKeys();
        this.keyEventListener = listener;
    }

    /** 组合键模式切换回调（可选，用于同步原 ViewModel 的 X9.B.f15320b 或弹 Toast）。 */
    public void setOnComboModeChangeListener(ComboModeChangeListener listener) {
        this.comboModeChangeListener = listener;
    }

    public boolean isComboMode() {
        return comboMode;
    }

    /** 是否显示数字小键盘侧栏；默认 false（控制键/导航簇，匹配图二）。 */
    public boolean isNumericSidebar() {
        return numericSidebar;
    }

    /**
     * 程序切换组合键模式。切换时会把当前按住的键与已锁存修饰键全部抬起（发 up），再切换模式，
     * 避免切换瞬间出现远端卡键；不会触发 CheckBox 的递归回调。
     */
    public void setComboMode(boolean enabled) {
        if (comboMode == enabled) {
            syncComboCheck();
            return;
        }
        // 清理当前按住/锁存的键（会排队 up 事件），再切模式
        cancelAllActive();
        comboMode = enabled;
        syncComboCheck();
        refreshStatus();
        invalidate();
        flushEvents();
        ComboModeChangeListener l = comboModeChangeListener;
        if (l != null) {
            try {
                l.onComboModeChange(enabled);
            } catch (RuntimeException e) {
                Log.w(TAG, "onComboModeChange failed", e);
            }
        }
    }

    /**
     * 切换侧栏为数字小键盘（true）或控制键/导航簇（false）。默认 false。
     * 若被隐藏一侧还有手指按着键，会先发该键 up，避免“看不见的按键”一直按住。
     */
    public void setNumericSidebar(boolean number) {
        if (numericSidebar == number) {
            return;
        }
        for (int i = 0; i < pointers.size(); i++) {
            PointerState st = pointers.valueAt(i);
            Key k = st.key;
            if (k != null && k.sidebar && k.numberSide != number) {
                releaseHeldKey(st);
            }
        }
        numericSidebar = number;
        invalidate();
        flushEvents();
    }

    /**
     * 强制释放所有按住的键和锁存的修饰键（发送对应 up 事件）。
     * 适用于页面隐藏、切换键盘 tab、远控断开前等场景；View 脱附/不可见/失焦时也会自动调用。
     */
    public void releaseAllKeys() {
        cancelAllActive();
        flushEvents();
    }

    // =====================================================================================
    // 键位定义
    // =====================================================================================

    private static Key mainKey(String label, int code, float widthUnits, float marginGapUnits) {
        Key k = new Key(label, code, false, false, false);
        k.width = widthUnits;
        k.margin = marginGapUnits;
        return k;
    }

    private static Key modKey(String label, int code, float widthUnits, float marginGapUnits) {
        Key k = new Key(label, code, true, false, false);
        k.width = widthUnits;
        k.margin = marginGapUnits;
        return k;
    }

    private static Key sideKey(String label, int code, boolean numberSide, int row, int col) {
        return sideKey(label, code, numberSide, row, col, 1, 1);
    }

    private static Key sideKey(String label, int code, boolean numberSide, int row, int col,
                               int rowSpan, int colSpan) {
        Key k = new Key(label, code, false, true, numberSide);
        k.row = row;
        k.col = col;
        k.rowSpan = rowSpan;
        k.colSpan = colSpan;
        return k;
    }

    private void addMainRow(Key... keys) {
        List<Key> row = new ArrayList<>(keys.length);
        for (Key k : keys) {
            row.add(k);
            mainKeys.add(k);
        }
        mainRows.add(row);
    }

    private void addSidebarKey(Key k) {
        (k.numberSide ? numberKeys : controlKeys).add(k);
    }

    /**
     * 键位宽度/间距取自 UU fullkeyboard/win_full_keyboard_main.json：
     * 普通键 1.0、Backspace 1.8889、Tab 1.5556、\ 1.3333、Caps 2.1111、Enter 1.9444、
     * Shift 2.6111、Ctrl/Win/Alt/Menu 1.2222、Space 7.38；相邻间距 1（=6dp），
     * F 行组间额外间距 5.1117（=30.67dp）。每行按总宽度归一化铺满主键区。
     */
    private void buildKeyLayout() {
        mainRows.clear();
        mainKeys.clear();
        controlKeys.clear();
        numberKeys.clear();

        // 第 1 行：Esc + F1..F12（F 行右侧留给“控制键/数字键”切换）
        addMainRow(
                mainKey("Esc", KeyEvent.KEYCODE_ESCAPE, 1f, 0f),
                mainKey("F1", KeyEvent.KEYCODE_F1, 1f, 5.1117f),
                mainKey("F2", KeyEvent.KEYCODE_F2, 1f, 1f),
                mainKey("F3", KeyEvent.KEYCODE_F3, 1f, 1f),
                mainKey("F4", KeyEvent.KEYCODE_F4, 1f, 1f),
                mainKey("F5", KeyEvent.KEYCODE_F5, 1f, 5.1117f),
                mainKey("F6", KeyEvent.KEYCODE_F6, 1f, 1f),
                mainKey("F7", KeyEvent.KEYCODE_F7, 1f, 1f),
                mainKey("F8", KeyEvent.KEYCODE_F8, 1f, 1f),
                mainKey("F9", KeyEvent.KEYCODE_F9, 1f, 5.1117f),
                mainKey("F10", KeyEvent.KEYCODE_F10, 1f, 1f),
                mainKey("F11", KeyEvent.KEYCODE_F11, 1f, 1f),
                mainKey("F12", KeyEvent.KEYCODE_F12, 1f, 1f)
        );

        // 第 2 行：` 1..0 - = Backspace
        addMainRow(
                mainKey("`", KeyEvent.KEYCODE_GRAVE, 1f, 0f),
                mainKey("1", KeyEvent.KEYCODE_1, 1f, 1f),
                mainKey("2", KeyEvent.KEYCODE_2, 1f, 1f),
                mainKey("3", KeyEvent.KEYCODE_3, 1f, 1f),
                mainKey("4", KeyEvent.KEYCODE_4, 1f, 1f),
                mainKey("5", KeyEvent.KEYCODE_5, 1f, 1f),
                mainKey("6", KeyEvent.KEYCODE_6, 1f, 1f),
                mainKey("7", KeyEvent.KEYCODE_7, 1f, 1f),
                mainKey("8", KeyEvent.KEYCODE_8, 1f, 1f),
                mainKey("9", KeyEvent.KEYCODE_9, 1f, 1f),
                mainKey("0", KeyEvent.KEYCODE_0, 1f, 1f),
                mainKey("-", KeyEvent.KEYCODE_MINUS, 1f, 1f),
                mainKey("=", KeyEvent.KEYCODE_EQUALS, 1f, 1f),
                mainKey(GLYPH_BACKSPACE, KeyEvent.KEYCODE_DEL, 1.8889f, 1f)
        );

        // 第 3 行：Tab + QWERTY + [ ] \
        addMainRow(
                mainKey("Tab", KeyEvent.KEYCODE_TAB, 1.5556f, 0f),
                mainKey("Q", KeyEvent.KEYCODE_Q, 1f, 1f),
                mainKey("W", KeyEvent.KEYCODE_W, 1f, 1f),
                mainKey("E", KeyEvent.KEYCODE_E, 1f, 1f),
                mainKey("R", KeyEvent.KEYCODE_R, 1f, 1f),
                mainKey("T", KeyEvent.KEYCODE_T, 1f, 1f),
                mainKey("Y", KeyEvent.KEYCODE_Y, 1f, 1f),
                mainKey("U", KeyEvent.KEYCODE_U, 1f, 1f),
                mainKey("I", KeyEvent.KEYCODE_I, 1f, 1f),
                mainKey("O", KeyEvent.KEYCODE_O, 1f, 1f),
                mainKey("P", KeyEvent.KEYCODE_P, 1f, 1f),
                mainKey("[", KeyEvent.KEYCODE_LEFT_BRACKET, 1f, 1f),
                mainKey("]", KeyEvent.KEYCODE_RIGHT_BRACKET, 1f, 1f),
                mainKey("\\", KeyEvent.KEYCODE_BACKSLASH, 1.3333f, 1f)
        );

        // 第 4 行：Caps + ASDF + ; ' + Enter
        addMainRow(
                mainKey("Caps", KeyEvent.KEYCODE_CAPS_LOCK, 2.1111f, 0f),
                mainKey("A", KeyEvent.KEYCODE_A, 1f, 1f),
                mainKey("S", KeyEvent.KEYCODE_S, 1f, 1f),
                mainKey("D", KeyEvent.KEYCODE_D, 1f, 1f),
                mainKey("F", KeyEvent.KEYCODE_F, 1f, 1f),
                mainKey("G", KeyEvent.KEYCODE_G, 1f, 1f),
                mainKey("H", KeyEvent.KEYCODE_H, 1f, 1f),
                mainKey("J", KeyEvent.KEYCODE_J, 1f, 1f),
                mainKey("K", KeyEvent.KEYCODE_K, 1f, 1f),
                mainKey("L", KeyEvent.KEYCODE_L, 1f, 1f),
                mainKey(";", KeyEvent.KEYCODE_SEMICOLON, 1f, 1f),
                mainKey("'", KeyEvent.KEYCODE_APOSTROPHE, 1f, 1f),
                mainKey("Enter", KeyEvent.KEYCODE_ENTER, 1.9444f, 1f)
        );

        // 第 5 行：Shift + ZXCV + , . / + 右 Shift（图二标签同为 Shift）
        addMainRow(
                modKey("Shift", KeyEvent.KEYCODE_SHIFT_LEFT, 2.6111f, 0f),
                mainKey("Z", KeyEvent.KEYCODE_Z, 1f, 1f),
                mainKey("X", KeyEvent.KEYCODE_X, 1f, 1f),
                mainKey("C", KeyEvent.KEYCODE_C, 1f, 1f),
                mainKey("V", KeyEvent.KEYCODE_V, 1f, 1f),
                mainKey("B", KeyEvent.KEYCODE_B, 1f, 1f),
                mainKey("N", KeyEvent.KEYCODE_N, 1f, 1f),
                mainKey("M", KeyEvent.KEYCODE_M, 1f, 1f),
                mainKey(",", KeyEvent.KEYCODE_COMMA, 1f, 1f),
                mainKey(".", KeyEvent.KEYCODE_PERIOD, 1f, 1f),
                mainKey("/", KeyEvent.KEYCODE_SLASH, 1f, 1f),
                modKey("Shift", KeyEvent.KEYCODE_SHIFT_RIGHT, 2.6111f, 1f)
        );

        // 第 6 行：Ctrl Win Alt Space Alt Win Menu Ctrl（右侧仍发送右修饰键码）
        addMainRow(
                modKey("Ctrl", KeyEvent.KEYCODE_CTRL_LEFT, 1.2222f, 0f),
                modKey("Win", KeyEvent.KEYCODE_META_LEFT, 1.2222f, 1f),
                modKey("Alt", KeyEvent.KEYCODE_ALT_LEFT, 1.2222f, 1f),
                mainKey("Space", KeyEvent.KEYCODE_SPACE, 7.38f, 1f),
                modKey("Alt", KeyEvent.KEYCODE_ALT_RIGHT, 1.2222f, 1f),
                modKey("Win", KeyEvent.KEYCODE_META_RIGHT, 1.2222f, 1f),
                mainKey("Menu", KeyEvent.KEYCODE_MENU, 1.2222f, 1f),
                modKey("Ctrl", KeyEvent.KEYCODE_CTRL_RIGHT, 1.2222f, 1f)
        );

        // 侧栏·控制键面（3 列 × 5 行；第 4 行只放 ↑，第 5 行 ←↓→）
        addSidebarKey(sideKey("PrtSc", KeyEvent.KEYCODE_SYSRQ, false, 0, 0));
        addSidebarKey(sideKey("Scroll", KeyEvent.KEYCODE_SCROLL_LOCK, false, 0, 1));
        addSidebarKey(sideKey("Pause", KeyEvent.KEYCODE_BREAK, false, 0, 2));
        addSidebarKey(sideKey("Ins", KeyEvent.KEYCODE_INSERT, false, 1, 0));
        addSidebarKey(sideKey("Home", KeyEvent.KEYCODE_MOVE_HOME, false, 1, 1));
        addSidebarKey(sideKey("PgUp", KeyEvent.KEYCODE_PAGE_UP, false, 1, 2));
        addSidebarKey(sideKey("Del", KeyEvent.KEYCODE_FORWARD_DEL, false, 2, 0));
        addSidebarKey(sideKey("End", KeyEvent.KEYCODE_MOVE_END, false, 2, 1));
        addSidebarKey(sideKey("PgDn", KeyEvent.KEYCODE_PAGE_DOWN, false, 2, 2));
        addSidebarKey(sideKey("\u2191", KeyEvent.KEYCODE_DPAD_UP, false, 3, 1));
        addSidebarKey(sideKey("\u2190", KeyEvent.KEYCODE_DPAD_LEFT, false, 4, 0));
        addSidebarKey(sideKey("\u2193", KeyEvent.KEYCODE_DPAD_DOWN, false, 4, 1));
        addSidebarKey(sideKey("\u2192", KeyEvent.KEYCODE_DPAD_RIGHT, false, 4, 2));

        // 侧栏·数字键面（4 列 × 5 行；+ 跨 2 行，⏎ 跨 2 行，0 跨 2 列）
        addSidebarKey(sideKey("Num", KeyEvent.KEYCODE_NUM_LOCK, true, 0, 0));
        addSidebarKey(sideKey("/", KeyEvent.KEYCODE_NUMPAD_DIVIDE, true, 0, 1));
        addSidebarKey(sideKey("*", KeyEvent.KEYCODE_NUMPAD_MULTIPLY, true, 0, 2));
        addSidebarKey(sideKey("-", KeyEvent.KEYCODE_NUMPAD_SUBTRACT, true, 0, 3));
        addSidebarKey(sideKey("7", KeyEvent.KEYCODE_NUMPAD_7, true, 1, 0));
        addSidebarKey(sideKey("8", KeyEvent.KEYCODE_NUMPAD_8, true, 1, 1));
        addSidebarKey(sideKey("9", KeyEvent.KEYCODE_NUMPAD_9, true, 1, 2));
        addSidebarKey(sideKey("+", KeyEvent.KEYCODE_NUMPAD_ADD, true, 1, 3, 2, 1));
        addSidebarKey(sideKey("4", KeyEvent.KEYCODE_NUMPAD_4, true, 2, 0));
        addSidebarKey(sideKey("5", KeyEvent.KEYCODE_NUMPAD_5, true, 2, 1));
        addSidebarKey(sideKey("6", KeyEvent.KEYCODE_NUMPAD_6, true, 2, 2));
        addSidebarKey(sideKey("1", KeyEvent.KEYCODE_NUMPAD_1, true, 3, 0));
        addSidebarKey(sideKey("2", KeyEvent.KEYCODE_NUMPAD_2, true, 3, 1));
        addSidebarKey(sideKey("3", KeyEvent.KEYCODE_NUMPAD_3, true, 3, 2));
        addSidebarKey(sideKey("Enter", KeyEvent.KEYCODE_NUMPAD_ENTER, true, 3, 3, 2, 1));
        addSidebarKey(sideKey("0", KeyEvent.KEYCODE_NUMPAD_0, true, 4, 0, 1, 2));
        addSidebarKey(sideKey(".", KeyEvent.KEYCODE_NUMPAD_DOT, true, 4, 2));
    }

    // =====================================================================================
    // 测量与布局
    // =====================================================================================

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int widthMode = MeasureSpec.getMode(widthMeasureSpec);
        final int heightMode = MeasureSpec.getMode(heightMeasureSpec);
        final int widthSize = MeasureSpec.getSize(widthMeasureSpec);
        final int heightSize = MeasureSpec.getSize(heightMeasureSpec);

        final int width;
        if (widthMode == MeasureSpec.EXACTLY) {
            width = widthSize;
        } else {
            final int desiredWidth = dpInt(720f);
            width = widthMode == MeasureSpec.AT_MOST ? Math.min(desiredWidth, widthSize) : desiredWidth;
        }
        final int availW = Math.max(0, width - getPaddingLeft() - getPaddingRight());

        // 先按自然高度量一次头部，用来算默认高度（wrap_content 时）
        comboCheck.measure(
                MeasureSpec.makeMeasureSpec(availW, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        latchedStatus.measure(
                MeasureSpec.makeMeasureSpec(availW, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int naturalHeaderH = Math.max(comboCheck.getMeasuredHeight(), latchedStatus.getMeasuredHeight());
        if (naturalHeaderH <= 0) {
            naturalHeaderH = dpInt(24f);
        }

        final int headerGap = dpInt(HEADER_GAP_DP);
        final int desiredHeight = getPaddingTop() + naturalHeaderH + headerGap
                + 6 * dpInt(30f) + 5 * dpInt(4f) + getPaddingBottom();

        final int height;
        if (heightMode == MeasureSpec.EXACTLY) {
            height = heightSize;
        } else if (heightMode == MeasureSpec.AT_MOST) {
            height = Math.min(desiredHeight, heightSize);
        } else {
            height = desiredHeight;
        }

        // 极矮高度下压缩头部，把空间留给 6 行按键（常规 200dp 高度不会触发）
        int headerH = naturalHeaderH;
        if (height > 0) {
            final int maxHeaderH = Math.max(dpInt(20f), Math.round(height * 0.24f));
            if (headerH > maxHeaderH) {
                headerH = maxHeaderH;
            }
        }

        // 按最终头部高度重新量头部子 View
        comboCheck.measure(
                MeasureSpec.makeMeasureSpec(availW, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(headerH, MeasureSpec.EXACTLY));
        final int checkW = comboCheck.getMeasuredWidth();
        repeatCheck.measure(
                MeasureSpec.makeMeasureSpec(Math.max(0, availW - checkW - dpInt(8f)), MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(headerH, MeasureSpec.EXACTLY));
        final int statusW = Math.max(0, availW - checkW - repeatCheck.getMeasuredWidth() - dpInt(16f));
        latchedStatus.measure(
                MeasureSpec.makeMeasureSpec(statusW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(headerH, MeasureSpec.EXACTLY));

        measuredHeaderHeight = headerH;
        setMeasuredDimension(width, Math.max(height, 0));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        final int width = r - l;
        final int height = b - t;
        final int left = getPaddingLeft();
        final int right = Math.max(left, width - getPaddingRight());
        final int top = getPaddingTop();
        final int bottom = Math.max(top, height - getPaddingBottom());

        final int availH = bottom - top;
        final int headerH = Math.max(0, Math.min(measuredHeaderHeight, availH));
        final int headerGap = Math.min(dpInt(HEADER_GAP_DP), Math.max(0, availH - headerH));

        // 头部：组合键、长按连发、锁存状态。
        final int checkRight = Math.min(right, left + comboCheck.getMeasuredWidth());
        comboCheck.layout(left, top, checkRight, top + headerH);
        final int repeatLeft = Math.min(right, checkRight + dpInt(8f));
        final int repeatRight = Math.min(right, repeatLeft + repeatCheck.getMeasuredWidth());
        repeatCheck.layout(repeatLeft, top, repeatRight, top + headerH);
        final int statusLeft = Math.min(right, repeatRight + dpInt(8f));
        latchedStatus.layout(statusLeft, top, right, top + headerH);

        final float gridLeft = left;
        final float gridRight = right;
        final float gridTop = top + headerH + headerGap;
        final float gridW = gridRight - gridLeft;
        final float gridH = bottom - gridTop;

        if (gridW <= 0f || gridH <= 0f) {
            // 键盘被收起（ViewPager 高度置 0 / 页面塌缩）或空间不足：释放所有按住与锁存，
            // 防止远端修饰键一直保持按下。
            clearKeyRects();
            releaseAllKeys();
            return;
        }

        // 主键区 74% / 侧栏 26%，中间留一条窄缝
        final float mainNavGap = clamp(gridW * 0.012f, dp(3f), dp(8f));
        final float navW = Math.max(0f, (gridW - mainNavGap) * SIDEBAR_WIDTH_FRACTION);
        final float mainW = Math.max(0f, gridW - mainNavGap - navW);
        final float navLeft = gridLeft + mainW + mainNavGap;

        // 6 行等高；间距随高度自适应，200dp 高度时约 4dp
        final float rowGap = clamp(gridH * 0.025f, dp(2f), dp(6f));
        final float rowH = Math.max(0f, (gridH - 5f * rowGap) / 6f);

        for (int i = 0; i < mainRows.size(); i++) {
            layoutMainRow(mainRows.get(i), gridLeft, mainW, gridTop + i * (rowH + rowGap), rowH);
        }

        // 侧栏顶部 F 行高度的“控制键 / 数字键”切换（两个分段按钮）
        final float tabGap = clamp(navW * 0.03f, dp(2f), dp(4f));
        final float tabW = Math.max(0f, (navW - tabGap) / 2f);
        controlTabRect.set(navLeft, gridTop, navLeft + tabW, gridTop + rowH);
        numberTabRect.set(navLeft + tabW + tabGap, gridTop, navLeft + 2f * tabW + tabGap, gridTop + rowH);

        // 两页侧栏都提前排好，切换时只换 active 列表
        layoutSidebarSegment(controlKeys, 3, navLeft, navW, gridTop, rowH, rowGap);
        layoutSidebarSegment(numberKeys, 4, navLeft, navW, gridTop, rowH, rowGap);

        // 按键文字自适应（11~12sp 起步，放不下时缩小并最多做有限水平压缩）
        for (Key k : mainKeys) {
            fitKeyText(k);
        }
        for (Key k : controlKeys) {
            fitKeyText(k);
        }
        for (Key k : numberKeys) {
            fitKeyText(k);
        }
        fitTabText(controlTabRect, LABEL_TAB_CONTROL, true);
        fitTabText(numberTabRect, LABEL_TAB_NUMBER, false);
    }

    private void layoutMainRow(List<Key> row, float startX, float totalWidth, float top, float rowH) {
        float rowTotal = 0f;
        for (Key k : row) {
            rowTotal += k.width * KEY_WIDTH_UNIT_DP + k.margin * KEY_GAP_UNIT_DP;
        }
        if (rowTotal <= 0f || totalWidth <= 0f || rowH <= 0f) {
            for (Key k : row) {
                k.rect.setEmpty();
            }
            return;
        }
        final float scale = totalWidth / rowTotal;
        float x = startX;
        for (Key k : row) {
            x += k.margin * KEY_GAP_UNIT_DP * scale;
            final float w = k.width * KEY_WIDTH_UNIT_DP * scale;
            k.rect.set(x, top, x + w, top + rowH);
            x += w;
        }
    }

    private void layoutSidebarSegment(List<Key> keys, int columns, float navLeft, float navW,
                                      float gridTop, float rowH, float rowGap) {
        if (columns <= 0 || keys.isEmpty()) {
            return;
        }
        final float colGap = columns >= 4
                ? clamp(navW * 0.025f, dp(2f), dp(4f))
                : clamp(navW * 0.035f, dp(2f), dp(6f));
        final float keyW = Math.max(0f, (navW - (columns - 1) * colGap) / columns);
        for (Key k : keys) {
            final float x = navLeft + k.col * (keyW + colGap);
            // 侧栏第 1 行与主键盘数字行对齐（SIDEBAR_ROW_OFFSET=1），最后一行与 Ctrl 行对齐
            final float y = gridTop + (k.row + SIDEBAR_ROW_OFFSET) * (rowH + rowGap);
            final float w = k.colSpan * keyW + (k.colSpan - 1) * colGap;
            final float h = k.rowSpan * rowH + (k.rowSpan - 1) * rowGap;
            k.rect.set(x, y, x + w, y + h);
        }
    }

    private void clearKeyRects() {
        clearKeyRects(mainKeys);
        clearKeyRects(controlKeys);
        clearKeyRects(numberKeys);
        controlTabRect.setEmpty();
        numberTabRect.setEmpty();
        controlTabTextSize = 0f;
        numberTabTextSize = 0f;
    }

    private void clearKeyRects(List<Key> keys) {
        for (Key k : keys) {
            k.rect.setEmpty();
            k.textSizePx = 0f;
        }
    }

    private void fitTabText(RectF rect, String label, boolean controlTab) {
        final float w = rect.width();
        final float h = rect.height();
        if (w <= 0f || h <= 0f) {
            if (controlTab) {
                controlTabTextSize = 0f;
            } else {
                numberTabTextSize = 0f;
            }
            return;
        }
        final float[] fit = fitText(label, w, h, sp(TAB_TEXT_SIZE_SP),
                Math.min(dp(4f), w * 0.10f), Math.min(dp(2f), h * 0.20f));
        if (controlTab) {
            controlTabTextSize = fit[0];
            controlTabTextScaleX = fit[1];
        } else {
            numberTabTextSize = fit[0];
            numberTabTextScaleX = fit[1];
        }
    }

    private void fitKeyText(Key k) {
        final float w = k.rect.width();
        final float h = k.rect.height();
        if (w <= 0f || h <= 0f) {
            k.textSizePx = 0f;
            k.textScaleX = 1f;
            return;
        }
        final float[] fit = fitText(k.label, w, h, sp(KEY_TEXT_SIZE_SP),
                Math.min(dp(4f), w * 0.12f), Math.min(dp(2f), h * 0.12f));
        k.textSizePx = fit[0];
        k.textScaleX = fit[1];
    }

    /**
     * 计算能放进 rect 的字号与水平压缩系数。
     * 高度限制优先（避免上下截断）；宽度不够先缩字号，缩到基准的 62% 后最多再水平压缩到 50%。
     *
     * @return 长度为 2 的数组：[0]=textSizePx，[1]=textScaleX
     */
    private float[] fitText(String label, float w, float h, float baseSizePx,
                            float hPadPx, float vPadPx) {
        final float[] out = new float[]{0f, 1f};
        if (label == null || label.isEmpty() || w <= 0f || h <= 0f) {
            return out;
        }
        final float maxW = Math.max(1f, w - hPadPx * 2f);
        final float maxH = Math.max(1f, h - vPadPx * 2f);

        textPaint.setTextScaleX(1f);
        textPaint.setTextSize(baseSizePx);
        final Paint.FontMetrics fm = textPaint.getFontMetrics();
        final float lineH = fm.descent - fm.ascent;
        final float textW = textPaint.measureText(label);
        if (lineH <= 0f || textW <= 0f) {
            return out;
        }

        // 先受高度限制（文字不能让上下边贴死）
        float sizeByHeight = Math.min(baseSizePx, baseSizePx * maxH / lineH);
        float size = sizeByHeight;
        // 宽度不足时缩字号，但至少保留 sizeByHeight 与 62% 基准中较小的那个
        if (textW * (sizeByHeight / baseSizePx) > maxW) {
            final float sizeByWidth = baseSizePx * maxW / textW;
            final float floor = Math.min(baseSizePx * 0.62f, sizeByHeight);
            size = Math.max(floor, Math.min(sizeByHeight, sizeByWidth));
        }
        size = Math.max(1f, size);

        // 若仍放不下，再做水平压缩（最低 50%）
        float scaleX = 1f;
        textPaint.setTextSize(size);
        textPaint.setTextScaleX(1f);
        final float widthAtSize = textPaint.measureText(label);
        if (widthAtSize > maxW) {
            scaleX = clamp(maxW / widthAtSize, 0.5f, 1f);
        }
        textPaint.setTextScaleX(1f);

        out[0] = size;
        out[1] = scaleX;
        return out;
    }

    // =====================================================================================
    // 绘制
    // =====================================================================================

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        for (Key k : mainKeys) {
            drawKey(canvas, k);
        }

        // 侧栏顶部切换：当前选中的一侧用 brand6 高亮
        drawTab(canvas, controlTabRect, LABEL_TAB_CONTROL, !numericSidebar,
                controlTabTextSize, controlTabTextScaleX);
        drawTab(canvas, numberTabRect, LABEL_TAB_NUMBER, numericSidebar,
                numberTabTextSize, numberTabTextScaleX);

        final List<Key> sidebarKeys = numericSidebar ? numberKeys : controlKeys;
        for (Key k : sidebarKeys) {
            drawKey(canvas, k);
        }
    }

    private void drawKey(Canvas canvas, Key k) {
        final RectF r = k.rect;
        if (r.width() <= 0f || r.height() <= 0f) {
            return;
        }
        final boolean latched = k.latched;
        final boolean pressed = k.pressed;
        fillPaint.setColor(latched ? COLOR_KEY_LATCHED : (pressed ? COLOR_KEY_PRESSED : COLOR_KEY));
        final float radius = Math.min(dp(6f), Math.min(r.width(), r.height()) * 0.25f);
        canvas.drawRoundRect(r, radius, radius, fillPaint);

        // 组合键模式下给可锁存修饰键描边，提示它们可以锁存
        if (comboMode && k.modifier && !latched) {
            strokePaint.setColor(COLOR_MODIFIER_BORDER);
            strokePaint.setStrokeWidth(Math.max(dp(1f), dp(1.2f)));
            final float inset = strokePaint.getStrokeWidth() * 0.5f;
            tempRect.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset);
            canvas.drawRoundRect(tempRect, Math.max(0f, radius - inset), Math.max(0f, radius - inset),
                    strokePaint);
        }

        if (k.textSizePx > 0f) {
            textPaint.setColor(latched ? COLOR_KEY_TEXT_LATCHED
                    : (pressed ? COLOR_KEY_TEXT_PRESSED : COLOR_KEY_TEXT));
            textPaint.setTextSize(k.textSizePx);
            textPaint.setTextScaleX(k.textScaleX);
            final Paint.FontMetrics fm = textPaint.getFontMetrics();
            final float baseline = r.centerY() - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(k.label, r.centerX(), baseline, textPaint);
        }
    }

    private void drawTab(Canvas canvas, RectF r, String label, boolean selected,
                         float textSizePx, float scaleX) {
        if (r.width() <= 0f || r.height() <= 0f) {
            return;
        }
        fillPaint.setColor(selected ? COLOR_KEY_LATCHED : COLOR_KEY);
        final float radius = Math.min(dp(7f), Math.min(r.width(), r.height()) * 0.30f);
        canvas.drawRoundRect(r, radius, radius, fillPaint);
        if (textSizePx > 0f) {
            textPaint.setColor(selected ? COLOR_KEY_TEXT_LATCHED : COLOR_KEY_TEXT);
            textPaint.setTextSize(textSizePx);
            textPaint.setTextScaleX(scaleX);
            final Paint.FontMetrics fm = textPaint.getFontMetrics();
            final float baseline = r.centerY() - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(label, r.centerX(), baseline, textPaint);
        }
    }

    // =====================================================================================
    // 触摸状态机
    // =====================================================================================

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final int action = event.getActionMasked();
        boolean handled = false;
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                if (pointers.size() != 0) cancelAllActive();
                handled = handlePointerDown(event, event.getActionIndex());
                if (handled) {
                    requestParentDisallowIntercept(true);
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                // 多指：第二指落在按键/切换上照常处理；落在空白处也继续接收本手势
                handlePointerDown(event, event.getActionIndex());
                handled = true;
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                handleMove(event);
                handled = true;
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                handlePointerUp(event.getPointerId(event.getActionIndex()));
                if (action == MotionEvent.ACTION_UP) {
                    requestParentDisallowIntercept(false);
                }
                handled = true;
                break;
            }
            case MotionEvent.ACTION_CANCEL: {
                // 父布局（例如 ViewPager）接管/手势取消：所有按住的键与锁存修饰键全部抬起
                cancelAllActive();
                requestParentDisallowIntercept(false);
                handled = true;
                break;
            }
            default:
                break;
        }
        flushEvents();
        return handled;
    }

    private boolean handlePointerDown(MotionEvent event, int index) {
        final float x = event.getX(index);
        final float y = event.getY(index);

        final int tab = tabAt(x, y);
        if (tab >= 0) {
            setNumericSidebar(tab == 1);
            return true;
        }

        final Key key = keyAt(x, y);
        if (key == null) {
            return false;
        }
        final int pointerId = event.getPointerId(index);
        if (pressKey(key, pointerId)) {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }
        // 即使第二次手指落在已按住的同一个按住键上被忽略，也算命中了键盘，消费事件
        return true;
    }

    private void handleMove(MotionEvent event) {
        final int pointerCount = event.getPointerCount();
        for (int i = 0; i < pointerCount; i++) {
            final int pointerId = event.getPointerId(i);
            final PointerState st = pointers.get(pointerId);
            if (st == null || st.key == null) {
                continue;
            }
            final Key k = st.key;
            // 小键位允许轻微抖动；滑入另一按键仍立即释放，不能串键。
            float x = event.getX(i), y = event.getY(i);
            if (k.rect.contains(x, y)) continue;
            tempRect.set(k.rect);
            tempRect.inset(-touchSlop, -touchSlop);
            if (!tempRect.contains(x, y) || keyAt(x, y) != null || tabAt(x, y) >= 0) {
                // 手指滑出按键：按抬起处理 —— 普通键发 up（组合键模式下随后清锁存）；
                // 组合键模式下已锁存的修饰键保留锁存，只恢复按压视觉。
                releaseHeldKey(st);
            }
        }
    }

    private void handlePointerUp(int pointerId) {
        final PointerState st = pointers.get(pointerId);
        if (st == null) {
            return;
        }
        pointers.remove(pointerId);
        releaseHeldKey(st);
    }

    /**
     * 按下按键（返回是否真的产生了状态/事件；重复按住同一按住键时返回 false）。
     */
    private boolean pressKey(Key k, int pointerId) {
        if (isShortcutModifier(k)) stopRepeats();
        if (comboMode && k.modifier) {
            // 组合键模式下的 Ctrl/Shift/Alt/Win：按下即切换锁存并立刻发 down/up
            final PointerState st = new PointerState(k, false, true);
            if (k.latched) {
                removeLatch(k);
                enqueue(k.code, false);
            } else {
                addLatch(k);
                enqueue(k.code, true);
            }
            k.touchCount++;
            k.pressed = true;
            pointers.put(pointerId, st);
            refreshStatus();
            invalidate();
            return true;
        }

        // 普通按住键（含普通模式下的修饰键）：已经有别的指头按着时忽略，避免重复 down
        if (k.holdOwner != -1) {
            return false;
        }
        final PointerState st = new PointerState(k, true, false);
        k.holdOwner = pointerId;
        k.touchCount++;
        k.pressed = true;
        pointers.put(pointerId, st);
        enqueue(k.code, true);
        if (repeatCheck.isChecked() && repeatable(k) && !hasShortcutModifier()) {
            st.repeat = () -> repeat(st);
            repeatHandler.postDelayed(st.repeat, REPEAT_DELAY_MS);
        }
        invalidate();
        return true;
    }

    private static boolean repeatable(Key k) {
        if (k.modifier) return false;
        switch (k.code) {
            case KeyEvent.KEYCODE_CAPS_LOCK:
            case KeyEvent.KEYCODE_SCROLL_LOCK:
            case KeyEvent.KEYCODE_NUM_LOCK:
            case KeyEvent.KEYCODE_INSERT:
            case KeyEvent.KEYCODE_SYSRQ:
            case KeyEvent.KEYCODE_BREAK:
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_ESCAPE:
                return false;
            default:
                return k.code < KeyEvent.KEYCODE_F1 || k.code > KeyEvent.KEYCODE_F12;
        }
    }

    private static boolean isShortcutModifier(Key key) {
        return key.modifier && key.code != KeyEvent.KEYCODE_SHIFT_LEFT
                && key.code != KeyEvent.KEYCODE_SHIFT_RIGHT;
    }

    private boolean hasShortcutModifier() {
        for (Key key : mainKeys) {
            if ((key.pressed || key.latched) && isShortcutModifier(key)) return true;
        }
        return false;
    }

    private void repeat(PointerState state) {
        if (state.repeat == null || !state.downSent || state.key == null) return;
        if (!isEnabled() || getVisibility() != VISIBLE || (isAttachedToWindow() && !isShown())) {
            releaseAllKeys();
            return;
        }
        // UU 对 kbd_press / kbd_release 成对计数。每次先抬再按，保留最后一次按下，
        // 不能走 releaseHeldKey，否则会清除锁存的 Shift 和多指状态。
        int code = state.key.code;
        enqueue(code, false);
        enqueue(code, true);
        flushEvents();
        // 派发回调可能同步切页、松键或关闭连发。主线程繁忙时不补发积压事件。
        if (state.repeat != null) repeatHandler.postDelayed(state.repeat, REPEAT_INTERVAL_MS);
    }

    private void stopRepeat(PointerState state) {
        if (state.repeat != null) {
            repeatHandler.removeCallbacks(state.repeat);
            state.repeat = null;
        }
    }

    private void stopRepeats() {
        for (int i = 0; i < pointers.size(); i++) stopRepeat(pointers.valueAt(i));
    }

    /**
     * 结束一个指针对当前键的按住/锁存点击。
     * <ul>
     *   <li>锁存修饰键：抬手不解除锁存，仅恢复视觉；</li>
     *   <li>按住键：先发该键 up，再在组合键模式下清掉所有锁存修饰键（发 up）。</li>
     * </ul>
     */
    private void releaseHeldKey(PointerState st) {
        final Key k = st.key;
        if (k == null) {
            return;
        }
        stopRepeat(st);
        st.key = null;

        if (st.latchToggle) {
            st.latchToggle = false;
            k.touchCount = Math.max(0, k.touchCount - 1);
            k.pressed = k.touchCount > 0;
            invalidate();
            return;
        }

        if (st.downSent) {
            st.downSent = false;
            // 顺序要求：先普通键 up，再清锁存（mods up）
            enqueue(k.code, false);
            k.holdOwner = -1;
            k.touchCount = Math.max(0, k.touchCount - 1);
            k.pressed = k.touchCount > 0;
            if (comboMode) {
                clearLatches();
            }
            invalidate();
        }
    }

    /**
     * 取消当前所有触摸状态：按住键全部发 up，锁存修饰键全部发 up 并清状态。
     * 顺序：先按住键 up（含普通模式修饰键），再锁存修饰键 up。
     */
    private void cancelAllActive() {
        stopRepeats();
        for (int i = 0; i < pointers.size(); i++) {
            final PointerState st = pointers.valueAt(i);
            final Key k = st.key;
            if (k != null && st.downSent && !st.latchToggle) {
                st.downSent = false;
                enqueue(k.code, false);
            }
        }
        pointers.clear();
        clearLatches();
        resetKeyStates();
        invalidate();
    }

    private void addLatch(Key k) {
        k.latched = true;
        if (!latchedModifiers.contains(k)) {
            latchedModifiers.add(k);
        }
    }

    private void removeLatch(Key k) {
        k.latched = false;
        latchedModifiers.remove(k);
    }

    /** 清除所有锁存修饰键并按锁存顺序发送 up。不负责普通键的 up（调用方先处理）。 */
    private void clearLatches() {
        if (latchedModifiers.isEmpty()) {
            return;
        }
        for (int i = 0; i < latchedModifiers.size(); i++) {
            final Key k = latchedModifiers.get(i);
            k.latched = false;
            k.pressed = false;
            enqueue(k.code, false);
        }
        latchedModifiers.clear();
        refreshStatus();
        invalidate();
    }

    private void resetKeyStates() {
        resetKeyStates(mainKeys);
        resetKeyStates(controlKeys);
        resetKeyStates(numberKeys);
        latchedModifiers.clear();
    }

    private void resetKeyStates(List<Key> keys) {
        for (Key k : keys) {
            k.latched = false;
            k.pressed = false;
            k.touchCount = 0;
            k.holdOwner = -1;
        }
    }

    private int tabAt(float x, float y) {
        if (controlTabRect.contains(x, y)) {
            return 0;
        }
        if (numberTabRect.contains(x, y)) {
            return 1;
        }
        return -1;
    }

    private Key keyAt(float x, float y) {
        for (Key k : mainKeys) {
            if (k.rect.contains(x, y)) {
                return k;
            }
        }
        final List<Key> sidebarKeys = numericSidebar ? numberKeys : controlKeys;
        for (Key k : sidebarKeys) {
            if (k.rect.contains(x, y)) {
                return k;
            }
        }
        return null;
    }

    // =====================================================================================
    // 事件队列（保证重入一致）
    // =====================================================================================

    private void enqueue(int code, boolean down) {
        pendingEvents.addLast(new PendingKey(code, down));
    }

    /**
     * 派发队列中的按键事件。回调里若再次调用本 View 的 setComboMode / releaseAllKeys 等，
     * 新事件只会追加到队列，由当前循环按顺序派发，不会打乱状态转换。
     */
    private void flushEvents() {
        if (flushing) {
            return;
        }
        flushing = true;
        try {
            while (!pendingEvents.isEmpty()) {
                final PendingKey ev = pendingEvents.pollFirst();
                if (ev == null) {
                    break;
                }
                final KeyEventListener l = keyEventListener;
                if (l == null) {
                    continue;
                }
                try {
                    l.onKey(ev.code, ev.down);
                } catch (RuntimeException e) {
                    // 单个回调异常不应让键盘卡在中间状态；记录后继续派发后续事件
                    Log.w(TAG, "onKey failed, code=" + ev.code + " down=" + ev.down, e);
                }
            }
        } finally {
            flushing = false;
        }
    }

    // =====================================================================================
    // 状态/生命周期
    // =====================================================================================

    private void syncComboCheck() {
        syncingCheckBox = true;
        try {
            if (comboCheck.isChecked() != comboMode) {
                comboCheck.setChecked(comboMode);
            }
        } finally {
            syncingCheckBox = false;
        }
    }

    /** 刷新顶部“锁存状态”文本（组合键模式/普通模式 + 当前锁存的修饰键名）。 */
    private void refreshStatus() {
        final String text;
        final int color;
        if (!comboMode) {
            text = STATUS_NORMAL_MODE;
            color = COLOR_STATUS_IDLE;
        } else if (latchedModifiers.isEmpty()) {
            text = STATUS_NO_LATCH;
            color = COLOR_STATUS_IDLE;
        } else {
            final StringBuilder sb = new StringBuilder(STATUS_PREFIX_LATCHED);
            for (int i = 0; i < latchedModifiers.size(); i++) {
                if (i > 0) {
                    sb.append(" + ");
                }
                sb.append(latchedModifiers.get(i).label);
            }
            text = sb.toString();
            color = COLOR_STATUS_ACTIVE;
        }
        if (!text.contentEquals(latchedStatus.getText())) {
            latchedStatus.setText(text);
        }
        latchedStatus.setTextColor(color);
    }

    private void requestParentDisallowIntercept(boolean disallow) {
        final ViewParent parent = getParent();
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(disallow);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        releaseAllKeys();
        super.onDetachedFromWindow();
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (!hasWindowFocus) {
            // 失焦（系统弹窗、切到后台等）时抬起所有键，避免远端修饰键卡住
            releaseAllKeys();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != View.VISIBLE) {
            releaseAllKeys();
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != View.VISIBLE) {
            releaseAllKeys();
        }
    }

    // =====================================================================================
    // 工具
    // =====================================================================================

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private int dpInt(float v) {
        return Math.round(dp(v));
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }

    private static float clamp(float v, float min, float max) {
        return v < min ? min : (v > max ? max : v);
    }

    /** 单个按键的状态。 */
    private static final class Key {
        final String label;
        final int code;
        /** Ctrl/Shift/Alt/Win 左右键：组合键模式下可锁存。 */
        final boolean modifier;
        /** 是否属于右侧栏。 */
        final boolean sidebar;
        /** 侧栏中属于数字键面（true）还是控制键面（false）。 */
        final boolean numberSide;

        // 主键区：以 UU fullkeyboard 资源为基准的键宽（单位=36dp）与前间距（单位=6dp）
        float width;
        float margin;

        // 侧栏：行列与跨度（第 0 行对齐主键盘数字行）
        int row;
        int col;
        int rowSpan = 1;
        int colSpan = 1;

        final RectF rect = new RectF();
        boolean latched;
        boolean pressed;
        int touchCount;
        int holdOwner = -1;
        float textSizePx;
        float textScaleX = 1f;

        Key(String label, int code, boolean modifier, boolean sidebar, boolean numberSide) {
            this.label = label;
            this.code = code;
            this.modifier = modifier;
            this.sidebar = sidebar;
            this.numberSide = numberSide;
        }
    }

    /** 一个手指当前对应的按键状态。 */
    private static final class PointerState {
        Key key;
        /** 已为按住键发送 down，抬指时需要补 up。 */
        boolean downSent;
        /** 组合键模式下本次按下切换了修饰键锁存。 */
        boolean latchToggle;
        Runnable repeat;

        PointerState(Key key, boolean downSent, boolean latchToggle) {
            this.key = key;
            this.downSent = downSent;
            this.latchToggle = latchToggle;
        }
    }

    /** 待派发的按键事件。 */
    private static final class PendingKey {
        final int code;
        final boolean down;

        PendingKey(int code, boolean down) {
            this.code = code;
            this.down = down;
        }
    }
}
