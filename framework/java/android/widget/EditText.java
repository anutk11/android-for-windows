package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Editable;
import android.text.Selection;
import android.text.SpannableStringBuilder;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;

public class EditText extends TextView {
    private final SpannableStringBuilder mEditable = new SpannableStringBuilder();
    private final Paint mBoxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public EditText(Context ctx) {
        super(ctx);
        mClickable = true;
        mText = mEditable;
        setPadding(12, 10, 12, 10);
        setMinimumHeight(42);
    }
    public EditText(Context ctx, AttributeSet attrs) { this(ctx); }
    public EditText(Context ctx, AttributeSet attrs, int defStyleAttr) { this(ctx); }
    public EditText(Context ctx, AttributeSet attrs, int defStyleAttr, int defStyleRes) { this(ctx); }

    @Override
    public boolean onCheckIsTextEditor() { return true; }

    @Override
    public Editable getText() {
        return mEditable;
    }

    @Override
    public void setText(CharSequence text) {
        mEditable.clear();
        if (text != null) mEditable.append(text);
        mText = mEditable;
    }

    @Override
    public void setText(CharSequence text, BufferType type) {
        setText(text);
    }

    public void setSelection(int index) {
        int clamped = Math.max(0, Math.min(index, mEditable.length()));
        Selection.setSelection(mEditable, clamped);
    }

    public void setSelection(int start, int stop) {
        int s = Math.max(0, Math.min(start, mEditable.length()));
        int e = Math.max(0, Math.min(stop, mEditable.length()));
        Selection.setSelection(mEditable, s, e);
    }

    public void selectAll() { Selection.selectAll(mEditable); }
    public void extendSelection(int index) {
        Selection.extendSelection(mEditable, Math.max(0, Math.min(index, mEditable.length())));
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) mFocused = true;
        return super.onTouchEvent(ev);
    }

    @Override
    public boolean onCharInput(char c) {
        if (!mFocused) return false;
        if (c == '\b') {
            int len = mEditable.length();
            if (len > 0) mEditable.delete(len - 1, len);
            return true;
        }
        if (c >= 32 && c < 127) {
            mEditable.append(c);
            return true;
        }
        return false;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent ev) {
        if (!mFocused) return false;
        if (keyCode == KeyEvent.KEYCODE_DEL) {
            int len = mEditable.length();
            if (len > 0) mEditable.delete(len - 1, len);
            return true;
        }
        return false;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        mBoxPaint.setStyle(Paint.Style.FILL);
        mBoxPaint.setColor(0xFF242430);
        canvas.drawRoundRect(0, 0, getWidth(), getHeight(), 8f, 8f, mBoxPaint);
        mBoxPaint.setStyle(Paint.Style.STROKE);
        mBoxPaint.setStrokeWidth(2f);
        mBoxPaint.setColor(mFocused ? 0xFF3B82F6 : 0xFF4B5563);
        canvas.drawRoundRect(0, 0, getWidth(), getHeight(), 8f, 8f, mBoxPaint);
        CharSequence hint = getHint();
        if (mEditable.length() == 0 && hint != null && hint.length() > 0) {
            Paint hp = new Paint(mPaint);
            hp.setColor(0xFF9CA3AF);
            canvas.drawText(hint.toString(), mPadLeft, mPadTop + hp.getTextSize(), hp);
        } else {
            super.onDraw(canvas);
        }
    }
}
