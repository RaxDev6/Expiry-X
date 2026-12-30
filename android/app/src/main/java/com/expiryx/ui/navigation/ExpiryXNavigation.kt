package com.expiryx.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.expiryx.core.FirebaseAuthManager
import com.expiryx.core.SessionManager
import com.expiryx.core.SessionState
import com.expiryx.notifications.NotificationDeepLink
import com.expiryx.scanner.ScanTargetMode
import com.expiryx.ui.admin.AdminDashboardScreen
import com.expiryx.ui.auth.AccountOnboardingScreen
import com.expiryx.ui.auth.AuthViewModel
import com.expiryx.ui.auth.ForgotPasswordScreen
import com.expiryx.ui.auth.LoginScreen
import com.expiryx.ui.auth.RegisterScreen
import com.expiryx.ui.auth.VerifyEmailScreen
import com.expiryx.ui.consumer.*
import com.expiryx.ui.notifications.NotificationsScreen
import com.expiryx.ui.onboarding.OnboardingScreen
import com.expiryx.ui.onboarding.RoleSelectionScreen
import com.expiryx.ui.scanner.ExpiryXScannerScreen
import com.expiryx.ui.scanner.ScanConfirmationScreen
import com.expiryx.ui.scanner.ScannerHandoffViewModel
import com.expiryx.ui.seller.*
import com.expiryx.ui.settings.ProfileScreen
import kotlinx.coroutines.launch

object Routes {
    const val ONBOARDING = "onboarding"
    const val ROLE_SELECT = "role_select"
    const val COMPLETE_ROLE_SELECT = "complete_role_select"
    const val COMPLETE_ONBOARDING = "complete_onboarding/{role}"
    const val LOGIN = "login"
    const val PROFILE_SELECT = "profile_select"
    const val ADD_PROFILE = "add_profile"
    const val REGISTER = "register/{role}"
    const val FORGOT_PASSWORD = "forgot_password"
    const val VERIFY_EMAIL = "verify_email/{email}/{role}?otp={otp}"

    // Consumer tabs
    const val CONSUMER_HOME = "consumer/home"
    const val CONSUMER_PRODUCTS = "consumer/products"
    const val CONSUMER_DISCOVER = "consumer/discover"
    const val CONSUMER_NOTIFICATIONS = "consumer/notifications"
    const val CONSUMER_PROFILE = "consumer/profile"

    // Consumer detail routes
    const val CONSUMER_PRODUCT_FORM = "consumer/product_form?id={id}&barcode={barcode}"
    const val CONSUMER_PRODUCT_DETAIL = "consumer/product/{id}"
    const val CONSUMER_BARCODE_SCAN = "consumer/barcode_scan"
    const val CONSUMER_ANALYTICS = "consumer/analytics"
    const val CONSUMER_CALENDAR = "consumer/calendar"
    const val CONSUMER_DEAL_DETAIL = "consumer/deal/{id}"
    const val CONSUMER_FAVORITES = "consumer/favorites"
    const val CONSUMER_ORDERS = "consumer/orders"
    const val CONSUMER_PREFERENCES = "consumer/preferences"

    // Seller tabs
    const val SELLER_DASHBOARD = "seller/dashboard"
    const val SELLER_INVENTORY = "seller/inventory"
    const val SELLER_EXPIRY = "seller/expiry"
    const val SELLER_DEALS = "seller/deals"
    const val SELLER_PROFILE = "seller/profile"

    // Seller detail routes
    const val SELLER_ADD_INVENTORY = "seller/add_inventory"
    const val SELLER_EDIT_INVENTORY = "seller/edit_inventory/{id}"
    const val SELLER_INVENTORY_DETAIL = "seller/inventory/{id}"
    const val SELLER_ADD_BATCH = "seller/add_batch/{inventoryId}"
    const val SELLER_CREATE_DEAL = "seller/create_deal/{batchId}"
    const val SELLER_ANALYTICS = "seller/analytics"
    const val SELLER_INTELLIGENCE = "seller/intelligence"
    const val SELLER_ORDERS = "seller/orders"
    const val SELLER_BULK_IMPORT = "seller/bulk_import"
    const val SELLER_ACTIVITY = "seller/activity"
    const val SELLER_NOTIFICATIONS = "seller/notifications"

