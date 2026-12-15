package android.view;

import android.content.Context;
import android.graphics.Color;
import android.util.AttributeSet;
import android.widget.*;
import com.afw.AfwAxml;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import org.xmlpull.v1.XmlPullParser;

/** Inflates binary AXML layout files (res/layout/*.xml) from the APK into live View trees. */
public class LayoutInflater {
    public interface Factory {
        View onCreateView(String name, Context context, AttributeSet attrs);
    }

    public interface Factory2 extends Factory {
        View onCreateView(View parent, String name, Context context, AttributeSet attrs);
    }

    private final Context mContext;
    private Factory mFactory;
    private Factory2 mFactory2;
    private Factory2 mPrivateFactory;

    public LayoutInflater(Context ctx) {
        mContext = ctx;
        Context c = ctx;
        while (c != null) {
            if (c instanceof Factory2) {
                mPrivateFactory = (Factory2) c;
                break;
            }
            if (!(c instanceof android.content.ContextWrapper)) break;
            Context next = ((android.content.ContextWrapper) c).getBaseContext();
            if (next == null || next == c) break;
            c = next;
        }
    }

    public static LayoutInflater from(Context ctx) {
        if (ctx != null) {
            Object o = ctx.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
            if (o instanceof LayoutInflater) return (LayoutInflater) o;
        }
        return new LayoutInflater(ctx);
    }

    public Context getContext() { return mContext; }
    public LayoutInflater cloneInContext(Context newContext) {
        LayoutInflater clone = new LayoutInflater(newContext);
        clone.mFactory = mFactory;
        clone.mFactory2 = mFactory2;
        if (clone.mPrivateFactory == null) clone.mPrivateFactory = mPrivateFactory;
        return clone;
    }
    public Factory getFactory() { return mFactory; }
    public Factory2 getFactory2() { return mFactory2; }
    public void setFactory(Factory factory) { mFactory = factory; }
    public void setFactory2(Factory2 factory) { mFactory2 = factory; mFactory = factory; }
    public void setPrivateFactory(Factory2 factory) { mPrivateFactory = factory; }

    public View inflate(int resource, ViewGroup root) {
        return inflate(resource, root, root != null);
    }

    public View inflate(XmlPullParser parser, ViewGroup root) {
        return inflate(parser, root, root != null);
    }

    public View inflate(XmlPullParser parser, ViewGroup root, boolean attachToRoot) {
        FrameLayout fl = new FrameLayout(mContext);
        if (root != null && attachToRoot) root.addView(fl);
        return fl;
    }

    public View inflate(int resource, ViewGroup root, boolean attachToRoot) {
        try {
            String path = mContext.getResources().getResourceEntryPath(resource);
            if (path == null) return new FrameLayout(mContext);
            byte[] bytes;
            try (InputStream in = mContext.getAssets().openRawPath(path);
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                bytes = out.toByteArray();
            }
            AfwAxml.Node node = AfwAxml.parseXml(bytes);
            if (node != null && "merge".equals(node.tag) && root != null) {
                for (AfwAxml.Node ch : node.children) {
                    View cv = buildView(ch, root);
                    if (cv != null) root.addView(cv);
                }
                return root;
            }
            View v = buildView(node, root);
            if (v != null && root != null && attachToRoot) {
                root.addView(v);
                return root;
            }
            return v != null ? v : new FrameLayout(mContext);
        } catch (Throwable t) {
            System.err.println("[afw] LayoutInflater.inflate(0x" + Integer.toHexString(resource) + ") warning: " + t);
            if (t instanceof StackOverflowError) logOverflow(t);
            return new FrameLayout(mContext);
        }
    }

    private static void logOverflow(Throwable t) {
        StackTraceElement[] frames = t.getStackTrace();
        for (int i = 0; i < Math.min(frames.length, 16); i++)
            System.err.println("[afw] inflate overflow[" + i + "]: " + frames[i]);
    }

