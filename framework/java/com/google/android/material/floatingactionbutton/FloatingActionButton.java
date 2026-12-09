package com.google.android.material.floatingactionbutton;

import android.content.Context;
import android.widget.Button;

public class FloatingActionButton extends Button {
    public FloatingActionButton(Context context) {
        super(context);
        setText("+");
        setBackgroundColor(0xFF3B82F6);
    }
    public void show() { setVisibility(VISIBLE); }
    public void hide() { setVisibility(GONE); }
}