    // Shared full-screen scanner & confirmation
    const val SCANNER = "scanner/{targetMode}?inventoryId={inventoryId}"
    const val SCAN_CONFIRM = "scan_confirm/{targetMode}?inventoryId={inventoryId}"

    // Admin
    const val ADMIN_DASHBOARD = "admin/dashboard"
}

private data class BottomNavItem(val route: String, val label: String, val icon: ImageVector)

private val consumerTabs = listOf(
    BottomNavItem(Routes.CONSUMER_HOME, "Home", Icons.Outlined.Home),
    BottomNavItem(Routes.CONSUMER_PRODUCTS, "Products", Icons.Outlined.Inventory2),
    BottomNavItem(Routes.CONSUMER_DISCOVER, "Discover", Icons.Outlined.LocalOffer),
    BottomNavItem(Routes.CONSUMER_NOTIFICATIONS, "Alerts", Icons.Outlined.Notifications),
    BottomNavItem(Routes.CONSUMER_PROFILE, "Profile", Icons.Outlined.PersonOutline)
)

private val sellerTabs = listOf(
    BottomNavItem(Routes.SELLER_DASHBOARD, "Dashboard", Icons.Outlined.Dashboard),
    BottomNavItem(Routes.SELLER_INVENTORY, "Inventory", Icons.Outlined.Inventory2),
    BottomNavItem(Routes.SELLER_EXPIRY, "Expiry", Icons.Outlined.Schedule),
    BottomNavItem(Routes.SELLER_DEALS, "Deals", Icons.Outlined.LocalOffer),
    BottomNavItem(Routes.SELLER_PROFILE, "Profile", Icons.Outlined.PersonOutline)
)

