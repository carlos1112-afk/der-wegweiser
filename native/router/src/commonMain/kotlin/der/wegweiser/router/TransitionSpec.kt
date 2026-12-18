package der.wegweiser.router

/**
 * Platform-agnostic definition of transition specifications for route changes.
 * Each platform maps these to its own animation primitives.
 */
enum class TransitionSpec {

    /** Slide from the right (push). */
    SLIDE_FROM_RIGHT,

    /** Slide to the right (pop). */
    SLIDE_TO_RIGHT,

    /** Fade in / fade out. */
    FADE,

    /** No animation. */
    NONE,

    /** Modal-style slide from bottom. */
    SLIDE_FROM_BOTTOM,

    /** Modal-style slide to bottom (dismiss). */
    SLIDE_TO_BOTTOM;

    companion object {
        fun forDirection(direction: TransitionDirection): TransitionSpec = when (direction) {
            TransitionDirection.FORWARD -> SLIDE_FROM_RIGHT
            TransitionDirection.BACKWARD -> SLIDE_TO_RIGHT
        }
    }
}