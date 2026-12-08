package com.afw;

import android.content.res.XmlResourceParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import org.xmlpull.v1.XmlPullParserException;

/**
 * Pure-Java XmlResourceParser backed by a parsed AfwAxml.Node tree.
 * Enables MenuInflater, BottomNavigationView, PreferenceInflater, and drawable/anim XML
 * parsers to read real binary AXML resources from APKs without native AssetManager JNI.
 */
public final class AfwXmlResourceParser implements XmlResourceParser, AfwNodeHolder {
    private static final class Event {
        final int type;
        final AfwAxml.Node node;
        final int depth;

        Event(int type, AfwAxml.Node node, int depth) {
            this.type = type;
            this.node = node;
            this.depth = depth;
        }
    }

    private final List<Event> mEvents = new ArrayList<>();
    private int mCursor = 0;

    public AfwXmlResourceParser(AfwAxml.Node root) {
        mEvents.add(new Event(START_DOCUMENT, null, 0));
        if (root != null) {
            flatten(root, 1);
        }
        mEvents.add(new Event(END_DOCUMENT, null, 0));
    }

    private void flatten(AfwAxml.Node node, int depth) {
        mEvents.add(new Event(START_TAG, node, depth));
        for (AfwAxml.Node child : node.children) {
            flatten(child, depth + 1);
        }
        mEvents.add(new Event(END_TAG, node, depth));
    }

    private Event cur() {
        return mEvents.get(Math.min(mCursor, mEvents.size() - 1));
    }

    @Override
    public AfwAxml.Node getAfwNode() {
        Event e = cur();
        return e.type == START_TAG ? e.node : null;
    }

    @Override public void close() {}
    @Override public void setFeature(String name, boolean state) throws XmlPullParserException {}
    @Override public boolean getFeature(String name) { return false; }
    @Override public void setProperty(String name, Object value) throws XmlPullParserException {}
    @Override public Object getProperty(String name) { return null; }
    @Override public void setInput(Reader in) throws XmlPullParserException {}
    @Override public void setInput(InputStream inputStream, String inputEncoding) throws XmlPullParserException {}
    @Override public String getInputEncoding() { return "UTF-8"; }
    @Override public void defineEntityReplacementText(String entityName, String replacementText) {}
    @Override public int getNamespaceCount(int depth) { return 0; }
    @Override public String getNamespacePrefix(int pos) { return null; }
    @Override public String getNamespaceUri(int pos) { return null; }
    @Override public String getNamespace(String prefix) { return null; }
    @Override public int getDepth() { return cur().depth; }
    @Override public String getPositionDescription() {
        Event e = cur();
        return e.node != null ? ("<" + e.node.tag + ">") : "afw-xml";
    }
    @Override public int getLineNumber() { return mCursor; }
    @Override public int getColumnNumber() { return 0; }
    @Override public boolean isWhitespace() { return false; }
    @Override public String getText() { return null; }
    @Override public char[] getTextCharacters(int[] holderForStartAndLength) { return null; }
    @Override public String getNamespace() { return ""; }
    @Override public String getName() {
        Event e = cur();
        return e.node != null ? e.node.tag : null;
    }
    @Override public String getPrefix() { return null; }
    @Override public boolean isEmptyElementTag() {
        Event e = cur();
        return e.type == START_TAG && e.node != null && e.node.children.isEmpty();
    }

    @Override
    public int getAttributeCount() {
        AfwAxml.Node n = getAfwNode();
        return n != null ? n.attrs.size() : -1;
    }

    @Override
    public String getAttributeNamespace(int index) {
        AfwAxml.Node n = getAfwNode();
        if (n == null || index < 0 || index >= n.attrs.size()) return "";
        int resId = n.attrs.get(index).resourceId;
        return (resId >= 0x01000000 && resId < 0x02000000)
            ? "http://schemas.android.com/apk/res/android"
            : "http://schemas.android.com/apk/res-auto";
    }

    @Override
    public String getAttributeName(int index) {
        AfwAxml.Node n = getAfwNode();
        return (n != null && index >= 0 && index < n.attrs.size()) ? n.attrs.get(index).name : null;
    }

    @Override public String getAttributePrefix(int index) { return null; }
    @Override public String getAttributeType(int index) { return "CDATA"; }
    @Override public boolean isAttributeDefault(int index) { return false; }

    private static String formatAttrValue(AfwAxml.Attr a) {
        if (a == null) return null;
        if (a.stringValue != null) return a.stringValue;
        if (a.valueType == AfwAxml.TYPE_INT_BOOLEAN) return a.valueData != 0 ? "true" : "false";
        if (a.valueType >= 0x1c && a.valueType <= 0x1f) return String.format("#%08x", a.valueData);
        if (a.valueType == AfwAxml.TYPE_REFERENCE) return "@" + a.valueData;
        if (a.valueType == 0x02) return "?" + a.valueData;
        if (a.valueType == AfwAxml.TYPE_FLOAT) return Float.toString(Float.intBitsToFloat(a.valueData));
        return Integer.toString(a.valueData);
    }

