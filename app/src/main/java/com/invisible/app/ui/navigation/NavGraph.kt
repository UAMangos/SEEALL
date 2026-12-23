package com.invisible.app.ui.navigation

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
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
import com.invisible.app.ui.screens.RelaxPhotoScreen
import com.invisible.app.ui.screens.GamesScreen
import com.invisible.app.ui.screens.RelaxMandalaScreen
import com.invisible.app.ui.screens.RelaxMorseScreen
import com.invisible.app.ui.screens.RelaxScreen
import com.invisible.app.ui.screens.RelaxSongScreen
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
        composable("games") { GamesScreen(onBack = back) }
        composable("relax_voice") { RelaxVoiceScreen(onBack = back) }
        composable("relax_vocal") { RelaxVocalScreen(onBack = back, onOpen = open) }
        composable("relax_song") { RelaxSongScreen(onBack = back) }
        composable("relax_morse") { RelaxMorseScreen(onBack = back) }
        composable("relax_mandala") { RelaxMandalaScreen(onBack = back) }
        composable("relax_photo") { RelaxPhotoScreen(onBack = back) }
        composable("iradio") { IRadioScreen(onBackPress = back, lifecycleOwner = LocalLifecycleOwner.current) }
        composable("settings") { SettingsScreen(onBack = back) }
        composable("mail") {
            MailScreen(
                onBack = back,
                onSent = back
            )
        }
    }
}
