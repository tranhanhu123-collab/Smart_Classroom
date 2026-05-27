package com.example.aiot;

import android.widget.SeekBar;

public class SimpleSeekBarListener implements SeekBar.OnSeekBarChangeListener {
    public interface OnChanged { void onChanged(int v); }
    private final OnChanged cb;

    public SimpleSeekBarListener(OnChanged cb) { this.cb = cb; }

    @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
        if (fromUser && cb != null) cb.onChanged(progress);
    }
    @Override public void onStartTrackingTouch(SeekBar seekBar) {}
    @Override public void onStopTrackingTouch(SeekBar seekBar) {}
}
