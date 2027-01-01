package com.fongmi.android.tv.ui.dialog;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.ComponentDialog;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.media3.common.C;
import androidx.media3.common.Player;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.databinding.DialogDecoderModeBinding;
import com.fongmi.android.tv.databinding.ViewDecoderModeRowBinding;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.engine.DecoderChoice;
import com.fongmi.android.tv.player.engine.DecoderMode;
import com.fongmi.android.tv.player.engine.DecoderOptions;

/** Playback decoder choices for the currently selected audio and video tracks. */
public final class DecoderSettingDialog extends BasePlaybackSelectionDialog implements Player.Listener {

    private DialogDecoderModeBinding binding;
    private PlayerManager player;
    private int trackType = C.TRACK_TYPE_VIDEO;
    private OnBackPressedCallback backCallback;

    public static void show(FragmentActivity activity, PlayerManager player) {
        if (player == null || player.isReleased()) return;
        for (Fragment fragment : activity.getSupportFragmentManager().getFragments()) {
            if (fragment instanceof DecoderSettingDialog) return;
        }
        DecoderSettingDialog dialog = new DecoderSettingDialog();
        dialog.player = player;
        dialog.show(activity.getSupportFragmentManager(), null);
    }

    @Override
    protected ViewBinding getBinding(@NonNull LayoutInflater inflater, @Nullable ViewGroup container) {
        return binding = DialogDecoderModeBinding.inflate(inflater, container, false);
    }

    @Override
    protected void initView() {
        binding.auto.title.setText(R.string.decoder_mode_auto);
        binding.auto.summary.setText(R.string.decoder_mode_auto_detail);
        binding.hardware.title.setText(R.string.decoder_mode_hardware);
        binding.hardware.summary.setText(R.string.decoder_mode_hardware_detail);
        binding.software.title.setText(R.string.decoder_mode_software);
        binding.software.summary.setText(R.string.decoder_mode_software_detail);
        binding.ffmpeg.title.setText(R.string.decoder_mode_ffmpeg);
        binding.ffmpeg.summary.setText(R.string.decoder_mode_ffmpeg_detail);
        binding.preferred.title.setText(R.string.decoder_preferred);
        binding.preferred.summary.setText(R.string.decoder_preferred_detail);
        binding.tabVideo.setOnClickListener(view -> selectTab(C.TRACK_TYPE_VIDEO));
        binding.tabAudio.setOnClickListener(view -> selectTab(C.TRACK_TYPE_AUDIO));
        if (player == null || player.isReleased()) {
            dismissAllowingStateLoss();
            return;
        }
        player.getPlayer().addListener(this);
        if (requireDialog() instanceof ComponentDialog dialog) {
            backCallback = new OnBackPressedCallback(false) {
                @Override public void handleOnBackPressed() {
                    showModes();
                    requestFocus(binding.preferred.getRoot());
                }
            };
            dialog.getOnBackPressedDispatcher().addCallback(backCallback);
        }
        showModes();
    }

    @Override
    protected void initEvent() {
        binding.auto.getRoot().setOnClickListener(view -> selectMode(DecoderMode.AUTO));
        binding.hardware.getRoot().setOnClickListener(view -> selectMode(DecoderMode.HARDWARE));
        binding.software.getRoot().setOnClickListener(view -> selectMode(DecoderMode.SOFTWARE));
        binding.ffmpeg.getRoot().setOnClickListener(view -> selectMode(DecoderMode.FFMPEG));
        binding.preferred.getRoot().setOnClickListener(view -> showNames());
    }

    @Override
    public void onEvents(Player source, Player.Events events) {
        if (backCallback != null && !backCallback.isEnabled()) showModes();
    }

    private void selectTab(int type) {
        trackType = type;
        showModes();
    }

