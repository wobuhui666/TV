package com.fongmi.android.tv.ui.fragment;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.FragmentSettingPreloadBinding;
import com.fongmi.android.tv.setting.PreloadSetting;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.base.BaseFragment;
import com.fongmi.android.tv.ui.dialog.PreloadDialog;
import com.fongmi.android.tv.utils.FileUtil;

public class SettingPreloadFragment extends BaseFragment {

    private FragmentSettingPreloadBinding mBinding;

    public static SettingPreloadFragment newInstance() {
        return new SettingPreloadFragment();
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return mBinding = FragmentSettingPreloadBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        refresh();
    }

    @Override
    protected void initEvent() {
        mBinding.preloadNext.setOnCheckedChangeListener((button, checked) -> {
            PreloadSetting.putNextEpisode(checked);
            setVisible();
        });
        mBinding.preloadNextSize.setOnClickListener(view -> PreloadDialog.show(this, PreloadDialog.NEXT_SIZE));
        mBinding.preloadNextTime.setOnClickListener(view -> PreloadDialog.show(this, PreloadDialog.NEXT_TIME));
        mBinding.preload.setOnClickListener(this::setPreload);
        mBinding.preloadSize.setOnClickListener(view -> PreloadDialog.show(this, PreloadDialog.SIZE));
        mBinding.preloadTime.setOnClickListener(view -> PreloadDialog.show(this, PreloadDialog.TIME));
    }

    private void refresh() {
        mBinding.preloadNext.setChecked(PreloadSetting.isNextEpisode());
        setNextPreloadSizeText();
        setNextPreloadTimeText();
        mBinding.preloadText.setText(Setting.getSwitch(PreloadSetting.isPreload()));
        setPreloadSizeText();
        setPreloadTimeText();
        setVisible();
    }

    private void setVisible() {
        boolean nextEpisode = PreloadSetting.isNextEpisode();
        mBinding.preloadNextSize.setVisibility(nextEpisode ? View.VISIBLE : View.GONE);
        mBinding.preloadNextTime.setVisibility(nextEpisode ? View.VISIBLE : View.GONE);
        boolean preload = PreloadSetting.isPreload();
        mBinding.preloadSize.setVisibility(preload ? View.VISIBLE : View.GONE);
        mBinding.preloadTime.setVisibility(preload ? View.VISIBLE : View.GONE);
    }

    private void setPreload(View view) {
        PreloadSetting.putPreload(!PreloadSetting.isPreload());
        mBinding.preloadText.setText(Setting.getSwitch(PreloadSetting.isPreload()));
        setVisible();
    }

    public void setPreload(int type, int value) {
        if (type == PreloadDialog.SIZE) {
            PreloadSetting.putPreloadSizeMb(value);
            setPreloadSizeText();
        } else if (type == PreloadDialog.TIME) {
            PreloadSetting.putPreloadTimeSeconds(value);
            setPreloadTimeText();
        } else if (type == PreloadDialog.NEXT_SIZE) {
            PreloadSetting.putNextEpisodeSizeMb(value);
            setNextPreloadSizeText();
        } else if (type == PreloadDialog.NEXT_TIME) {
            PreloadSetting.putNextEpisodeTimeSeconds(value);
            setNextPreloadTimeText();
        }
    }

    private void setNextPreloadSizeText() {
        mBinding.preloadNextSizeText.setText(FileUtil.byteCountToDisplaySize(PreloadSetting.getNextEpisodeSizeBytes()));
    }

    private void setNextPreloadTimeText() {
        mBinding.preloadNextTimeText.setText(getString(R.string.player_preload_time_value, PreloadSetting.getNextEpisodeTimeSeconds()));
    }

    private void setPreloadSizeText() {
        mBinding.preloadSizeText.setText(FileUtil.byteCountToDisplaySize(PreloadSetting.getPreloadSizeBytes()));
    }

    private void setPreloadTimeText() {
        mBinding.preloadTimeText.setText(getString(R.string.player_preload_time_value, PreloadSetting.getPreloadTimeSeconds()));
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        if (!hidden) refresh();
    }
}
