package android.graphics;

public class DashPathEffectTest {
    private static int checks;
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }
    private static Path line(float length) {
        Path p = new Path(); p.moveTo(0,0); p.lineTo(length,0); return p;
    }
    private static void point(Path p, int i, int cmd, float x, float y) {
        check(p != null && p.mCmds.size() > i && p.mCmds.get(i)[0] == cmd &&
              Math.abs(p.mPts.get(i)[0]-x)<0.001f && Math.abs(p.mPts.get(i)[1]-y)<0.001f,
              "path point "+i);
    }
    private static void invalid(float[] intervals,float phase) {
        boolean rejected=false;
        try { new DashPathEffect(intervals,phase); } catch (IllegalArgumentException e) { rejected=true; }
        check(rejected,"invalid pattern");
    }
    public static void main(String[] args) {
        float[] pattern={4,2};
        DashPathEffect effect=new DashPathEffect(pattern,0);
        pattern[0]=99;
        Path p=effect.apply(line(14));
        check(p!=null && p.mCmds.size()==6,"three dashes");
        point(p,0,Path.CMD_MOVE,0,0); point(p,1,Path.CMD_LINE,4,0);
        point(p,2,Path.CMD_MOVE,6,0); point(p,3,Path.CMD_LINE,10,0);
        point(p,4,Path.CMD_MOVE,12,0); point(p,5,Path.CMD_LINE,14,0);
        p=new DashPathEffect(new float[]{4,2},-2).apply(line(8));
        point(p,0,Path.CMD_MOVE,2,0); point(p,1,Path.CMD_LINE,6,0);
        p=new DashPathEffect(new float[]{4,2},8).apply(line(8));
        point(p,0,Path.CMD_MOVE,0,0); point(p,1,Path.CMD_LINE,2,0);
        Path corner=new Path(); corner.moveTo(0,0); corner.lineTo(3,0); corner.lineTo(3,5);
        p=effect.apply(corner);
        point(p,0,Path.CMD_MOVE,0,0); point(p,1,Path.CMD_LINE,3,0);
        point(p,2,Path.CMD_LINE,3,1); point(p,3,Path.CMD_MOVE,3,3); point(p,4,Path.CMD_LINE,3,5);
        Path contours=new Path(); contours.moveTo(0,0); contours.lineTo(3,0);
        contours.moveTo(10,10); contours.lineTo(18,10);
        p=effect.apply(contours);
        point(p,2,Path.CMD_MOVE,10,10); point(p,3,Path.CMD_LINE,14,10);
        Path closed=new Path(); closed.moveTo(0,0); closed.lineTo(3,0); closed.close();
        p=effect.apply(closed);
        point(p,2,Path.CMD_LINE,2,0);
        invalid(null,0); invalid(new float[]{2},0); invalid(new float[]{1,2,3},0);
        invalid(new float[]{0,2},0); invalid(new float[]{-1,2},0);
        invalid(new float[]{Float.NaN,2},0); invalid(new float[]{1,Float.POSITIVE_INFINITY},0);
        invalid(new float[]{1,2},Float.NaN);
        check(effect.apply(line(Float.POSITIVE_INFINITY))==null,"nonfinite path");
        check(new DashPathEffect(new float[]{0.0001f,0.0001f},0).apply(line(1000))==null,"bounded work");
        check(effect.apply(line(0)).isEmpty(),"zero length");
        System.out.println("DashPathEffectTest: "+checks+" passed");
    }
}