    private void showModes() {
        if (binding == null || player == null || player.isReleased()) return;
        setNamesVisible(false);
        DecoderOptions options = player.getDecoderOptions(trackType);
        DecoderChoice choice = player.getDecoderChoice(trackType);
        if (!options.accepts(choice)) choice = DecoderChoice.AUTO;
        DecoderMode selected = choice.getName().isEmpty() ? choice.getMode() : null;
        setMode(binding.auto, DecoderMode.AUTO, options, selected);
        setMode(binding.hardware, DecoderMode.HARDWARE, options, selected);
        setMode(binding.software, DecoderMode.SOFTWARE, options, selected);
        setMode(binding.ffmpeg, DecoderMode.FFMPEG, options, selected);
        boolean hasNames = !options.getNames().isEmpty();
        binding.preferred.getRoot().setVisibility(hasNames ? View.VISIBLE : View.GONE);
        binding.preferred.getRoot().setSelected(!choice.getName().isEmpty());
        if (choice.getName().isEmpty()) {
            binding.preferred.summary.setText(R.string.decoder_preferred_detail);
        } else {
            binding.preferred.summary.setText(choice.getName());
        }
        binding.unavailable.setVisibility(options.getModes().isEmpty() ? View.VISIBLE : View.GONE);
        binding.tabVideo.setSelected(trackType == C.TRACK_TYPE_VIDEO);
        binding.tabAudio.setSelected(trackType == C.TRACK_TYPE_AUDIO);
    }

    private void setMode(ViewDecoderModeRowBinding row, DecoderMode mode, DecoderOptions options, @Nullable DecoderMode selected) {
        boolean visible = options.getModes().contains(mode);
        row.getRoot().setVisibility(visible ? View.VISIBLE : View.GONE);
        row.getRoot().setSelected(visible && mode == selected);
        row.getRoot().setContentDescription(row.title.getText() + ", " + row.summary.getText());
    }

    private void selectMode(DecoderMode mode) {
        applyChoice(new DecoderChoice(mode));
    }

    private void applyChoice(DecoderChoice choice) {
        if (binding == null || player == null || player.isReleased()) return;
        Player previous = player.getPlayer();
        player.setDecoderChoice(player.getEngine(), trackType, choice);
        if (binding == null || player.isReleased()) return;
        if (previous != player.getPlayer()) {
            // Exo releases the old player and its listeners when changing decoders.
            player.getPlayer().addListener(this);
        }
        showModes();
        if (!choice.getName().isEmpty()) requestFocus(binding.preferred.getRoot());
    }

    private void showNames() {
        if (player == null || player.isReleased()) return;
        setNamesVisible(true);
        binding.decoderNames.removeAllViews();
        DecoderOptions options = player.getDecoderOptions(trackType);
        String selected = player.getDecoderChoice(trackType).getName();
        View selectedView = null;
        for (String name : options.getNames()) {
            ViewDecoderModeRowBinding row = ViewDecoderModeRowBinding.inflate(LayoutInflater.from(requireContext()), binding.decoderNames, false);
            row.title.setText(name);
            row.summary.setVisibility(View.GONE);
            row.getRoot().setTag(name);
            row.getRoot().setSelected(name.equals(selected));
            row.getRoot().setContentDescription(name);
            row.getRoot().setOnClickListener(view -> applyChoice(new DecoderChoice(DecoderMode.AUTO, name)));
            binding.decoderNames.addView(row.getRoot());
            if (name.equals(selected)) selectedView = row.getRoot();
        }
        binding.unavailable.setText(R.string.decoder_preferred_unavailable);
        binding.unavailable.setVisibility(options.getNames().isEmpty() ? View.VISIBLE : View.GONE);
        if (backCallback != null) backCallback.setEnabled(true);
        requestFocus(selectedView == null && binding.decoderNames.getChildCount() > 0
                ? binding.decoderNames.getChildAt(0) : selectedView);
    }

    private void setNamesVisible(boolean visible) {
        binding.decoderNames.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) {
            binding.decoderNames.removeAllViews();
            binding.unavailable.setText(R.string.decoder_mode_unavailable);
            if (backCallback != null) backCallback.setEnabled(false);
        }
        if (visible) {
            binding.auto.getRoot().setVisibility(View.GONE);
            binding.hardware.getRoot().setVisibility(View.GONE);
            binding.software.getRoot().setVisibility(View.GONE);
            binding.ffmpeg.getRoot().setVisibility(View.GONE);
            binding.preferred.getRoot().setVisibility(View.GONE);
        }
    }

    private void requestFocus(View view) {
        if (view == null) return;
        view.post(() -> {
            if (view.isShown() && view.isEnabled()) view.requestFocus();
        });
    }

    @Override
    public void onDestroyView() {
        if (player != null && !player.isReleased()) player.getPlayer().removeListener(this);
        if (backCallback != null) backCallback.remove();
        backCallback = null;
        binding = null;
        super.onDestroyView();
    }
}
