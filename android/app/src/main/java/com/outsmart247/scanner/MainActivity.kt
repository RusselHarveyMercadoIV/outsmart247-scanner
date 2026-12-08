package com.outsmart247.scanner

import com.outsmart247.scanner.ui.common.LocalFeedback
import com.outsmart247.scanner.ui.common.Cue
import com.outsmart247.scanner.data.UpdateState
import androidx.compose.runtime.CompositionLocalProvider
import android.media.AudioManager
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import android.graphics.Color
import androidx.activity.SystemBarStyle
import com.outsmart247.scanner.ui.checkout.PayScreen
import com.outsmart247.scanner.ui.checkout.PrintScreen
import com.outsmart247.scanner.ui.common.SystemBars
import android.net.Uri
import android.os.Bundle
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.outsmart247.scanner.data.SyncScheduler
import kotlinx.coroutines.launch
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.outsmart247.scanner.ui.checkout.CheckoutScreen
import com.outsmart247.scanner.ui.checkout.HeldScreen
import com.outsmart247.scanner.ui.checkout.HoldScreen
import com.outsmart247.scanner.ui.checkout.InvoiceScreen
import com.outsmart247.scanner.ui.checkout.TerminalScreen
import com.outsmart247.scanner.ui.gcash.GcashScreen
import com.outsmart247.scanner.ui.gcash.LoadScreen
import com.outsmart247.scanner.ui.gcash.SettlementScreen
import com.outsmart247.scanner.ui.uploads.UploadsScreen
import com.outsmart247.scanner.ui.link.LinkScreen
import com.outsmart247.scanner.ui.scan.ScanScreen
import com.outsmart247.scanner.ui.search.SearchScreen
import com.outsmart247.scanner.ui.settings.SettingsScreen
import com.outsmart247.scanner.ui.theme.ScannerTheme

object Routes {
    const val SCAN = "scan"
    const val SEARCH = "search"
    const val CHECKOUT = "checkout"
    const val PAY = "pay"
    const val HOLD = "hold"
    const val HELD = "held"
    const val INVOICE = "invoice"
    const val TERMINAL = "terminal"
    const val SETTLEMENT = "settlement"
    const val PRINT = "print"
    const val PICK = "pick"
    const val GCASH = "gcash"
    const val LOAD = "load"
    const val UPLOADS = "uploads"
    const val SETTINGS = "settings"
    const val LINK = "link?barcode={barcode}&product={product}"

