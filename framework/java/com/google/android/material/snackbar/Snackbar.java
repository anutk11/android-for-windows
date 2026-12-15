package com.google.android.material.snackbar;

import android.util.Log;
import android.view.View;

public class Snackbar {
    public static final int LENGTH_SHORT = -1;
    public static final int LENGTH_LONG = 0;
    public static final int LENGTH_INDEFINITE = -2;

    private final CharSequence mText;

    private Snackbar(CharSequence text) { mText = text; }

    public static Snackbar make(View view, CharSequence text, int duration) {
        return new Snackbar(text);
    }

    public Snackbar setAction(CharSequence text, View.OnClickListener l) { return this; }
    public void show() { Log.i("Snackbar", "[SNACKBAR] " + mText); }
    public void dismiss() {}
}
