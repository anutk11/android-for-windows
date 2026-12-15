package android.util;

import android.graphics.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java android.util.PathParser replacing native libandroid_runtime PathParser.nParseStringForPath.
 * Supports full SVG path data syntax (M/m, L/l, H/h, V/v, C/c, S/s, Q/q, T/t, A/a, Z/z) for
 * Material 3 MotionUtils/PathInterpolator, VectorDrawable, and AnimatedVectorDrawable.
 */
public class PathParser {
    public static final class PathDataNode {
        public char mType;
        public float[] mParams;

        public PathDataNode(char type, float[] params) {
            mType = type;
            mParams = params != null ? params : new float[0];
        }

        public PathDataNode(PathDataNode n) {
            mType = n.mType;
            mParams = n.mParams.clone();
        }

        public static void nodesToPath(PathDataNode[] nodes, Path path) {
            if (nodes == null || path == null) return;
            float[] current = new float[6];
            char previousCommand = 'm';
            for (PathDataNode node : nodes) {
                addCommand(path, current, previousCommand, node.mType, node.mParams);
                previousCommand = node.mType;
            }
        }
    }

    public static class PathData {
        String mPathString;
        PathDataNode[] mNodes;

        public PathData() {
            mPathString = "";
            mNodes = new PathDataNode[0];
        }

        public PathData(PathData data) {
            setPathData(data);
        }

        public PathData(String pathString) {
            mPathString = pathString != null ? pathString : "";
            mNodes = createNodesFromPathData(mPathString);
        }

        public long getNativePtr() { return 0L; }

        public void setPathData(PathData source) {
            if (source == null) {
                mPathString = "";
                mNodes = new PathDataNode[0];
            } else {
                mPathString = source.mPathString;
                mNodes = deepCopyNodes(source.mNodes);
            }
        }
    }

    public static Path createPathFromPathData(String pathString) {
        if (pathString == null) {
            throw new IllegalArgumentException("Path string can not be null.");
        }
        Path path = new Path();
        PathDataNode[] nodes = createNodesFromPathData(pathString);
        PathDataNode.nodesToPath(nodes, path);
        return path;
    }

    public static void createPathFromPathData(Path outPath, PathData data) {
        if (outPath == null || data == null) return;
        outPath.rewind();
        if (data.mNodes != null) {
            PathDataNode.nodesToPath(data.mNodes, outPath);
        }
    }

    public static boolean canMorph(PathData pathDataFrom, PathData pathDataTo) {
        if (pathDataFrom == null || pathDataTo == null) return false;
        return canMorph(pathDataFrom.mNodes, pathDataTo.mNodes);
    }

    public static boolean canMorph(PathDataNode[] nodesFrom, PathDataNode[] nodesTo) {
        if (nodesFrom == null || nodesTo == null || nodesFrom.length != nodesTo.length) return false;
        for (int i = 0; i < nodesFrom.length; i++) {
            if (nodesFrom[i].mType != nodesTo[i].mType
                    || nodesFrom[i].mParams.length != nodesTo[i].mParams.length) {
                return false;
            }
        }
        return true;
    }

    public static boolean interpolatePathData(PathData outData, PathData fromData, PathData toData, float fraction) {
        if (outData == null || !canMorph(fromData, toData)) return false;
        PathDataNode[] out = new PathDataNode[fromData.mNodes.length];
        for (int i = 0; i < out.length; i++) {
            float[] a = fromData.mNodes[i].mParams;
            float[] b = toData.mNodes[i].mParams;
            float[] p = new float[a.length];
            for (int j = 0; j < a.length; j++) {
                p[j] = a[j] * (1f - fraction) + b[j] * fraction;
            }
            out[i] = new PathDataNode(fromData.mNodes[i].mType, p);
        }
        outData.mNodes = out;
        return true;
    }

    public static PathDataNode[] deepCopyNodes(PathDataNode[] source) {
        if (source == null) return null;
        PathDataNode[] copy = new PathDataNode[source.length];
        for (int i = 0; i < source.length; i++) {
            copy[i] = new PathDataNode(source[i]);
        }
        return copy;
    }

    public static PathDataNode[] createNodesFromPathData(String pathData) {
        if (pathData == null) return new PathDataNode[0];
        List<PathDataNode> list = new ArrayList<>();
        int start = 0;
        int end = 1;
        int len = pathData.length();
        while (end < len) {
            end = nextStart(pathData, end);
            String s = pathData.substring(start, end).trim();
            if (!s.isEmpty()) {
                float[] val = getFloats(s);
                list.add(new PathDataNode(s.charAt(0), val));
            }
            start = end;
            end++;
        }
        if ((end - start) == 1 && start < len) {
            char c = pathData.charAt(start);
            if (!Character.isWhitespace(c)) {
                list.add(new PathDataNode(c, new float[0]));
            }
        }
        return list.toArray(new PathDataNode[0]);
    }

