package app.kusz.offka.surface

import android.animation.ValueAnimator
import org.robolectric.util.ReflectionHelpers

/** As "Usuń animacje" in Android's settings does. */
internal fun setAnimations(on: Boolean) {
    ReflectionHelpers.callStaticMethod<Unit>(
        ValueAnimator::class.java,
        "setDurationScale",
        ReflectionHelpers.ClassParameter.from(Float::class.javaPrimitiveType, if (on) 1f else 0f),
    )
}