@Composable
fun ExpiryXAppRoot(
    sessionManager: SessionManager,
    firebaseAuthManager: FirebaseAuthManager,
    pendingNotificationLink: Pair<String?, String?>? = null,
    onConsumeNotificationLink: () -> Unit = {}
) {
    val navController = rememberNavController()
    val session by sessionManager.sessionFlow.collectAsState(initial = null)
    val firebaseUser by firebaseAuthManager.currentUser.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val currentSession = session ?: return

    val startDestination = remember(
        currentSession.isAuthenticated,
        currentSession.needsRoleSelection,
        currentSession.role,
        currentSession.onboardingSeen,
        firebaseUser != null
    ) {
        when {
            currentSession.needsRoleSelection && !currentSession.roleSelected ->
                Routes.COMPLETE_ROLE_SELECT
            currentSession.needsRoleSelection && currentSession.roleSelected && !currentSession.setupComplete -> {
                val pendingRole = currentSession.role?.takeIf { it == "consumer" || it == "seller" }
                if (pendingRole != null) "complete_onboarding/$pendingRole" else Routes.COMPLETE_ROLE_SELECT
            }
            currentSession.isAuthenticated && currentSession.role == "consumer" -> Routes.CONSUMER_HOME
            currentSession.isAuthenticated && currentSession.role == "seller" -> Routes.SELLER_DASHBOARD
            currentSession.isAuthenticated && currentSession.role == "admin" -> Routes.ADMIN_DASHBOARD
            firebaseUser != null -> Routes.COMPLETE_ROLE_SELECT
            else -> Routes.LOGIN
        }
    }

    val navBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStack?.destination?.route

    LaunchedEffect(pendingNotificationLink, currentSession.isAuthenticated, currentSession.role) {
        if (pendingNotificationLink != null && currentSession.isAuthenticated) {
            val targetRoute = NotificationDeepLink.resolveRoute(
                referenceType = pendingNotificationLink.first,
                referenceId = pendingNotificationLink.second,
                role = currentSession.role
            )
            navController.navigate(targetRoute) {
                launchSingleTop = true
            }
            onConsumeNotificationLink()
        }
    }

    val activeTabs = when (currentRoute) {
        in consumerTabs.map { it.route } -> consumerTabs
        in sellerTabs.map { it.route } -> sellerTabs
        else -> emptyList()
    }

    fun navigateToRoleHome(role: String) {
        val target = when (role) {
            "seller" -> Routes.SELLER_DASHBOARD
            "admin" -> Routes.ADMIN_DASHBOARD
            else -> Routes.CONSUMER_HOME
        }
        navController.navigate(target) {
            popUpTo(0) { inclusive = true }
        }
    }

    fun navigateToLogin() {
        navController.navigate(Routes.LOGIN) {
            popUpTo(0) { inclusive = true }
        }
    }

    Scaffold(
        bottomBar = {
            if (activeTabs.isNotEmpty()) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    activeTabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                if (currentRoute != tab.route) {
                                    navController.navigate(tab.route) {
                                        popUpTo(activeTabs.first().route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label, maxLines = 1) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        val rootModifier = if (currentRoute == Routes.SCANNER) {
            Modifier
        } else {
            Modifier.padding(innerPadding)
        }
        Box(modifier = rootModifier) {
            ExpiryXNavGraph(
                navController = navController,
                startDestination = startDestination,
                onOnboardingDone = { scope.launch { sessionManager.setOnboardingSeen() } },
                onNavigateToRoleHome = ::navigateToRoleHome,
                onLogout = {
                    scope.launch {
                        firebaseAuthManager.signOut()
                        sessionManager.clearSession()
                    }
                    navigateToLogin()
                }
            )
        }
    }
}

@Composable
private fun ExpiryXNavGraph(
    navController: NavHostController,
    startDestination: String,
    onOnboardingDone: () -> Unit,
    onNavigateToRoleHome: (String) -> Unit,
    onLogout: () -> Unit
) {
    NavHost(navController = navController, startDestination = startDestination) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(
                onGetStarted = {
                    onOnboardingDone()
                    navController.navigate(Routes.ROLE_SELECT)
                },
                onLogin = {
                    onOnboardingDone()
                    navController.navigate(Routes.LOGIN)
                }
            )
        }
        composable(Routes.ROLE_SELECT) {
            RoleSelectionScreen(
                onContinue = { role -> navController.navigate("register/$role") },
                onBackToLogin = { navController.navigate(Routes.LOGIN) }
            )
        }
        composable(Routes.COMPLETE_ROLE_SELECT) {
            RoleSelectionScreen(
                showGoogleAuthSuccess = true,
                onContinue = { selectedRole ->
                    navController.navigate("complete_onboarding/$selectedRole")
                },
                onSignOut = onLogout
            )
        }
        composable(
            route = Routes.COMPLETE_ONBOARDING,
            arguments = listOf(navArgument("role") { type = NavType.StringType })
        ) { backStack ->
            val role = backStack.arguments?.getString("role") ?: "consumer"
            AccountOnboardingScreen(
                role = role,
                onBack = { navController.popBackStack() },
                onCompleted = onNavigateToRoleHome
            )
        }
        composable(Routes.LOGIN) {
            LoginScreen(
                onNavigateToRegister = { navController.navigate(Routes.ROLE_SELECT) },
                onNavigateToForgotPassword = { navController.navigate(Routes.FORGOT_PASSWORD) },
                onAuthenticated = { role, authState ->
                    when (authState) {
                        "multiple_profiles" -> navController.navigate(Routes.PROFILE_SELECT) {
                            popUpTo(0) { inclusive = true }
                        }
                        "role_not_selected", "profile_incomplete" ->
                            navController.navigate(Routes.COMPLETE_ROLE_SELECT) {
                                popUpTo(0) { inclusive = true }
                            }
                        "registration_incomplete" -> {
                            val target = if (role == "consumer" || role == "seller") {
                                "complete_onboarding/$role"
                            } else {
                                Routes.COMPLETE_ROLE_SELECT
                            }
                            navController.navigate(target) {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                        else -> onNavigateToRoleHome(role)
                    }
                }
            )
        }
        composable(Routes.PROFILE_SELECT) {
            com.expiryx.ui.auth.ProfileSelectorScreen(
                onProfileSelected = onNavigateToRoleHome,
                onAddProfile = { navController.navigate(Routes.ADD_PROFILE) },
                onSignOut = onLogout
            )
        }
        composable(Routes.ADD_PROFILE) {
            com.expiryx.ui.auth.AddProfileScreen(
                onBack = { navController.popBackStack() },
                onProfileCreated = onNavigateToRoleHome
            )
        }
        composable(
            route = Routes.REGISTER,
            arguments = listOf(navArgument("role") { type = NavType.StringType })
        ) { backStack ->
            val role = backStack.arguments?.getString("role") ?: "consumer"
            RegisterScreen(
                role = role,
                onBack = { navController.popBackStack() },
                onRegistered = { email, userRole, devOtp ->
                    val encodedEmail = Uri.encode(email)
                    val encodedOtp = Uri.encode(devOtp ?: "")
                    navController.navigate("verify_email/$encodedEmail/$userRole?otp=$encodedOtp") {
                        popUpTo(Routes.LOGIN) { inclusive = true }
                    }
                }
            )
        }
        composable(
            route = Routes.VERIFY_EMAIL,
            arguments = listOf(
                navArgument("email") { type = NavType.StringType },
                navArgument("role") { type = NavType.StringType },
                navArgument("otp") { type = NavType.StringType; defaultValue = "" }
            )
        ) { backStack ->
            val email = backStack.arguments?.getString("email") ?: ""
            val role = backStack.arguments?.getString("role") ?: "consumer"
            val otp = backStack.arguments?.getString("otp")?.ifBlank { null }
            VerifyEmailScreen(email = email, role = role, devOtpHint = otp, onVerifiedOrSkip = onNavigateToRoleHome)
        }
        composable(Routes.FORGOT_PASSWORD) {
            ForgotPasswordScreen(onBack = { navController.popBackStack() })
        }

        // Consumer
        composable(Routes.CONSUMER_HOME) {
            ConsumerHomeScreen(
                onAddProduct = { navController.navigate("consumer/product_form") },
                onScanBarcode = { navController.navigate(Routes.CONSUMER_BARCODE_SCAN) },
                onOpenProduct = { id -> navController.navigate("consumer/product/$id") },
                onOpenAnalytics = { navController.navigate(Routes.CONSUMER_ANALYTICS) },
                onOpenCalendar = { navController.navigate(Routes.CONSUMER_CALENDAR) }
            )
        }
        composable(Routes.CONSUMER_PRODUCTS) {
            MyProductsScreen(
                onAddProduct = { navController.navigate("consumer/product_form") },
                onScanBarcode = { navController.navigate(Routes.CONSUMER_BARCODE_SCAN) },
                onOpenProduct = { id -> navController.navigate("consumer/product/$id") }
            )
        }
        composable(
            route = Routes.CONSUMER_PRODUCT_FORM,
            arguments = listOf(
                navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("barcode") { type = NavType.StringType; nullable = true; defaultValue = null }
            )
        ) { backStack ->
            ProductFormScreen(
                productId = backStack.arguments?.getString("id"),
                prefilledBarcode = backStack.arguments?.getString("barcode"),
                onBack = { navController.popBackStack() },
                onScanBarcode = { navController.navigate(Routes.CONSUMER_BARCODE_SCAN) }
            )
        }
        composable(
            route = Routes.CONSUMER_PRODUCT_DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.StringType })
        ) { backStack ->
            val id = backStack.arguments?.getString("id") ?: return@composable
            ProductDetailScreen(
                productId = id,
                onBack = { navController.popBackStack() },
                onEdit = { editId -> navController.navigate("consumer/product_form?id=$editId") }
            )
        }
        composable(Routes.CONSUMER_BARCODE_SCAN) {
            val handoffVm: ScannerHandoffViewModel = hiltViewModel()
            ExpiryXScannerScreen(
                targetMode = ScanTargetMode.CONSUMER,
                onScanReady = { result ->
                    handoffVm.stageScanResult(result)
                    navController.navigate("scan_confirm/${ScanTargetMode.CONSUMER.name}") {
                        popUpTo(Routes.CONSUMER_BARCODE_SCAN) { inclusive = true }
                    }
                },
                onEnterManually = {
                    navController.navigate("consumer/product_form") {
                        popUpTo(Routes.CONSUMER_BARCODE_SCAN) { inclusive = true }
                    }
                },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = Routes.SCANNER,
            arguments = listOf(
                navArgument("targetMode") { type = NavType.StringType; defaultValue = ScanTargetMode.CONSUMER.name },
                navArgument("inventoryId") { type = NavType.StringType; nullable = true; defaultValue = null }
            )
        ) { backStack ->
            val modeName = backStack.arguments?.getString("targetMode") ?: ScanTargetMode.CONSUMER.name
            val mode = runCatching { ScanTargetMode.valueOf(modeName) }.getOrDefault(ScanTargetMode.CONSUMER)
            val invId = backStack.arguments?.getString("inventoryId")
            val handoffVm: ScannerHandoffViewModel = hiltViewModel()
            ExpiryXScannerScreen(
                targetMode = mode,
                existingInventoryId = invId,
                onScanReady = { result ->
                    handoffVm.stageScanResult(result)
                    val invParam = invId?.let { "?inventoryId=${Uri.encode(it)}" } ?: ""
                    navController.navigate("scan_confirm/${mode.name}$invParam") {
                        popUpTo(Routes.SCANNER) { inclusive = true }
                    }
                },
                onEnterManually = {
                    when (mode) {
                        ScanTargetMode.CONSUMER -> navController.navigate("consumer/product_form") {
                            popUpTo(Routes.SCANNER) { inclusive = true }
                        }
                        ScanTargetMode.SELLER_BATCH -> if (invId != null) {
                            navController.navigate("seller/add_batch/$invId") {
                                popUpTo(Routes.SCANNER) { inclusive = true }
                            }
                        } else {
                            navController.popBackStack()
                        }
                        ScanTargetMode.SELLER_INVENTORY -> navController.navigate(Routes.SELLER_ADD_INVENTORY) {
                            popUpTo(Routes.SCANNER) { inclusive = true }
                        }
                    }
                },
                onBack = { navController.popBackStack() }
            )
        }
        composable(
            route = Routes.SCAN_CONFIRM,
            arguments = listOf(
                navArgument("targetMode") { type = NavType.StringType; defaultValue = ScanTargetMode.CONSUMER.name },
                navArgument("inventoryId") { type = NavType.StringType; nullable = true; defaultValue = null }
            )
        ) { backStack ->
            val modeName = backStack.arguments?.getString("targetMode") ?: ScanTargetMode.CONSUMER.name
            val mode = runCatching { ScanTargetMode.valueOf(modeName) }.getOrDefault(ScanTargetMode.CONSUMER)
            val invId = backStack.arguments?.getString("inventoryId")
            ScanConfirmationScreen(
                targetMode = mode,
                existingInventoryId = invId,
                onSaved = { savedMode, recordId ->
                    when (savedMode) {
                        ScanTargetMode.CONSUMER -> {
                            val prevRoute = navController.previousBackStackEntry?.destination?.route
                            if (prevRoute == Routes.CONSUMER_PRODUCT_FORM) {
                                navController.popBackStack(Routes.CONSUMER_PRODUCT_FORM, inclusive = true)
                            } else {
                                navController.popBackStack()
                            }
                        }
                        ScanTargetMode.SELLER_BATCH -> {
                            if (recordId != null) {
                                navController.navigate("seller/inventory/$recordId") {
                                    popUpTo(Routes.SCAN_CONFIRM) { inclusive = true }
                                    launchSingleTop = true
                                }
                            } else {
                                navController.popBackStack()
                            }
                        }
                        ScanTargetMode.SELLER_INVENTORY -> {
                            if (recordId != null) {
                                navController.navigate("seller/inventory/$recordId") {
                                    popUpTo(Routes.SCAN_CONFIRM) { inclusive = true }
                                    launchSingleTop = true
                                }
                            } else {
                                navController.popBackStack()
                            }
                        }
                    }
                },
                onOpenExistingConsumerProduct = { id ->
                    navController.navigate("consumer/product/$id") {
                        popUpTo(Routes.SCAN_CONFIRM) { inclusive = true }
                    }
                },
                onOpenExistingSellerInventory = { id ->
                    navController.navigate("seller/inventory/$id") {
                        popUpTo(Routes.SCAN_CONFIRM) { inclusive = true }
                    }
                },
                onRescan = {
                    val invParam = invId?.let { "?inventoryId=${Uri.encode(it)}" } ?: ""
                    navController.navigate("scanner/${mode.name}$invParam") {
                        popUpTo(Routes.SCAN_CONFIRM) { inclusive = true }
                    }
                },
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.CONSUMER_ANALYTICS) {
            ConsumerAnalyticsScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.CONSUMER_CALENDAR) {
            ExpiryCalendarScreen(
                onBack = { navController.popBackStack() },
                onOpenProduct = { id -> navController.navigate("consumer/product/$id") }
            )
        }
        composable(Routes.CONSUMER_DISCOVER) {
            DiscoverDealsScreen(
                onOpenDeal = { id -> navController.navigate("consumer/deal/$id") },
                onOpenFavorites = { navController.navigate(Routes.CONSUMER_FAVORITES) },
                onOpenOrders = { navController.navigate(Routes.CONSUMER_ORDERS) },
                onOpenPreferences = { navController.navigate(Routes.CONSUMER_PREFERENCES) }
            )
        }
        composable(Routes.CONSUMER_PREFERENCES) {
            ConsumerPreferencesScreen(onBack = { navController.popBackStack() })
        }
        composable(
            route = Routes.CONSUMER_DEAL_DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.StringType })
        ) { backStack ->
            val id = backStack.arguments?.getString("id") ?: return@composable
            DealDetailScreen(dealId = id, onBack = { navController.popBackStack() })
        }
        composable(Routes.CONSUMER_FAVORITES) {
            FavoritesScreen(
                onOpenDeal = { id -> navController.navigate("consumer/deal/$id") },
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.CONSUMER_ORDERS) {
            ConsumerOrdersScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.CONSUMER_NOTIFICATIONS) {
            NotificationsScreen(
                onOpenNotification = { refType, refId ->
                    val route = NotificationDeepLink.resolveRoute(refType, refId, "consumer")
                    if (route != Routes.CONSUMER_NOTIFICATIONS) {
                        navController.navigate(route) { launchSingleTop = true }
                    }
                }
            )
        }
        composable(Routes.CONSUMER_PROFILE) {
            ProfileScreen(
                onLoggedOut = onLogout,
                onSwitchProfile = { navController.navigate(Routes.PROFILE_SELECT) }
            )
        }

        // Seller
        composable(Routes.SELLER_DASHBOARD) {
            SellerDashboardScreen(
                onOpenAnalytics = { navController.navigate(Routes.SELLER_ANALYTICS) },
                onOpenIntelligence = { navController.navigate(Routes.SELLER_INTELLIGENCE) },
                onOpenOrders = { navController.navigate(Routes.SELLER_ORDERS) },
                onAddInventory = { navController.navigate(Routes.SELLER_ADD_INVENTORY) },
                onScanInventory = { navController.navigate("scanner/${ScanTargetMode.SELLER_INVENTORY.name}") },
                onOpenBulkImport = { navController.navigate(Routes.SELLER_BULK_IMPORT) },
                onOpenActivity = { navController.navigate(Routes.SELLER_ACTIVITY) },
                onOpenInventory = { id -> navController.navigate("seller/inventory/$id") }
            )
        }
        composable(Routes.SELLER_INTELLIGENCE) {
            SellerIntelligenceScreen(
                onBack = { navController.popBackStack() },
                onCreateDeal = { batchId -> navController.navigate("seller/create_deal/$batchId") }
            )
        }
        composable(Routes.SELLER_INVENTORY) {
            SellerInventoryScreen(
                onAddInventory = { navController.navigate(Routes.SELLER_ADD_INVENTORY) },
                onOpenInventory = { id -> navController.navigate("seller/inventory/$id") },
                onScanInventory = { navController.navigate("scanner/${ScanTargetMode.SELLER_INVENTORY.name}") },
                onOpenBulkImport = { navController.navigate(Routes.SELLER_BULK_IMPORT) }
            )
        }
        composable(Routes.SELLER_ADD_INVENTORY) {
            AddInventoryScreen(
                onBack = { navController.popBackStack() },
                onScanInventory = { navController.navigate("scanner/${ScanTargetMode.SELLER_INVENTORY.name}") }
            )
        }
        composable(
            route = Routes.SELLER_EDIT_INVENTORY,
            arguments = listOf(navArgument("id") { type = NavType.StringType })
        ) { backStack ->
            val id = backStack.arguments?.getString("id") ?: return@composable
            EditInventoryScreen(inventoryId = id, onBack = { navController.popBackStack() })
        }
        composable(
            route = Routes.SELLER_INVENTORY_DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.StringType })
        ) { backStack ->
            val id = backStack.arguments?.getString("id") ?: return@composable
            InventoryDetailScreen(
                inventoryId = id,
                onBack = { navController.popBackStack() },
                onAddBatch = { invId -> navController.navigate("seller/add_batch/$invId") },
                onCreateDeal = { batchId -> navController.navigate("seller/create_deal/$batchId") },
                onScanBatch = { invId -> navController.navigate("scanner/${ScanTargetMode.SELLER_BATCH.name}?inventoryId=${Uri.encode(invId)}") },
                onEditInventory = { editId -> navController.navigate("seller/edit_inventory/$editId") }
            )
        }
        composable(
            route = Routes.SELLER_ADD_BATCH,
            arguments = listOf(navArgument("inventoryId") { type = NavType.StringType })
        ) { backStack ->
            val invId = backStack.arguments?.getString("inventoryId") ?: return@composable
            AddBatchScreen(
                inventoryId = invId,
                onBack = { navController.popBackStack() },
                onScanBatch = { targetInvId -> navController.navigate("scanner/${ScanTargetMode.SELLER_BATCH.name}?inventoryId=${Uri.encode(targetInvId)}") }
            )
        }
        composable(Routes.SELLER_BULK_IMPORT) {
            BulkImportScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.SELLER_ACTIVITY) {
            SellerActivityScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.SELLER_NOTIFICATIONS) {
            NotificationsScreen(
                onOpenNotification = { refType, refId ->
                    val route = NotificationDeepLink.resolveRoute(refType, refId, "seller")
                    if (route != Routes.SELLER_NOTIFICATIONS) {
                        navController.navigate(route) { launchSingleTop = true }
                    }
                }
            )
        }
        composable(Routes.SELLER_EXPIRY) {
            ExpiryManagementScreen(
                onCreateDeal = { batchId -> navController.navigate("seller/create_deal/$batchId") }
            )
        }
        composable(Routes.SELLER_DEALS) { SellerDealsScreen() }
        composable(
            route = Routes.SELLER_CREATE_DEAL,
            arguments = listOf(navArgument("batchId") { type = NavType.StringType })
        ) { backStack ->
            val batchId = backStack.arguments?.getString("batchId") ?: return@composable
            CreateDealScreen(batchId = batchId, onBack = { navController.popBackStack() })
        }
        composable(Routes.SELLER_ANALYTICS) {
            SellerAnalyticsScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.SELLER_ORDERS) {
            SellerOrdersScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.SELLER_PROFILE) {
            SellerProfileScreen(
                onOpenActivity = { navController.navigate(Routes.SELLER_ACTIVITY) },
                onOpenBulkImport = { navController.navigate(Routes.SELLER_BULK_IMPORT) },
                onOpenNotifications = { navController.navigate(Routes.SELLER_NOTIFICATIONS) },
                onLoggedOut = onLogout
            )
        }

        // Admin
        composable(Routes.ADMIN_DASHBOARD) {
            AdminDashboardScreen(onLogout = onLogout)
        }
    }
}
