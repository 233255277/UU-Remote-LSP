package com.dsh.uuremote.lsp;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 模块设置页：一个总开关 + 六个互相独立的功能开关，全部默认开启。
 * 纯平台控件（不依赖 AndroidX/AppCompat），修改即时写入 MODE_WORLD_READABLE 的 SharedPreferences。
 * Android 15（targetSdk 35）强制 edge-to-edge，这里按真实 insets 补 padding。
 */
public final class SettingsActivity extends Activity {

    private final List<Switch> mFeatureSwitches = new ArrayList<>();
    private Switch mMaster;
    private SharedPreferences mPrefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mPrefs = ModulePrefs.ui(this);
        buildUi();
    }

    private void buildUi() {
        final int padH = dp(18);
        final int padTop = dp(18);
        final int padBottom = dp(28);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundResource(R.color.bg);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setPadding(padH, padTop, padH, padBottom);
        scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            @SuppressWarnings("deprecation")
            public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
                int top = insets.getSystemWindowInsetTop();
                int bottom = insets.getSystemWindowInsetBottom();
                view.setPadding(padH, padTop + top, padH, padBottom + bottom);
                return insets;
            }
        });

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(26f);
        title.setTextColor(getColor(R.color.text_primary));
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        content.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("v" + BuildConfig.VERSION_NAME + " · LSPosed · 作用域 " + ModuleInfo.TARGET_PACKAGE);
        subtitle.setTextSize(12.5f);
        subtitle.setTextColor(getColor(R.color.text_secondary));
        subtitle.setPadding(0, dp(5), 0, 0);
        content.addView(subtitle);

        // ---- 总开关 ----
        LinearLayout masterCard = addCard(content, dp(18));
        LinearLayout masterRow = new LinearLayout(this);
        masterRow.setOrientation(LinearLayout.HORIZONTAL);
        masterRow.setGravity(android.view.Gravity.CENTER_VERTICAL);

        LinearLayout masterText = new LinearLayout(this);
        masterText.setOrientation(LinearLayout.VERTICAL);
        masterRow.addView(masterText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView masterTitle = new TextView(this);
        masterTitle.setText(R.string.settings_master_title);
        masterTitle.setTextSize(16.5f);
        masterTitle.setTextColor(getColor(R.color.text_primary));
        masterTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        masterText.addView(masterTitle);

        TextView masterDesc = new TextView(this);
        masterDesc.setText(R.string.settings_master_desc);
        masterDesc.setTextSize(12.5f);
        masterDesc.setTextColor(getColor(R.color.text_secondary));
        masterDesc.setLineSpacing(dp(2), 1f);
        masterDesc.setPadding(0, dp(4), dp(10), 0);
        masterText.addView(masterDesc);

        mMaster = newSwitch(R.string.settings_master_title);
        mMaster.setChecked(mPrefs.getBoolean(ModuleInfo.KEY_ENABLED, true));
        masterRow.addView(mMaster);
        masterCard.addView(masterRow);

        // ---- 七个功能开关 ----
        LinearLayout featureCard = addCard(content, dp(12));
        addCardTitle(featureCard, getString(R.string.settings_features_title));
        addFeature(featureCard, ModuleInfo.KEY_FULL_KEYBOARD,
                R.string.settings_feature_keyboard_title,
                R.string.settings_feature_keyboard_desc, false);
        addFeature(featureCard, ModuleInfo.KEY_SAFE_RELAY,
                R.string.settings_feature_relay_title,
                R.string.settings_feature_relay_desc, false);
        addFeature(featureCard, ModuleInfo.KEY_HIDE_PEER_UPDATE,
                R.string.settings_feature_peer_update_title,
                R.string.settings_feature_peer_update_desc, false);
        addFeature(featureCard, ModuleInfo.KEY_HIDE_SELF_FORCE_UPDATE,
                R.string.settings_feature_self_update_title,
                R.string.settings_feature_self_update_desc, false);
        addFeature(featureCard, ModuleInfo.KEY_HIDE_GPU_DRIVER,
                R.string.settings_feature_gpu_title,
                R.string.settings_feature_gpu_desc, false);
        addFeature(featureCard, ModuleInfo.KEY_HIDE_PRIVACY,
                R.string.settings_feature_privacy_title,
                R.string.settings_feature_privacy_desc, false);
        addFeature(featureCard, ModuleInfo.KEY_HIDE_NETWORK_HINT,
                R.string.settings_feature_network_title,
                R.string.settings_feature_network_desc, true);

        // 总开关变化时把功能开关可用性同步过去（不改变它们的保存值）
        mMaster.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                mPrefs.edit().putBoolean(ModuleInfo.KEY_ENABLED, isChecked).commit();
                syncFeatureEnabled();
            }
        });
        syncFeatureEnabled();

        // ---- 使用说明 ----
        LinearLayout usageCard = addCard(content, dp(12));
        addCardTitle(usageCard, getString(R.string.settings_usage_title));
        TextView usage = new TextView(this);
        usage.setText(R.string.settings_usage_text);
        usage.setTextSize(13f);
        usage.setTextColor(getColor(R.color.text_secondary));
        usage.setLineSpacing(dp(3), 1f);
        usage.setPadding(0, dp(10), 0, 0);
        usageCard.addView(usage);

        if (!ModulePrefs.supportsWorldReadablePrefs(this)) {
            LinearLayout warnCard = addCard(content, dp(12));
            TextView warn = new TextView(this);
            warn.setText(R.string.settings_no_xsp_warning);
            warn.setTextSize(12.5f);
            warn.setTextColor(getColor(R.color.warn));
            warn.setLineSpacing(dp(2), 1f);
            warnCard.addView(warn);
        }

        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
    }

    private void syncFeatureEnabled() {
        boolean enabled = mMaster != null && mMaster.isChecked();
        for (Switch sw : mFeatureSwitches) {
            sw.setEnabled(enabled);
            sw.setAlpha(enabled ? 1f : 0.45f);
        }
    }

    private void addFeature(LinearLayout card, final String key, int titleRes, int descRes,
                            boolean last) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(10));

        LinearLayout textBlock = new LinearLayout(this);
        textBlock.setOrientation(LinearLayout.VERTICAL);
        row.addView(textBlock, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText(titleRes);
        title.setTextSize(15f);
        title.setTextColor(getColor(R.color.text_primary));
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        textBlock.addView(title);

        TextView desc = new TextView(this);
        desc.setText(descRes);
        desc.setTextSize(12.5f);
        desc.setTextColor(getColor(R.color.text_secondary));
        desc.setLineSpacing(dp(2), 1f);
        desc.setPadding(0, dp(4), dp(10), 0);
        textBlock.addView(desc);

        Switch sw = newSwitch(titleRes);
        sw.setChecked(mPrefs.getBoolean(key, true));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                mPrefs.edit().putBoolean(key, isChecked).commit();
            }
        });
        row.addView(sw);
        mFeatureSwitches.add(sw);
        card.addView(row);

        if (!last) {
            View divider = new View(this);
            divider.setBackgroundColor(getColor(R.color.divider));
            card.addView(divider, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.7f))));
        }
    }

    private Switch newSwitch(int contentDescriptionRes) {
        Switch sw = new Switch(this);
        sw.setShowText(false);
        sw.setContentDescription(getString(contentDescriptionRes));
        return sw;
    }

    private LinearLayout addCard(LinearLayout parent, int topMargin) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.card_bg);
        int pad = dp(16);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin;
        parent.addView(card, lp);
        return card;
    }

    private void addCardTitle(LinearLayout card, String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(15f);
        view.setTextColor(getColor(R.color.text_primary));
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        card.addView(view);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