    private static int nextStart(String s, int end) {
        int len = s.length();
        while (end < len) {
            char c = s.charAt(end);
            if ((((c - 'A') * (c - 'Z') <= 0) || ((c - 'a') * (c - 'z') <= 0))
                    && c != 'e' && c != 'E') {
                return end;
            }
            end++;
        }
        return end;
    }

    private static float[] getFloats(String s) {
        char cmd = s.charAt(0);
        if (cmd == 'z' || cmd == 'Z') return new float[0];
        boolean isArc = (cmd == 'a' || cmd == 'A');
        List<Float> results = new ArrayList<>();
        int len = s.length();
        int startPosition = 1;
        while (startPosition < len) {
            while (startPosition < len && (s.charAt(startPosition) == ' ' || s.charAt(startPosition) == ','
                    || s.charAt(startPosition) == '\t' || s.charAt(startPosition) == '\n'
                    || s.charAt(startPosition) == '\r')) {
                startPosition++;
            }
            if (startPosition >= len) break;
            // SVG arc grammar: parameters 3 (large-arc-flag) and 4 (sweep-flag) in each 7-tuple
            // are single '0'/'1' flags with no required delimiter before the next parameter.
            if (isArc) {
                int mod = results.size() % 7;
                if (mod == 3 || mod == 4) {
                    char fc = s.charAt(startPosition);
                    if (fc == '0' || fc == '1') {
                        results.add(fc == '1' ? 1f : 0f);
                        startPosition++;
                        if (startPosition < len && (s.charAt(startPosition) == ' ' || s.charAt(startPosition) == ','
                                || s.charAt(startPosition) == '\t' || s.charAt(startPosition) == '\n'
                                || s.charAt(startPosition) == '\r')) {
                            startPosition++;
                        }
                        continue;
                    }
                }
            }
            int idx = startPosition;
            boolean foundSeparator = false;
            boolean secondDot = false;
            boolean isExp = false;
            for (; idx < len; idx++) {
                boolean prevExp = isExp;
                isExp = false;
                char cur = s.charAt(idx);
                switch (cur) {
                    case ' ':
                    case ',':
                    case '\t':
                    case '\n':
                    case '\r':
                        foundSeparator = true;
                        break;
                    case '-':
                    case '+':
                        if (idx != startPosition && !prevExp) {
                            foundSeparator = true;
                        }
                        break;
                    case '.':
                        if (!secondDot) secondDot = true;
                        else foundSeparator = true;
                        break;
                    case 'e':
                    case 'E':
                        isExp = true;
                        secondDot = true; // exponents cannot contain a decimal point
                        break;
                    default:
                        break;
                }
                if (foundSeparator) break;
            }
            if (idx > startPosition) {
                try {
                    results.add(Float.parseFloat(s.substring(startPosition, idx)));
                } catch (NumberFormatException ignored) {}
            }
            startPosition = idx;
            if (startPosition < len && (s.charAt(startPosition) == ' ' || s.charAt(startPosition) == ','
                    || s.charAt(startPosition) == '\t' || s.charAt(startPosition) == '\n'
                    || s.charAt(startPosition) == '\r')) {
                startPosition++;
            }
        }
        float[] out = new float[results.size()];
        for (int i = 0; i < out.length; i++) out[i] = results.get(i);
        return out;
    }