    private static final class AfwAttrSet implements AttributeSet, com.afw.AfwNodeHolder {
        private final AfwAxml.Node mNode;
        AfwAttrSet(AfwAxml.Node node) { mNode = node; }
        @Override public AfwAxml.Node getAfwNode() { return mNode; }
        @Override public int getAttributeCount() { return mNode != null ? mNode.attrs.size() : 0; }
        @Override public String getAttributeName(int index) { return mNode.attrs.get(index).name; }
        @Override public String getAttributeValue(int index) { return mNode.attrs.get(index).stringValue; }
        @Override public String getAttributeValue(String namespace, String name) {
            AfwAxml.Attr a = mNode != null ? mNode.attr(name) : null;
            return a != null ? a.stringValue : null;
        }
        @Override public String getPositionDescription() { return "<" + (mNode != null ? mNode.tag : "?") + ">"; }
        @Override public int getAttributeNameResource(int index) { return mNode.attrs.get(index).resourceId; }
        @Override public int getAttributeListValue(String ns, String attr, String[] opts, int def) { return def; }
        @Override public boolean getAttributeBooleanValue(String ns, String attr, boolean def) {
            AfwAxml.Attr a = mNode != null ? mNode.attr(attr) : null;
            return a != null ? (a.valueData != 0) : def;
        }
        @Override public int getAttributeResourceValue(String ns, String attr, int def) {
            AfwAxml.Attr a = mNode != null ? mNode.attr(attr) : null;
            return (a != null && a.valueType == AfwAxml.TYPE_REFERENCE) ? a.valueData : def;
        }
        @Override public int getAttributeIntValue(String ns, String attr, int def) {
            AfwAxml.Attr a = mNode != null ? mNode.attr(attr) : null;
            return a != null ? a.valueData : def;
        }
        @Override public int getAttributeUnsignedIntValue(String ns, String attr, int def) { return getAttributeIntValue(ns, attr, def); }
        @Override public float getAttributeFloatValue(String ns, String attr, float def) {
            AfwAxml.Attr a = mNode != null ? mNode.attr(attr) : null;
            return (a != null && a.valueType == AfwAxml.TYPE_FLOAT) ? Float.intBitsToFloat(a.valueData) : def;
        }
        @Override public int getAttributeListValue(int idx, String[] opts, int def) { return def; }
        @Override public boolean getAttributeBooleanValue(int idx, boolean def) { return mNode.attrs.get(idx).valueData != 0; }
        @Override public int getAttributeResourceValue(int idx, int def) { return mNode.attrs.get(idx).valueData; }
        @Override public int getAttributeIntValue(int idx, int def) { return mNode.attrs.get(idx).valueData; }
        @Override public int getAttributeUnsignedIntValue(int idx, int def) { return mNode.attrs.get(idx).valueData; }
        @Override public float getAttributeFloatValue(int idx, float def) { return Float.intBitsToFloat(mNode.attrs.get(idx).valueData); }
        @Override public String getIdAttribute() { return getAttributeValue(null, "id"); }
        @Override public String getClassAttribute() { return getAttributeValue(null, "class"); }
        @Override public int getIdAttributeResourceValue(int def) {
            AfwAxml.Attr a = mNode != null ? mNode.attr("id") : null;
            return a != null ? a.valueData : def;
        }
        @Override public int getStyleAttribute() {
            AfwAxml.Attr a = mNode != null ? mNode.attr("style") : null;
            return a != null ? a.valueData : 0;
        }
    }

