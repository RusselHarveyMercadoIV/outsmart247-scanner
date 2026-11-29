package com.outsmart247.scanner

import android.net.Uri
import android.os.Bundle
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
import com.outsmart247.scanner.ui.link.LinkScreen
import com.outsmart247.scanner.ui.scan.ScanScreen
import com.outsmart247.scanner.ui.search.SearchScreen
import com.outsmart247.scanner.ui.settings.SettingsScreen
import com.outsmart247.scanner.ui.theme.ScannerTheme

object Routes {
    const val SCAN = "scan"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val LINK = "link?barcode={barcode}&product={product}"

    /** Start from a scanned barcode, from a product, or from neither. */
    fun link(barcode: String? = null, productId: String? = null): String {
        val args = listOfNotNull(barcode?.let { "barcode=${Uri.encode(it)}" }, productId?.let { "product=${Uri.encode(it)}" })
        return if (args.isEmpty()) "link" else "link?" + args.joinToString("&")
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ScannerApp).container
        setContent {
            ScannerTheme {
                val nav = rememberNavController()
                NavHost(navController = nav, startDestination = Routes.SCAN) {
                    composable(Routes.SCAN) {
                        ScanScreen(container, onNavigate = { nav.navigate(it) { launchSingleTop = true } })
                    }
                    composable(Routes.SEARCH) {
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
                    composable(Routes.SETTINGS) {
                        SettingsScreen(container, onBack = { nav.popBackStack() })
                    }
                }
            }
        }
    }

    /** Opening (or returning to) the app refreshes from the sheet if the last sync is a few minutes old. */
    override fun onStart() {
        super.onStart()
        val container = (application as ScannerApp).container
        lifecycleScope.launch {
            val last = container.settings.current().lastSyncedAt
            if (System.currentTimeMillis() - last > SyncScheduler.STALE_MS) container.sync.syncSoon()
            container.updater.check()
        }
    }
}