    private static void addCommand(Path path, float[] current, char previousCmd, char cmd, float[] val) {
        int incr = 2;
        float cx = current[0], cy = current[1];
        float ctrlX = current[2], ctrlY = current[3];
        float startX = current[4], startY = current[5];

        switch (cmd) {
            case 'z':
            case 'Z':
                path.close();
                cx = startX; cy = startY;
                ctrlX = startX; ctrlY = startY;
                path.moveTo(cx, cy);
                current[0] = cx; current[1] = cy;
                current[2] = ctrlX; current[3] = ctrlY;
                return;
            case 'm': case 'M': case 'l': case 'L': case 't': case 'T': incr = 2; break;
            case 'h': case 'H': case 'v': case 'V': incr = 1; break;
            case 'c': case 'C': incr = 6; break;
            case 's': case 'S': case 'q': case 'Q': incr = 4; break;
            case 'a': case 'A': incr = 7; break;
            default: return;
        }

        for (int k = 0; k + incr <= val.length; k += incr) {
            switch (cmd) {
                case 'm':
                    cx += val[k]; cy += val[k + 1];
                    if (k > 0) path.lineTo(cx, cy);
                    else { path.moveTo(cx, cy); startX = cx; startY = cy; }
                    break;
                case 'M':
                    cx = val[k]; cy = val[k + 1];
                    if (k > 0) path.lineTo(cx, cy);
                    else { path.moveTo(cx, cy); startX = cx; startY = cy; }
                    break;
                case 'l':
                    cx += val[k]; cy += val[k + 1];
                    path.lineTo(cx, cy);
                    break;
                case 'L':
                    cx = val[k]; cy = val[k + 1];
                    path.lineTo(cx, cy);
                    break;
                case 'h':
                    cx += val[k];
                    path.lineTo(cx, cy);
                    break;
                case 'H':
                    cx = val[k];
                    path.lineTo(cx, cy);
                    break;
                case 'v':
                    cy += val[k];
                    path.lineTo(cx, cy);
                    break;
                case 'V':
                    cy = val[k];
                    path.lineTo(cx, cy);
                    break;
                case 'c':
                    path.cubicTo(cx + val[k], cy + val[k + 1],
                                 cx + val[k + 2], cy + val[k + 3],
                                 cx + val[k + 4], cy + val[k + 5]);
                    ctrlX = cx + val[k + 2]; ctrlY = cy + val[k + 3];
                    cx += val[k + 4]; cy += val[k + 5];
                    break;
                case 'C':
                    path.cubicTo(val[k], val[k + 1], val[k + 2], val[k + 3], val[k + 4], val[k + 5]);
                    ctrlX = val[k + 2]; ctrlY = val[k + 3];
                    cx = val[k + 4]; cy = val[k + 5];
                    break;
                case 's': {
                    float rx = 0f, ry = 0f;
                    if (previousCmd == 'c' || previousCmd == 's' || previousCmd == 'C' || previousCmd == 'S') {
                        rx = cx - ctrlX; ry = cy - ctrlY;
                    }
                    path.cubicTo(cx + rx, cy + ry, cx + val[k], cy + val[k + 1], cx + val[k + 2], cy + val[k + 3]);
                    ctrlX = cx + val[k]; ctrlY = cy + val[k + 1];
                    cx += val[k + 2]; cy += val[k + 3];
                    break;
                }
                case 'S': {
                    float rx = cx, ry = cy;
                    if (previousCmd == 'c' || previousCmd == 's' || previousCmd == 'C' || previousCmd == 'S') {
                        rx = 2 * cx - ctrlX; ry = 2 * cy - ctrlY;
                    }
                    path.cubicTo(rx, ry, val[k], val[k + 1], val[k + 2], val[k + 3]);
                    ctrlX = val[k]; ctrlY = val[k + 1];
                    cx = val[k + 2]; cy = val[k + 3];
                    break;
                }
                case 'q':
                    path.quadTo(cx + val[k], cy + val[k + 1], cx + val[k + 2], cy + val[k + 3]);
                    ctrlX = cx + val[k]; ctrlY = cy + val[k + 1];
                    cx += val[k + 2]; cy += val[k + 3];
                    break;
                case 'Q':
                    path.quadTo(val[k], val[k + 1], val[k + 2], val[k + 3]);
                    ctrlX = val[k]; ctrlY = val[k + 1];
                    cx = val[k + 2]; cy = val[k + 3];
                    break;
                case 't': {
                    float rx = 0f, ry = 0f;
                    if (previousCmd == 'q' || previousCmd == 't' || previousCmd == 'Q' || previousCmd == 'T') {
                        rx = cx - ctrlX; ry = cy - ctrlY;
                    }
                    path.quadTo(cx + rx, cy + ry, cx + val[k], cy + val[k + 1]);
                    ctrlX = cx + rx; ctrlY = cy + ry;
                    cx += val[k]; cy += val[k + 1];
                    break;
                }
                case 'T': {
                    float rx = cx, ry = cy;
                    if (previousCmd == 'q' || previousCmd == 't' || previousCmd == 'Q' || previousCmd == 'T') {
                        rx = 2 * cx - ctrlX; ry = 2 * cy - ctrlY;
                    }
                    path.quadTo(rx, ry, val[k], val[k + 1]);
                    ctrlX = rx; ctrlY = ry;
                    cx = val[k]; cy = val[k + 1];
                    break;
                }
                case 'a':
                    cx += val[k + 5]; cy += val[k + 6];
                    path.lineTo(cx, cy);
                    ctrlX = cx; ctrlY = cy;
                    break;
                case 'A':
                    cx = val[k + 5]; cy = val[k + 6];
                    path.lineTo(cx, cy);
                    ctrlX = cx; ctrlY = cy;
                    break;
            }
            previousCmd = cmd;
        }
        current[0] = cx; current[1] = cy;
        current[2] = ctrlX; current[3] = ctrlY;
        current[4] = startX; current[5] = startY;
    }
}
