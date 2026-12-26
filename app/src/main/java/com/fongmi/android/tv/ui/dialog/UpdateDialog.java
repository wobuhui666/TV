package com.fongmi.android.tv.ui.dialog;

import android.content.DialogInterface;
import android.graphics.drawable.ShapeDrawable;
import android.text.format.Formatter;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentActivity;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogUpdateBinding;
import com.fongmi.android.tv.impl.UpdateListener;
import com.fongmi.android.tv.utils.Util;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.shape.MaterialShapes;

import java.text.NumberFormat;

public class UpdateDialog extends BaseAlertDialog {

    private final NumberFormat percent = NumberFormat.getPercentInstance();
    private DialogUpdateBinding binding;
    private UpdateListener listener;
    private String version;
    private long size;
    private String desc;

    public static UpdateDialog create() {
        return new UpdateDialog();
    }

    public UpdateDialog release(String version, long size, String desc) {
        this.version = version;
        this.size = size;
        this.desc = desc;
        return this;
    }

    public UpdateDialog listener(UpdateListener listener) {
        this.listener = listener;
        return this;
    }

    public UpdateDialog show(FragmentActivity activity) {
        show(activity.getSupportFragmentManager(), "ota-update");
        return this;
    }

    @Override
    protected ViewBinding getBinding() {
        return binding = DialogUpdateBinding.inflate(getLayoutInflater());
    }

    @Override
    protected MaterialAlertDialogBuilder getBuilder() {
        return new MaterialAlertDialogBuilder(requireActivity(),
                com.google.android.material.R.style.ThemeOverlay_Material3Expressive_MaterialAlertDialog)
                .setView(getBinding().getRoot()).setCancelable(true);
    }

    @Override
    protected void initView() {
        ShapeDrawable badge = MaterialShapes.createShapeDrawable(MaterialShapes.COOKIE_9);
        badge.setTint(MaterialColors.getColor(binding.badge, com.google.android.material.R.attr.colorPrimaryContainer));
        binding.badge.setBackground(badge);
        String fileSize = Formatter.formatShortFileSize(requireContext(), size);
        binding.version.setText(Util.isLeanback() ? getString(R.string.update_details, version, fileSize)
                : version + "\n" + fileSize);
        binding.desc.setText(desc);
        if (desc == null || desc.trim().isEmpty()) binding.notes.setVisibility(View.GONE);
        if (Util.isLeanback()) {
            binding.confirm.setFocusableInTouchMode(true);
            binding.cancel.setFocusableInTouchMode(true);
            binding.confirm.post(() -> {
                if (binding != null && binding.confirm.isShown()) binding.confirm.requestFocus();
            });
        }
        binding.notes.setFocusable(false);
        binding.notes.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) ->
                view.setFocusable(view.canScrollVertically(1) || view.canScrollVertically(-1)));
    }

    @Override
    protected void initEvent() {
        binding.confirm.setOnClickListener(view -> {
            if (listener != null) listener.onConfirm(view);
        });
        binding.cancel.setOnClickListener(view -> {
            if (listener != null) listener.onCancel(view);
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        if (listener == null) dismissAllowingStateLoss();
        else if (Util.isLeanback()) setWidth(0.6f);
    }

    public void setSelecting() {
        if (binding == null) return;
        binding.download.setVisibility(View.VISIBLE);
        if (Util.isLeanback()) binding.cancel.requestFocus();
        binding.confirm.setVisibility(View.GONE);
    }

    public void setSource(String host) {
        if (binding == null) return;
        binding.status.setText(host);
        binding.speed.setText(null);
        binding.progress.setIndeterminate(false);
        setProgress(0);
    }

    public void setConnections(int count, String host) {
        if (binding == null) return;
        binding.status.setText(count > 1 ? getString(R.string.update_parallel, count) : host);
    }

    public void setProgress(int progress) {
        if (binding == null || progress == 100) return;
        binding.progress.setProgressCompat(progress, progress > 0);
        binding.percent.setText(percent.format(progress / 100.0));
    }

    public void setSpeed(long bytesPerSecond) {
        if (binding != null) binding.speed.setText(getString(R.string.update_speed,
                Formatter.formatShortFileSize(requireContext(), bytesPerSecond)));
    }

    public void setVerifying() {
        if (binding == null) return;
        binding.speed.setText(null);
        binding.percent.setText(null);
        binding.progress.setIndeterminate(true);
        binding.status.setText(R.string.update_download_verifying);
    }

    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        super.onCancel(dialog);
        if (listener != null) listener.onCancel(null);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
