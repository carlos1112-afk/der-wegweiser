package der.wegweiser.router

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/**
 * Zeigt den aktuellen Screen. Ein neuer Screen blendet über dem stehenden alten ein: Was auf beiden
 * an derselben Stelle liegt, bleibt dabei unverändert sichtbar. [instant] schaltet ohne Übergang um.
 */
@Composable
fun RouterHost(
    router: Router,
    modifier: Modifier = Modifier,
    instant: (Route) -> Boolean = { false },
    content: @Composable (Route) -> Unit
) {
    val state by router.state.collectAsState()
    // Der jeweils neueste Screen liegt oben, auch wenn ein Wechsel den vorigen unterbricht.
    val layer = remember { floatArrayOf(0f) }

    AnimatedContent(
        targetState = state.current,
        modifier = modifier,
        transitionSpec = {
            layer[0] += 1f
            if (state.pendingTransition == null || instant(targetState)) {
                ContentTransform(EnterTransition.None, ExitTransition.None, layer[0], null)
            } else {
                ContentTransform(fadeIn(tween(FADE_MS)), ExitTransition.KeepUntilTransitionsFinished, layer[0], null)
            }
        },
        label = "RouterHost"
    ) { route ->
        content(route)
    }
}

private const val FADE_MS = 200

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
