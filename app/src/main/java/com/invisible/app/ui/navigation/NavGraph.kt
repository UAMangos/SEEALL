package com.invisible.app.ui.navigation

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.compose.currentStateAsState
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.invisible.app.ui.screens.BluetoothScreen
import com.invisible.app.ui.screens.CellularScreen
import com.invisible.app.ui.screens.CompassScreen
import com.invisible.app.ui.screens.DeviceScreen
import com.invisible.app.ui.screens.GpsSonarScreen
import com.invisible.app.ui.screens.HomeScreen
import com.invisible.app.ui.screens.IRadioScreen
import com.invisible.app.ui.screens.MailScreen
import com.invisible.app.ui.screens.PlanetAtlasScreen
import com.invisible.app.ui.screens.CubePuzzleScreen
import com.invisible.app.ui.screens.GamesHubScreen
import com.invisible.app.ui.screens.GamesScreen
import com.invisible.app.ui.screens.PicturePuzzleScreen
import com.invisible.app.ui.screens.PuzzleMarathonScreen
import com.invisible.app.ui.screens.PipesPuzzleScreen
import com.invisible.app.ui.screens.PuzzleHubScreen
import com.invisible.app.ui.screens.RelaxMandalaScreen
import com.invisible.app.ui.screens.RelaxMorseScreen
import com.invisible.app.ui.screens.RelaxScreen
import com.invisible.app.ui.screens.RelaxVoiceScreen
import com.invisible.app.ui.screens.RelaxVocalScreen
import com.invisible.app.ui.screens.RelaxWisdomScreen
import com.invisible.app.ui.screens.SettingsScreen
import com.invisible.app.ui.screens.WeatherScreen
import com.invisible.app.ui.screens.WifiRadarScreen

// Пружинные переходы вместо tween: при предиктивном «Назад» (жест свайпа от края) экран
// следует за пальцем, а при отпускании плавно доезжает до конца или возвращается.
// Заданные параметры: dampingRatio = 0.85f (без переколбасываний), stiffness = Spring.StiffnessMediumLow
private val NavFadeSpec = spring<Float>(
    dampingRatio = 0.85f,
    stiffness = Spring.StiffnessMediumLow
)
private val NavScaleSpec = spring<Float>(
    dampingRatio = 0.85f,
    stiffness = Spring.StiffnessMediumLow
)

@Composable
fun AppNavGraph() {
    val navController = rememberNavController()
    // переход только с полностью открытого экрана: два быстрых нажатия не открывают два экрана
    val open: (String) -> Unit = { route ->
        if (navController.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) {
            navController.navigate(route) { launchSingleTop = true }
        }
    }
    // главный экран из стека не убираем: двойное «Назад» не оставляет пустой чёрный экран
    val back: () -> Unit = {
        if (navController.previousBackStackEntry != null) navController.popBackStack()
    }

    // пока идёт переход между экранами, касания не доходят ни до старого, ни до нового экрана
    val entry by navController.currentBackStackEntryAsState()
    val state = entry?.lifecycle?.currentStateAsState()?.value

    Box(Modifier.fillMaxSize()) {
    NavHost(
        navController = navController,
        startDestination = "home",
        enterTransition = { fadeIn(NavFadeSpec) + scaleIn(NavScaleSpec, initialScale = 0.88f) },
        exitTransition = { fadeOut(NavFadeSpec) + scaleOut(NavFadeSpec, targetScale = 1.10f) },
        popEnterTransition = { fadeIn(NavFadeSpec) + scaleIn(NavScaleSpec, initialScale = 1.10f) },
        popExitTransition = { fadeOut(NavFadeSpec) + scaleOut(NavFadeSpec, targetScale = 0.88f) }
    ) {
        composable("home") {
            HomeScreen(onNavigate = open)
        }
        composable("device") { DeviceScreen(onBack = back) }
        composable("wifi") { WifiRadarScreen(onBack = back) }
        composable("bluetooth") { BluetoothScreen(onBack = back) }
        composable("gps") { GpsSonarScreen(onBack = back) }
        composable("cellular") { CellularScreen(onBack = back) }
        composable("weather") { WeatherScreen(onBack = back) }
        composable("compass") {
            CompassScreen(
                onBack = back,
                onOpenAtlas = { open("atlas") }
            )
        }
        composable("atlas") { PlanetAtlasScreen(onBack = back) }
        composable("relax") { RelaxScreen(onBack = back, onOpen = open) }
        composable("relax_wisdom") { RelaxWisdomScreen(onBack = back) }
        composable("games") { GamesHubScreen(onBack = back, onOpen = open) }
        composable("games_monday") { GamesScreen(onBack = back) }
        composable("games_puzzles") { PuzzleHubScreen(onBack = back, onOpen = open) }
        composable("games_marathon") { PuzzleMarathonScreen(onBack = back) }
        composable("games_picture") { PicturePuzzleScreen(onBack = back) }
        composable("games_cube") { CubePuzzleScreen(onBack = back) }
        composable("games_pipes") { PipesPuzzleScreen(onBack = back) }
        composable("relax_voice") { RelaxVoiceScreen(onBack = back) }
        composable("relax_vocal") { RelaxVocalScreen(onBack = back, onOpen = open) }
        composable("relax_morse") { RelaxMorseScreen(onBack = back) }
        composable("relax_mandala") { RelaxMandalaScreen(onBack = back) }
        composable("iradio") { IRadioScreen(onBackPress = back, lifecycleOwner = LocalLifecycleOwner.current) }
        composable("settings") { SettingsScreen(onBack = back) }
        composable("mail") {
            MailScreen(
                onBack = back,
                onSent = back
            )
        }
    }
    if (state != null && state != Lifecycle.State.RESUMED) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        })
    }
    }
}
