package android.animation;

import android.content.Context;
import android.content.res.Resources;

/**
 * Pure-Java override for android.animation.AnimatorInflater placed ahead of Android 14
 * framework.jar so AppBarLayout and Material views never invoke hidden
 * Resources.getStateListAnimatorCache() on AFW's pure-Java Resources.
 */
public class AnimatorInflater {
    public AnimatorInflater() {}

    public static Animator loadAnimator(Context context, int id) throws Resources.NotFoundException {
        return new AnimatorSet();
    }

    public static StateListAnimator loadStateListAnimator(Context context, int id)
            throws Resources.NotFoundException {
        return null;
    }
}
