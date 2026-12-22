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
import com.invisible.app.ui.screens.RelaxHeartScreen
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

    NavHost(
        navController = navController,
        startDestination = "home",
        enterTransition = { fadeIn(NavFadeSpec) + scaleIn(NavScaleSpec, initialScale = 0.88f) },
        exitTransition = { fadeOut(NavFadeSpec) + scaleOut(NavFadeSpec, targetScale = 1.10f) },
        popEnterTransition = { fadeIn(NavFadeSpec) + scaleIn(NavScaleSpec, initialScale = 1.10f) },
        popExitTransition = { fadeOut(NavFadeSpec) + scaleOut(NavFadeSpec, targetScale = 0.88f) }
    ) {
        composable("home") {
            HomeScreen(onNavigate = { route -> navController.navigate(route) { launchSingleTop = true } })
        }
        composable("device") { DeviceScreen(onBack = { navController.popBackStack() }) }
        composable("wifi") { WifiRadarScreen(onBack = { navController.popBackStack() }) }
        composable("bluetooth") { BluetoothScreen(onBack = { navController.popBackStack() }) }
        composable("gps") { GpsSonarScreen(onBack = { navController.popBackStack() }) }
        composable("cellular") { CellularScreen(onBack = { navController.popBackStack() }) }
        composable("weather") { WeatherScreen(onBack = { navController.popBackStack() }) }
        composable("compass") {
            CompassScreen(
                onBack = { navController.popBackStack() },
                onOpenAtlas = { navController.navigate("atlas") { launchSingleTop = true } }
            )
        }
        composable("atlas") { PlanetAtlasScreen(onBack = { navController.popBackStack() }) }
        composable("relax") { RelaxScreen(onBack = { navController.popBackStack() }, onOpen = { navController.navigate(it) }) }
        composable("relax_wisdom") { RelaxWisdomScreen(onBack = { navController.popBackStack() }) }
        composable("relax_heart") { RelaxHeartScreen(onBack = { navController.popBackStack() }) }
        composable("games") { GamesScreen(onBack = { navController.popBackStack() }) }
        composable("relax_voice") { RelaxVoiceScreen(onBack = { navController.popBackStack() }) }
        composable("relax_vocal") { RelaxVocalScreen(onBack = { navController.popBackStack() }, onOpen = { navController.navigate(it) }) }
        composable("relax_song") { RelaxSongScreen(onBack = { navController.popBackStack() }) }
        composable("relax_morse") { RelaxMorseScreen(onBack = { navController.popBackStack() }) }
        composable("relax_mandala") { RelaxMandalaScreen(onBack = { navController.popBackStack() }) }
        composable("iradio") { IRadioScreen(onBackPress = { navController.popBackStack() }, lifecycleOwner = LocalLifecycleOwner.current) }
        composable("settings") { SettingsScreen(onBack = { navController.popBackStack() }) }
        composable("mail") {
            MailScreen(
                onBack = { navController.popBackStack() },
                onSent = { navController.popBackStack() }
            )
        }
    }
}