    /** Start from a scanned barcode or from a product. */
    fun link(barcode: String? = null, productId: String? = null): String {
        val args = listOfNotNull(barcode?.let { "barcode=${Uri.encode(it)}" }, productId?.let { "product=${Uri.encode(it)}" })
        return if (args.isEmpty()) "link" else "link?" + args.joinToString("&")
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        val container = (application as ScannerApp).container
        volumeControlStream = AudioManager.STREAM_MUSIC // the volume keys set how loud the app's sounds are
        lifecycleScope.launch {
            container.updater.state.map { it is UpdateState.ReadyToInstall }.distinctUntilChanged().drop(1)
                .collect { if (it) container.feedback.play(Cue.SAVED) }
        }
        setContent {
            CompositionLocalProvider(LocalFeedback provides container.feedback::play) { ScannerTheme {
                val nav = rememberNavController()
                NavHost(navController = nav, startDestination = Routes.SCAN) {
                    composable(Routes.SCAN) {
                        SystemBars(lightIcons = true)
                        ScanScreen(container, onNavigate = { nav.navigate(it) { launchSingleTop = true } })
                    }
                    composable(Routes.SEARCH) {
                        SystemBars(lightIcons = false)
                        SearchScreen(
                            container,
                            onBack = { nav.popBackStack() },
                            onProduct = { nav.navigate(Routes.link(productId = it.id)) { launchSingleTop = true } },
                        )
                    }
                    composable(
                        Routes.LINK,
                        arguments = listOf(
                            navArgument("barcode") { nullable = true; defaultValue = null },
                            navArgument("product") { nullable = true; defaultValue = null },
                        ),
                    ) { entry ->
                        LinkScreen(
                            container,
                            barcode = entry.arguments?.getString("barcode"),
                            productId = entry.arguments?.getString("product"),
                            onBack = { nav.popBackStack() },
                        )
                    }
                    composable(Routes.CHECKOUT) {
                        SystemBars(lightIcons = true)
                        CheckoutScreen(
                            container,
                            onNavigate = { nav.navigate(it) { launchSingleTop = true } },
                            onBack = { nav.popBackStack() },
                        )
                    }
                    composable(Routes.PAY) {
                        PayScreen(
                            container,
                            onBack = { nav.popBackStack(Routes.PAY, inclusive = true) },
                            onDone = { nav.popBackStack(Routes.PAY, inclusive = true) },
                        )
                    }
                    composable(Routes.HOLD) {
                        SystemBars(lightIcons = false)
                        HoldScreen(container, onBack = { nav.popBackStack(Routes.HOLD, inclusive = true) })
                    }
                    composable(Routes.HELD) {
                        SystemBars(lightIcons = false)
                        HeldScreen(container, onBack = { nav.popBackStack(Routes.HELD, inclusive = true) })
                    }
                    composable(Routes.INVOICE) {
                        SystemBars(lightIcons = true)
                        InvoiceScreen(
                            container,
                            onBack = { nav.popBackStack(Routes.CHECKOUT, inclusive = false) },
                            onTerminal = { nav.navigate(Routes.TERMINAL) { launchSingleTop = true } },
                        )
                    }
                    composable(Routes.TERMINAL) {
                        SystemBars(lightIcons = true)
                        TerminalScreen(
                            container,
                            onBack = { nav.popBackStack(Routes.TERMINAL, inclusive = true) },
                            onSale = { nav.popBackStack(Routes.CHECKOUT, inclusive = false) },
                            onHome = { nav.popBackStack(Routes.SCAN, inclusive = false) },
                        )
                    }
                    composable(Routes.PRINT) {
                        SystemBars(lightIcons = false)
                        PrintScreen(
                            onBack = { nav.popBackStack(Routes.PRINT, inclusive = true) },
                            onAdd = { line ->
                                // a second tap during the closing animation must not add it twice
                                if (nav.currentDestination?.route == Routes.PRINT) {
                                    container.cart.add(line)
                                    container.feedback.play(Cue.SCAN)
                                    nav.navigate(Routes.CHECKOUT) { popUpTo(Routes.SCAN) }
                                }
                            },
                        )
                    }
                    composable(Routes.PICK) {
                        SystemBars(lightIcons = false)
                        SearchScreen(
                            container,
                            onBack = { nav.popBackStack() },
                            onProduct = { p ->
                                // a second tap during the closing animation must not add it twice
                                if (nav.currentDestination?.route == Routes.PICK) {
                                    container.cart.add(p)
                                    if (p.price != null) container.feedback.play(Cue.MORE)
                                    nav.popBackStack()
                                }
                            },
                            hint = "Tap a product to add it to the sale",
                        )
                    }
                    composable(Routes.GCASH) { SystemBars(lightIcons = true); GcashScreen(container, onBack = { nav.popBackStack() }, onSettlement = { nav.navigate(Routes.SETTLEMENT) { launchSingleTop = true } }) }
                    composable(Routes.LOAD) { SystemBars(lightIcons = true); LoadScreen(container, onBack = { nav.popBackStack() }) }
                    composable(Routes.SETTLEMENT) { SystemBars(lightIcons = false); SettlementScreen(container, onBack = { nav.popBackStack(Routes.SETTLEMENT, inclusive = true) }) }
                    composable(Routes.UPLOADS) { SystemBars(lightIcons = false); UploadsScreen(container, onBack = { nav.popBackStack() }) }
                    composable(Routes.SETTINGS) {
                        SystemBars(lightIcons = false)
                        SettingsScreen(container, onBack = { nav.popBackStack() })
                    }
                }
            } }
        }
    }

    /** Bluetooth/USB scanners type like a keyboard; text fields still get their keys normally. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val typing = window.decorView.findFocus()?.onCheckIsTextEditor() == true
        val physical = event.deviceId != KeyCharacterMap.VIRTUAL_KEYBOARD
        if (physical && !typing && (application as ScannerApp).container.hardwareScanner.onKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** Opening (or returning to) the app refreshes from the sheet if the last sync is a few minutes old. */
    override fun onStart() {
        super.onStart()
        val container = (application as ScannerApp).container
        container.feedback.active = true
        lifecycleScope.launch {
            val last = container.settings.current().lastSyncedAt
            if (System.currentTimeMillis() - last > SyncScheduler.STALE_MS) container.sync.syncSoon()
            container.updater.check()
        }
    }

    override fun onStop() {
        (application as ScannerApp).container.feedback.active = false
        super.onStop()
    }
}
