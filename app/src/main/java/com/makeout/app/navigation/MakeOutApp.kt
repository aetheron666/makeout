package com.makeout.app.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.rounded.People
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.vectorResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import com.makeout.app.R
import com.makeout.app.core.designsystem.LocalMakeOutPalette
import com.makeout.app.core.designsystem.component.BottomNavItem
import com.makeout.app.core.designsystem.component.MakeOutBottomBar
import com.makeout.app.domain.repository.BadgeCounts
import com.makeout.app.domain.repository.BadgeSection
import com.makeout.app.feature.auth.AuthScreen
import com.makeout.app.feature.discovery.DiscoveryScreen
import com.makeout.app.feature.hearts.HeartsScreen
import com.makeout.app.feature.legal.LegalDoc
import com.makeout.app.feature.legal.LegalScreen
import com.makeout.app.feature.likes.LikesScreen
import com.makeout.app.feature.matches.MatchCelebrationScreen
import com.makeout.app.feature.matches.MatchesScreen
import com.makeout.app.feature.messaging.ChatScreen
import com.makeout.app.feature.messaging.InboxScreen
import com.makeout.app.feature.onboarding.OnboardingScreen
import com.makeout.app.feature.profile.EditProfileScreen
import com.makeout.app.feature.profile.ProfileDetailScreen
import com.makeout.app.feature.profile.ProfileScreen
import com.makeout.app.feature.privacy.PrivacySettingsScreen
import com.makeout.app.feature.search.SearchScreen
import com.makeout.app.feature.splash.BrandSplash
import com.makeout.app.feature.update.UpdateScreen
import com.makeout.app.feature.update.UpdateViewModel
import com.makeout.app.feature.update.UpdateNoticeBanner
import com.makeout.app.feature.welcome.WelcomeScreen
import com.makeout.app.core.update.UpdatePhase

/**
 * Single activity shell.
 *
 * The auth state decides the NavHost's start destination, and the host is
 * rebuilt (keyed by destination) when the session or onboarding state changes.
 * Only an authenticated member reaches the primary destinations; without a
 * session the graph starts at Welcome and deep links into chat or a match are
 * not registered at all.
 */
