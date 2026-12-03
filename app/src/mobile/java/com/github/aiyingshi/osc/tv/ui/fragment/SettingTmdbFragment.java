package com.github.aiyingshi.osc.tv.ui.fragment;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.viewbinding.ViewBinding;

import com.github.aiyingshi.osc.tv.R;
import com.github.aiyingshi.osc.tv.databinding.FragmentSettingTmdbBinding;
import com.github.aiyingshi.osc.tv.event.RefreshEvent;
import com.github.aiyingshi.osc.tv.setting.Setting;
import com.github.aiyingshi.osc.tv.theme.WebHtvAlertDialogBuilder;
import com.github.aiyingshi.osc.tv.ui.base.BaseFragment;
import com.github.aiyingshi.osc.tv.ui.dialog.LightDialog;
import com.github.aiyingshi.osc.tv.ui.dialog.TmdbSourceDialog;

public class SettingTmdbFragment extends BaseFragment {

    private FragmentSettingTmdbBinding mBinding;
    private String[] tmdbMatchMode;

    public static SettingTmdbFragment newInstance() {
        return new SettingTmdbFragment();
    }

    private String getSwitch(boolean value) {
        return getString(value ? R.string.setting_on : R.string.setting_off);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentSettingTmdbBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        setText();
    }

    @Override
    protected void initEvent() {
        mBinding.tmdbSource.setOnClickListener(this::setTmdbSource);
        mBinding.tmdbMatchMode.setOnClickListener(this::setTmdbMatchMode);
        mBinding.historyAggregation.setOnClickListener(this::setHistoryAggregation);
    }

    private void setText() {
        mBinding.tmdbSourceText.setText(getString(Setting.isTmdbReady() ? R.string.setting_configured : R.string.setting_unconfigured));
        mBinding.tmdbMatchModeText.setText((tmdbMatchMode = getResources().getStringArray(R.array.select_tmdb_match_mode))[Setting.getTmdbMatchMode()]);
        mBinding.historyAggregation.setVisibility(Setting.isTmdbReady() ? View.VISIBLE : View.GONE);
        mBinding.historyAggregationText.setText(getSwitch(Setting.isHistoryAggregationByTmdb()));
    }

    private void setTmdbSource(View view) {
        TmdbSourceDialog.create(requireActivity()).onDismiss(this::setText).show();
    }

    private void setTmdbMatchMode(View view) {
        Setting.putTmdbMatchMode((Setting.getTmdbMatchMode() + 1) % tmdbMatchMode.length);
        setText();
    }

    private void setHistoryAggregation(View view) {
        Setting.putHistoryAggregationByTmdb(!Setting.isHistoryAggregationByTmdb());
        RefreshEvent.history();
        setText();
    }

    @Override
    public void onResume() {
        super.onResume();
        setText();
    }
}
