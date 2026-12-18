package der.wegweiser.router

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier

@Composable
fun RouterHost(
    router: Router,
    modifier: Modifier = Modifier,
    content: @Composable (Route) -> Unit
) {
    val state by router.state.collectAsState()

    val transition = when (state.pendingTransition) {
        TransitionType.PUSH -> slideInHorizontally(
            animationSpec = tween(300),
            initialOffsetX = { it }
        ) togetherWith slideOutHorizontally(
            animationSpec = tween(300),
            targetOffsetX = { -it / 3 }
        )
        TransitionType.POP -> slideInHorizontally(
            animationSpec = tween(300),
            initialOffsetX = { -it }
        ) togetherWith slideOutHorizontally(
            animationSpec = tween(300),
            targetOffsetX = { it / 3 }
        )
        TransitionType.REPLACE, TransitionType.REPLACE_STACK ->
            fadeIn(tween(220)) togetherWith fadeOut(tween(220))
        null -> EnterTransition.None togetherWith ExitTransition.None
    }

    AnimatedContent(
        targetState = state.current,
        modifier = modifier,
        transitionSpec = { transition },
        label = "RouterHost"
    ) { route ->
        content(route)
    }
}

/**
 * Bindet System-Back an den Router. Aktiv, solange ein Stack existiert ODER ein
 * blockierendes Safety-Gate (Navigation, Pflicht-Consent) im Vordergrund steht.
 */
@Composable
fun RouterBackHandler(router: Router) {
    val state by router.state.collectAsState()
    val current = state.current
    val blocked = current is Route.ActiveNavigation ||
        (current is Route.ConsentModal && current.required)
    BackHandler(enabled = router.canGoBack || blocked) {
        router.onBackPressed()
    }
}