@Composable
fun MakeOutApp(
    rootViewModel: RootViewModel = hiltViewModel(),
    updateViewModel: UpdateViewModel = hiltViewModel(),
) {
    val root by rootViewModel.state.collectAsStateWithLifecycle()
    val badges by rootViewModel.badges.collectAsStateWithLifecycle()
    val activityBanner by rootViewModel.activityBanner.collectAsStateWithLifecycle()
    val update by updateViewModel.state.collectAsStateWithLifecycle()

    // After installation Android returns here; re-read the installed version
    // before deciding whether the gate may open.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { updateViewModel.refreshInstalled() }

    if (update.phase == UpdatePhase.CHECKING) {
        BrandSplash()
        return
    }
    if (update.phase == UpdatePhase.REQUIRED ||
        update.phase == UpdatePhase.DOWNLOADING ||
        update.phase == UpdatePhase.VERIFYING ||
        update.phase == UpdatePhase.INSTALLING
    ) {
        UpdateScreen(
            state = update,
            onUpdate = updateViewModel::startUpdate,
            onRetry = updateViewModel::check,
            onOpenInstallSettings = updateViewModel::openInstallPermissionSettings,
        )
        return
    }

    Box(Modifier.fillMaxSize()) {
    when (val state = root) {
        // The system splash and this screen share the same white page and mark,
        // so launch reads as one branded experience, not two splash pages.
        RootState.Loading -> BrandSplash()
        is RootState.Ready -> {
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { rootViewModel.refreshBadges() }
            key(state.destination) {
                AppNavHost(
                    startDestination = state.destination,
                    authenticated = state.destination != Routes.WELCOME,
                    badges = badges,
                    activityBanner = activityBanner,
                    onDismissBanner = rootViewModel::dismissActivityBanner,
                    onSectionOpened = rootViewModel::markSectionSeen,
                )
            }
        }
    }

    update.notice?.let { message ->
        UpdateNoticeBanner(
            message = message,
            onDismiss = updateViewModel::dismissNotice,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
    }
}

@Composable
private fun AppNavHost(
    startDestination: String,
    authenticated: Boolean,
    badges: BadgeCounts,
    activityBanner: ActivityBanner?,
    onDismissBanner: () -> Unit,
    onSectionOpened: (BadgeSection) -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = Routes.isPrimary(currentRoute)
    val palette = LocalMakeOutPalette.current
    val paperPlane = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(R.drawable.ic_paper_plane)

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
        when (route) {
            Routes.LIKES -> onSectionOpened(BadgeSection.LIKES)
            Routes.MATCHES -> onSectionOpened(BadgeSection.MATCHES)
        }
    }

    Box(Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
            enterTransition = { fadeIn(tween(220)) },
            exitTransition = { fadeOut(tween(160)) },
            modifier = Modifier.fillMaxSize(),
        ) {
            composable(Routes.WELCOME) {
                WelcomeScreen(onJoin = { navController.navigate(Routes.AUTH) })
            }

            composable(Routes.AUTH) {
                AuthScreen(
                    onBack = { navController.popBackStack() },
                    onAuthenticated = {
                        // The shell re-keys on the new session; this keeps a
                        // clean stack for the authenticated destinations.
                        navController.navigate(Routes.DISCOVER) { popUpTo(0) }
                    },
                    onOpenLegalDoc = { doc -> navController.navigate(Routes.legal(doc.key)) },
                )
            }

            composable(Routes.ONBOARDING) {
                OnboardingScreen(
                    onFinished = { navController.navigate(Routes.DISCOVER) { popUpTo(0) } },
                    onExit = { navController.navigate(Routes.DISCOVER) { popUpTo(0) } },
                )
            }

            composable(Routes.DISCOVER) {
                DiscoveryScreen(
                    onOpenProfile = { navController.navigate(Routes.profileDetail(it)) },
                    onOpenChat = { navController.navigate(Routes.chat(it)) },
                    onOpenSearch = { navController.navigate(Routes.SEARCH) },
                    onOpenHearts = { navController.navigate(Routes.HEARTS) },
                )
            }

            composable(Routes.SEARCH) {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onOpenProfile = { navController.navigate(Routes.profileDetail(it)) },
                )
            }

            composable(Routes.LIKES) {
                LikesScreen(
                    onOpenProfile = { navController.navigate(Routes.profileDetail(it)) },
                    onOpenHearts = { navController.navigate(Routes.HEARTS) },
                )
            }

            composable(Routes.MATCHES) {
                MatchesScreen(
                    onOpenChat = { navController.navigate(Routes.chat(it)) },
                    onOpenProfile = { navController.navigate(Routes.profileDetail(it)) },
                    onOpenLikes = {
                        navController.navigate(Routes.LIKES) {
                            popUpTo(Routes.MATCHES) { inclusive = true }
                        }
                    },
                )
            }

            composable(Routes.MESSAGES) {
                InboxScreen(onOpenChat = { navController.navigate(Routes.chat(it)) })
            }

            composable(Routes.PROFILE) {
                ProfileScreen(
                    onOpenPhoto = { },
                    onOpenLegalDoc = { doc -> navController.navigate(Routes.legal(doc.key)) },
                    onOpenEditProfile = { navController.navigate(Routes.EDIT_PROFILE) },
                    onOpenPrivacySettings = { navController.navigate(Routes.PRIVACY_SETTINGS) },
                )
            }

            composable(Routes.PRIVACY_SETTINGS) {
                PrivacySettingsScreen(onBack = { navController.popBackStack() })
            }

            composable(Routes.EDIT_PROFILE) {
                EditProfileScreen(onBack = { navController.popBackStack() })
            }

            composable(Routes.HEARTS) {
                HeartsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenLikes = {
                        navController.navigate(Routes.LIKES) {
                            popUpTo(Routes.HEARTS) { inclusive = true }
                        }
                    },
                )
            }

            composable(
                route = Routes.LEGAL,
                arguments = listOf(navArgument("doc") { type = NavType.StringType }),
            ) { entry ->
                LegalScreen(
                    doc = LegalDoc.fromKey(entry.arguments?.getString("doc")),
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.CHAT,
                arguments = listOf(navArgument("conversationId") { type = NavType.StringType }),
                deepLinks = if (authenticated) {
                    listOf(navDeepLink { uriPattern = "makeout://app/chat/{conversationId}" })
                } else {
                    emptyList()
                },
            ) {
                ChatScreen(onBack = { navController.popBackStack() })
            }

            composable(
                route = Routes.PROFILE_DETAIL,
                arguments = listOf(navArgument("userId") { type = NavType.StringType }),
            ) {
                ProfileDetailScreen(
                    onBack = { navController.popBackStack() },
                    onDismissed = { navController.popBackStack() },
                )
            }

            composable(
                route = Routes.MATCH_CELEBRATION,
                arguments = listOf(
                    navArgument("matchId") { type = NavType.StringType },
                    navArgument("otherUserId") { type = NavType.StringType },
                ),
                deepLinks = if (authenticated) {
                    listOf(navDeepLink { uriPattern = "makeout://app/match/{matchId}/{otherUserId}" })
                } else {
                    emptyList()
                },
            ) {
                MatchCelebrationScreen(
                    onBack = { navController.popBackStack() },
                    onOpenChat = { conversationId ->
                        navController.navigate(Routes.chat(conversationId)) {
                            popUpTo(Routes.DISCOVER)
                        }
                    },
                    onDiscover = { navController.navigate(Routes.DISCOVER) { popUpTo(0) } },
                )
            }
        }

        if (showBottomBar) {
            MakeOutBottomBar(
                items = listOf(
                    BottomNavItem(Routes.DISCOVER, "Discover", Icons.Outlined.Explore),
                    BottomNavItem(Routes.LIKES, "Likes", Icons.Outlined.FavoriteBorder, badges.likes),
                    BottomNavItem(Routes.MATCHES, "Matches", Icons.Rounded.People, badges.matches),
                    // Outline paper plane, per the supplied reference.
                    BottomNavItem(Routes.MESSAGES, "Messages", paperPlane, badges.messages),
                    BottomNavItem(Routes.PROFILE, "Profile", Icons.Outlined.PersonOutline),
                ),
                selectedRoute = currentRoute ?: Routes.DISCOVER,
                onSelect = ::navigateToTab,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        activityBanner?.let { banner ->
            ForegroundActivityBanner(
                banner = banner,
                onClick = {
                    onDismissBanner()
                    navigateToTab(
                        if (banner.section == BadgeSection.MATCHES) Routes.MATCHES else Routes.LIKES,
                    )
                },
                onDismiss = onDismissBanner,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}