    @Override
    public String getAttributeValue(int index) {
        AfwAxml.Node n = getAfwNode();
        if (n == null || index < 0 || index >= n.attrs.size()) return null;
        return formatAttrValue(n.attrs.get(index));
    }

    @Override
    public String getAttributeValue(String namespace, String name) {
        AfwAxml.Node n = getAfwNode();
        AfwAxml.Attr a = (n != null && name != null) ? n.attr(name) : null;
        return formatAttrValue(a);
    }

    @Override public int getEventType() { return cur().type; }

    @Override
    public int next() throws XmlPullParserException, IOException {
        if (mCursor + 1 < mEvents.size()) mCursor++;
        return cur().type;
    }

    @Override public int nextToken() throws XmlPullParserException, IOException { return next(); }

    @Override
    public void require(int type, String namespace, String name) throws XmlPullParserException, IOException {
        if (getEventType() != type || (name != null && !name.equals(getName()))) {
            throw new XmlPullParserException("Expected " + name);
        }
    }

    @Override public String nextText() throws XmlPullParserException, IOException { return ""; }

    @Override
    public int nextTag() throws XmlPullParserException, IOException {
        int ev = next();
        while (ev != START_TAG && ev != END_TAG && ev != END_DOCUMENT) {
            ev = next();
        }
        return ev;
    }

    @Override
    public int getAttributeNameResource(int index) {
        AfwAxml.Node n = getAfwNode();
        return (n != null && index >= 0 && index < n.attrs.size()) ? n.attrs.get(index).resourceId : 0;
    }

    @Override public int getAttributeListValue(String ns, String attr, String[] opts, int def) { return def; }
    @Override public boolean getAttributeBooleanValue(String ns, String attr, boolean def) {
        AfwAxml.Node n = getAfwNode();
        AfwAxml.Attr a = n != null ? n.attr(attr) : null;
        return a != null ? (a.valueData != 0) : def;
    }
    @Override public int getAttributeResourceValue(String ns, String attr, int def) {
        AfwAxml.Node n = getAfwNode();
        AfwAxml.Attr a = n != null ? n.attr(attr) : null;
        return (a != null && a.valueType == AfwAxml.TYPE_REFERENCE) ? a.valueData : def;
    }
    @Override public int getAttributeIntValue(String ns, String attr, int def) {
        AfwAxml.Node n = getAfwNode();
        AfwAxml.Attr a = n != null ? n.attr(attr) : null;
        return a != null ? a.valueData : def;
    }
    @Override public int getAttributeUnsignedIntValue(String ns, String attr, int def) { return getAttributeIntValue(ns, attr, def); }
    @Override public float getAttributeFloatValue(String ns, String attr, float def) {
        AfwAxml.Node n = getAfwNode();
        AfwAxml.Attr a = n != null ? n.attr(attr) : null;
        return (a != null && a.valueType == AfwAxml.TYPE_FLOAT) ? Float.intBitsToFloat(a.valueData) : def;
    }
    @Override public int getAttributeListValue(int idx, String[] opts, int def) { return def; }
    @Override public boolean getAttributeBooleanValue(int idx, boolean def) {
        AfwAxml.Node n = getAfwNode();
        return (n != null && idx >= 0 && idx < n.attrs.size()) ? (n.attrs.get(idx).valueData != 0) : def;
    }
    @Override public int getAttributeResourceValue(int idx, int def) {
        AfwAxml.Node n = getAfwNode();
        if (n == null || idx < 0 || idx >= n.attrs.size()) return def;
        AfwAxml.Attr a = n.attrs.get(idx);
        return (a.valueType == AfwAxml.TYPE_REFERENCE) ? a.valueData : def;
    }
    @Override public int getAttributeIntValue(int idx, int def) {
        AfwAxml.Node n = getAfwNode();
        return (n != null && idx >= 0 && idx < n.attrs.size()) ? n.attrs.get(idx).valueData : def;
    }
    @Override public int getAttributeUnsignedIntValue(int idx, int def) { return getAttributeIntValue(idx, def); }
    @Override public float getAttributeFloatValue(int idx, float def) {
        AfwAxml.Node n = getAfwNode();
        if (n == null || idx < 0 || idx >= n.attrs.size()) return def;
        AfwAxml.Attr a = n.attrs.get(idx);
        return a.valueType == AfwAxml.TYPE_FLOAT ? Float.intBitsToFloat(a.valueData) : def;
    }
    @Override public String getIdAttribute() { return getAttributeValue(null, "id"); }
    @Override public String getClassAttribute() { return getAttributeValue(null, "class"); }
    @Override public int getIdAttributeResourceValue(int def) { return getAttributeResourceValue(null, "id", def); }
    @Override public int getStyleAttribute() { return getAttributeResourceValue(null, "style", 0); }
}