    private View buildView(AfwAxml.Node node, ViewGroup parent) {
        if (node == null) return null;
        String tag = node.tag;
        if ("include".equals(tag)) {
            AfwAxml.Attr la = node.attr("layout");
            if (la != null && la.valueData != 0) {
                View inc = inflate(la.valueData, parent, false);
                // When the included layout has <merge> as root, inflate() already added
                // its children directly into parent and returned parent; return null so
                // the caller does NOT call parent.addView(parent) (self-cycle!).
                if (inc == null || inc == parent) return null;
                AfwAxml.Attr ida = node.attr("id");
                if (ida != null && ida.valueData != 0) inc.setId(ida.valueData);
                AfwAxml.Attr va = node.attr("visibility");
                if (va != null) applyVisibility(inc, va.valueData);
                return inc;
            }
            return new FrameLayout(mContext);
        }
        if ("merge".equals(tag)) {
            FrameLayout holder = new FrameLayout(mContext);
            for (AfwAxml.Node ch : node.children) {
                View cv = buildView(ch, parent != null ? parent : holder);
                if (cv != null) holder.addView(cv);
            }
            return holder;
        }
        AttributeSet attrs = new AfwAttrSet(node);
        View v = null;
        if (mFactory2 != null) {
            try { v = mFactory2.onCreateView(parent, tag, mContext, attrs); } catch (Throwable ignored) {}
        } else if (mFactory != null) {
            try { v = mFactory.onCreateView(tag, mContext, attrs); } catch (Throwable ignored) {}
        }
        if (v == null && mPrivateFactory != null && mPrivateFactory != mFactory2) {
            try { v = mPrivateFactory.onCreateView(parent, tag, mContext, attrs); } catch (Throwable ignored) {}
        }
        if (v == null && "fragment".equals(tag)) {
            FrameLayout f = new FrameLayout(mContext, attrs);
            AfwAxml.Attr ida = node.attr("id");
            if (ida != null) f.setId(ida.valueData);
            return f;
        }

        if ("view".equals(tag)) {
            String clsAttr = node.attrString("class");
            if (clsAttr != null && !clsAttr.isEmpty()) tag = clsAttr;
        }

        if (v == null) {
            if ("LinearLayout".equals(tag)) v = new LinearLayout(mContext, attrs);
            else if ("FrameLayout".equals(tag)) v = new FrameLayout(mContext, attrs);
            else if ("RelativeLayout".equals(tag)) v = new RelativeLayout(mContext, attrs);
            else if ("ScrollView".equals(tag)) v = new ScrollView(mContext, attrs);
            else if ("HorizontalScrollView".equals(tag)) v = new HorizontalScrollView(mContext, attrs);
            else if ("ListView".equals(tag)) v = new ListView(mContext, attrs);
            else if ("ExpandableListView".equals(tag)) v = new ExpandableListView(mContext, attrs);
            else if ("GridView".equals(tag)) v = new GridView(mContext, attrs);
            else if ("TableLayout".equals(tag)) v = new TableLayout(mContext, attrs);
            else if ("TableRow".equals(tag)) v = new TableRow(mContext, attrs);
            else if ("Toolbar".equals(tag)) v = new Toolbar(mContext, attrs);
            else if ("Button".equals(tag)) v = new Button(mContext, attrs);
            else if ("TextView".equals(tag)) v = new TextView(mContext, attrs);
            else if ("CheckedTextView".equals(tag)) v = new CheckedTextView(mContext, attrs);
            else if ("Chronometer".equals(tag)) v = new Chronometer(mContext, attrs);
            else if ("EditText".equals(tag)) v = new EditText(mContext, attrs);
            else if ("ImageView".equals(tag)) v = new ImageView(mContext, attrs);
            else if ("ImageButton".equals(tag)) v = new ImageButton(mContext, attrs);
            else if ("SeekBar".equals(tag)) v = new SeekBar(mContext, attrs);
            else if ("RatingBar".equals(tag)) v = new RatingBar(mContext, attrs);
            else if ("ProgressBar".equals(tag)) v = new ProgressBar(mContext, attrs);
            else if ("CheckBox".equals(tag)) v = new CheckBox(mContext, attrs);
            else if ("RadioButton".equals(tag)) v = new RadioButton(mContext, attrs);
            else if ("RadioGroup".equals(tag)) v = new RadioGroup(mContext, attrs);
            else if ("Switch".equals(tag)) v = new Switch(mContext, attrs);
            else if ("Spinner".equals(tag)) v = new Spinner(mContext, attrs);
            else if ("SearchView".equals(tag)) v = new SearchView(mContext, attrs);
            else if ("Space".equals(tag)) v = new Space(mContext, attrs);
            else if ("ViewStub".equals(tag)) v = new ViewStub(mContext, attrs);
            else if ("WebView".equals(tag)) v = new android.webkit.WebView(mContext, attrs);
            else if ("GLSurfaceView".equals(tag)) v = new android.opengl.GLSurfaceView(mContext, attrs);
            else if ("View".equals(tag)) v = new View(mContext, attrs);
            else {
                try {
                    Class<?> c = Class.forName(tag, true, com.afw.AfwLauncher.getAppClassLoader());
                    try {
                        v = (View) c.getConstructor(Context.class, AttributeSet.class).newInstance(mContext, attrs);
                    } catch (NoSuchMethodException e1) {
                        try {
                            v = (View) c.getConstructor(Context.class).newInstance(mContext);
                        } catch (NoSuchMethodException e2) {
                            v = (View) c.getConstructor(Context.class, AttributeSet.class, int.class).newInstance(mContext, attrs, 0);
                        }
                    }
                } catch (Throwable t) {
                    Throwable cause = (t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null)
                        ? t.getCause() : t;
                    System.err.println("[afw] LayoutInflater failed <" + tag + ">: " + cause);
                    if (cause instanceof StackOverflowError) logOverflow(cause);
                    v = new FrameLayout(mContext, attrs);
                }
            }
        }

        int w = ViewGroup.LayoutParams.WRAP_CONTENT;
        int h = ViewGroup.LayoutParams.WRAP_CONTENT;
        float weight = 0f;
        for (AfwAxml.Attr a : node.attrs) {
            String n = a.name;
            if ("id".equals(n)) v.setId(a.valueData);
            else if ("layout_width".equals(n)) w = decodeDim(a, w);
            else if ("layout_height".equals(n)) h = decodeDim(a, h);
            else if ("layout_weight".equals(n)) weight = Float.intBitsToFloat(a.valueData);
            else if ("visibility".equals(n)) applyVisibility(v, a.valueData);
            else if ("orientation".equals(n) && v instanceof LinearLayout) ((LinearLayout) v).setOrientation(a.valueData);
            else if ("background".equals(n)) {
                if (a.valueType >= 0x1C && a.valueType <= 0x1F) v.setBackgroundColor(a.valueData);
                else if (a.valueType == AfwAxml.TYPE_REFERENCE && a.valueData != 0) v.setBackgroundResource(a.valueData);
                else if (a.valueType == android.util.TypedValue.TYPE_ATTRIBUTE && a.valueData != 0 && mContext != null) {
                    android.util.TypedValue tv = new android.util.TypedValue();
                    if (mContext.getTheme().resolveAttribute(a.valueData, tv, true) && tv.type >= 0x1C && tv.type <= 0x1F) {
                        v.setBackgroundColor(tv.data);
                    }
                }
                else if (a.stringValue != null && a.stringValue.startsWith("#")) v.setBackgroundColor(Color.parseColor(a.stringValue));
            } else if ("text".equals(n) && v instanceof TextView) {
                if (a.stringValue != null) ((TextView) v).setText(a.stringValue);
                else if (a.valueType == AfwAxml.TYPE_REFERENCE && a.valueData != 0) ((TextView) v).setText(mContext.getString(a.valueData));
            } else if ("hint".equals(n) && v instanceof TextView) {
                if (a.stringValue != null) ((TextView) v).setHint(a.stringValue);
                else if (a.valueType == AfwAxml.TYPE_REFERENCE && a.valueData != 0) ((TextView) v).setHint(mContext.getString(a.valueData));
            } else if ("textColor".equals(n) && v instanceof TextView) {
                if (a.valueType >= 0x1C && a.valueType <= 0x1F) ((TextView) v).setTextColor(a.valueData);
                else if (a.valueType == AfwAxml.TYPE_REFERENCE && a.valueData != 0 && mContext != null && mContext.getResources() != null) {
                    ((TextView) v).setTextColor(mContext.getResources().getColor(a.valueData));
                } else if (a.valueType == android.util.TypedValue.TYPE_ATTRIBUTE && a.valueData != 0 && mContext != null) {
                    android.util.TypedValue tv = new android.util.TypedValue();
                    if (mContext.getTheme().resolveAttribute(a.valueData, tv, true) && tv.type >= 0x1C && tv.type <= 0x1F) {
                        ((TextView) v).setTextColor(tv.data);
                    }
                }
            } else if ("textSize".equals(n) && v instanceof TextView) {
                int sz = decodeDim(a, 0);
                if (sz > 0) ((TextView) v).setTextSize(sz);
            } else if ("gravity".equals(n) && v instanceof TextView) {
                ((TextView) v).setGravity(a.valueData);
            } else if (("src".equals(n) || "srcCompat".equals(n)) && v instanceof ImageView) {
                if (a.valueType == AfwAxml.TYPE_REFERENCE && a.valueData != 0) {
                    ((ImageView) v).setImageResource(a.valueData);
                }
            } else if ("padding".equals(n)) {
                int p = decodeDim(a, 0);
                if (p > 0) v.setPadding(p, p, p, p);
            } else if ("paddingLeft".equals(n) || "paddingStart".equals(n)) {
                int p = decodeDim(a, 0);
                if (p > 0) v.setPadding(p, v.getPaddingTop(), v.getPaddingRight(), v.getPaddingBottom());
            } else if ("paddingTop".equals(n)) {
                int p = decodeDim(a, 0);
                if (p > 0) v.setPadding(v.getPaddingLeft(), p, v.getPaddingRight(), v.getPaddingBottom());
            } else if ("paddingRight".equals(n) || "paddingEnd".equals(n)) {
                int p = decodeDim(a, 0);
                if (p > 0) v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), p, v.getPaddingBottom());
            } else if ("paddingBottom".equals(n)) {
                int p = decodeDim(a, 0);
                if (p > 0) v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), p);
            } else if ("paddingHorizontal".equals(n)) {
                int p = decodeDim(a, 0);
                if (p > 0) v.setPadding(p, v.getPaddingTop(), p, v.getPaddingBottom());
            } else if ("paddingVertical".equals(n)) {
                int p = decodeDim(a, 0);
                if (p > 0) v.setPadding(v.getPaddingLeft(), p, v.getPaddingRight(), p);
            } else if ("animateLayoutChanges".equals(n) && v instanceof ViewGroup) {
                boolean animate = false;
                if (a.valueType == AfwAxml.TYPE_INT_BOOLEAN || a.valueType == AfwAxml.TYPE_INT_DEC || a.valueType == AfwAxml.TYPE_INT_HEX) {
                    animate = a.valueData != 0;
                } else if (a.valueType == AfwAxml.TYPE_STRING) {
                    animate = "true".equalsIgnoreCase(a.stringValue);
                } else if (a.valueType == AfwAxml.TYPE_REFERENCE && a.valueData != 0 && mContext != null && mContext.getResources() != null) {
                    animate = mContext.getResources().getBoolean(a.valueData);
                } else if (a.valueType == android.util.TypedValue.TYPE_ATTRIBUTE && a.valueData != 0 && mContext != null) {
                    android.util.TypedValue tv = new android.util.TypedValue();
                    if (mContext.getTheme().resolveAttribute(a.valueData, tv, true)) {
                        animate = (tv.type >= 0x10 && tv.type <= 0x12) && tv.data != 0;
                    }
                }
                if (animate) {
                    ((ViewGroup) v).setLayoutTransition(new android.animation.LayoutTransition());
                }
            }
        }

        ViewGroup.LayoutParams lp = null;
        if (parent != null) {
            try { lp = parent.generateLayoutParams(attrs); } catch (Throwable ignored) {}
        }
        if (parent instanceof LinearLayout && !(lp instanceof LinearLayout.LayoutParams)) {
            lp = new LinearLayout.LayoutParams(w, h, weight);
        } else if (lp == null) {
            lp = new ViewGroup.MarginLayoutParams(w, h);
        } else {
            if (w != ViewGroup.LayoutParams.WRAP_CONTENT) lp.width = w;
            if (h != ViewGroup.LayoutParams.WRAP_CONTENT) lp.height = h;
            if (lp instanceof LinearLayout.LayoutParams && weight > 0f) {
                ((LinearLayout.LayoutParams) lp).weight = weight;
            }
        }
        v.setLayoutParams(lp);

        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (AfwAxml.Node ch : node.children) {
                View cv = buildView(ch, vg);
                if (cv != null) vg.addView(cv);
            }
        }
        try { v.onFinishInflate(); } catch (Throwable t) {
            System.err.println("[afw] onFinishInflate warning <" + tag + ">: " + t);
        }
        return v;
    }

    private static void applyVisibility(View v, int raw) {
        if (raw == 1 || raw == View.INVISIBLE) v.setVisibility(View.INVISIBLE);
        else if (raw == 2 || raw == View.GONE) v.setVisibility(View.GONE);
        else v.setVisibility(View.VISIBLE);
    }

    private int decodeDim(AfwAxml.Attr a, int def) {
        if (a.valueType == AfwAxml.TYPE_INT_DEC || a.valueType == AfwAxml.TYPE_INT_HEX) return a.valueData;
        if (a.valueType == AfwAxml.TYPE_DIMENSION) {
            int mantissa = (a.valueData >> 8);
            int radix = (a.valueData >> 4) & 3;
            float val = mantissa;
            if (radix == 1) val /= (1 << 7);
            else if (radix == 2) val /= (1 << 15);
            else if (radix == 3) val /= (1 << 23);
            return Math.round(val);
        }
        if (a.valueType == android.util.TypedValue.TYPE_ATTRIBUTE && a.valueData != 0 && mContext != null) {
            android.util.TypedValue tv = new android.util.TypedValue();
            if (mContext.getTheme().resolveAttribute(a.valueData, tv, true)
                    && tv.type == android.util.TypedValue.TYPE_DIMENSION) {
                return android.util.TypedValue.complexToDimensionPixelSize(tv.data, mContext.getResources().getDisplayMetrics());
            }
        }
        if (a.valueType == AfwAxml.TYPE_REFERENCE && a.valueData != 0 && mContext != null && mContext.getResources() != null) {
            int d = mContext.getResources().getDimensionPixelSize(a.valueData);
            if (d != 0) return d;
        }
        return def;
    }
}
