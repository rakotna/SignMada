package com.example

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ui.SignViewModel
import com.example.ui.components.FloatingBottomBar
import com.example.ui.components.MainTab
import com.example.ui.components.SignMadaBackground
import com.example.ui.screens.CameraSignToTextScreen
import com.example.ui.screens.DetailScreen
import com.example.ui.screens.ExploreScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SavedScreen
import com.example.ui.screens.SequenceScreen
import com.example.ui.theme.AccentCyan
import com.example.ui.theme.MidnightBg
import com.example.ui.theme.SignMadaTheme
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private const val ROUTE_ONBOARDING = "onboarding"
private const val ROUTE_MAIN = "main"
private const val ROUTE_DETAIL = "detail/{signId}"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        setContent {
            SignMadaTheme {
                SignMadaApp()
            }
        }
    }
}

@Composable
fun SignMadaApp(viewModel: SignViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val detailState by viewModel.detailState.collectAsStateWithLifecycle()
    val featuredSequence by viewModel.featuredSequence.collectAsStateWithLifecycle()
    val modelLoadState by viewModel.modelLoadState.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    var currentTab by rememberSaveable { mutableStateOf(MainTab.HOME) }

    // Wait briefly for DataStore onboarding flag or default to Onboarding on first launch
    val startDestination = if (uiState.onboardingDone == true) ROUTE_MAIN else ROUTE_ONBOARDING

    LaunchedEffect(uiState.onboardingDone) {
        if (uiState.onboardingDone == true &&
            navController.currentDestination?.route == ROUTE_ONBOARDING
        ) {
            navController.navigate(ROUTE_MAIN) {
                popUpTo(ROUTE_ONBOARDING) { inclusive = true }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(ROUTE_ONBOARDING) {
            OnboardingScreen(
                onStartLearning = {
                    currentTab = MainTab.HOME
                    viewModel.completeOnboarding()
                    navController.navigate(ROUTE_MAIN) {
                        popUpTo(ROUTE_ONBOARDING) { inclusive = true }
                    }
                },
                onBrowseDictionary = {
                    currentTab = MainTab.EXPLORE
                    viewModel.completeOnboarding()
                    navController.navigate(ROUTE_MAIN) {
                        popUpTo(ROUTE_ONBOARDING) { inclusive = true }
                    }
                }
            )
        }

        composable(ROUTE_MAIN) {
            MainScaffold(
                currentTab = currentTab,
                onSelectTab = { currentTab = it }
            ) {
                when (currentTab) {
                    MainTab.HOME -> HomeScreen(
                        uiState = uiState,
                        featuredSequence = featuredSequence,
                        onSearchQueryChange = viewModel::onSearchQueryChange,
                        onSearchSubmit = { currentTab = MainTab.EXPLORE },
                        onCategorySelected = viewModel::onCategorySelected,
                        onToggleVideoOnly = viewModel::onToggleVideoFilter,
                        onViewAllClick = { currentTab = MainTab.EXPLORE },
                        onOpenCamera = { currentTab = MainTab.CAMERA },
                        onSignClick = { entry ->
                            viewModel.openSign(entry.id)
                            navController.navigate("detail/${entry.id}")
                        },
                        onToggleSave = viewModel::toggleSaved
                    )

                    MainTab.EXPLORE -> ExploreScreen(
                        uiState = uiState,
                        onSearchQueryChange = viewModel::onSearchQueryChange,
                        onCategorySelected = viewModel::onCategorySelected,
                        onToggleVideoOnly = viewModel::onToggleVideoFilter,
                        onSignClick = { entry ->
                            viewModel.openSign(entry.id)
                            navController.navigate("detail/${entry.id}")
                        },
                        onToggleSave = viewModel::toggleSaved,
                        onAddToSequence = { entry ->
                            viewModel.appendWordToSequence(entry)
                            currentTab = MainTab.SEQUENCE
                        }
                    )

                    MainTab.CAMERA -> CameraSignToTextScreen(
                        modelLoadState = modelLoadState,
                        handMatcher = viewModel.handMatcher,
                        handAnalyzer = viewModel.handAnalyzer,
                        ttsReady = voiceState.ttsReady,
                        onRetryModelLoad = viewModel::preloadHandModel,
                        onOpenSignDetail = { signId ->
                            viewModel.openSign(signId)
                            navController.navigate("detail/$signId")
                        },
                        onTranslateSigns = viewModel::translateSignedSequence,
                        onSpeakText = viewModel::speakPhrase,
                        onSendToSequence = { phrase ->
                            viewModel.onSequenceInputChange(phrase)
                            currentTab = MainTab.SEQUENCE
                        }
                    )

                    MainTab.SAVED -> SavedScreen(
                        uiState = uiState,
                        onSignClick = { entry ->
                            viewModel.openSign(entry.id)
                            navController.navigate("detail/${entry.id}")
                        },
                        onToggleSave = viewModel::toggleSaved,
                        onBrowseClick = { currentTab = MainTab.EXPLORE }
                    )

                    MainTab.SEQUENCE -> SequenceScreen(
                        uiState = uiState,
                        voiceState = voiceState,
                        loadSequence = { entry -> viewModel.getSequenceFor(entry) },
                        onSequenceInputChange = viewModel::onSequenceInputChange,
                        onClearSequence = viewModel::clearSequence,
                        onAppendSuggestedWord = viewModel::appendWordText,
                        onTopicSelected = viewModel::onGeneratorTopicSelected,
                        onGeneratePhrases = viewModel::generateMalagasyPhrases,
                        onUseGeneratedPhrase = viewModel::useGeneratedPhrase,
                        onToggleVoiceMic = viewModel::toggleVoiceListening,
                        onDownloadWhisperModel = viewModel::downloadWhisperModel,
                        onSelectVoiceMode = viewModel::setVoiceRecognitionMode,
                        onSelectVoiceLanguage = viewModel::setVoiceLanguage,
                        onSpeakText = viewModel::speakPhrase,
                        onOpenSign = { entry ->
                            viewModel.openSign(entry.id)
                            navController.navigate("detail/${entry.id}")
                        }
                    )
                }
            }
        }

        composable(
            route = ROUTE_DETAIL,
            arguments = listOf(navArgument("signId") { type = NavType.StringType })
        ) { backStackEntry ->
            val signId = backStackEntry.arguments?.getString("signId").orEmpty()
            LaunchedEffect(signId) {
                if (signId.isNotBlank()) {
                    viewModel.openSign(signId)
                }
            }
            DetailScreen(
                detailState = detailState,
                savedIds = uiState.savedIds,
                onBack = { navController.popBackStack() },
                onToggleSave = viewModel::toggleSaved
            )
        }
    }
}

@Composable
private fun MainScaffold(
    currentTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    content: @Composable () -> Unit
) {
    SignMadaBackground {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpanded = maxWidth >= 840.dp
            if (isExpanded) {
                Row(modifier = Modifier.fillMaxSize()) {
                    NavigationRail(
                        containerColor = SurfaceCard,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = tab == currentTab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { onSelectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MidnightBg,
                                    selectedTextColor = AccentCyan,
                                    indicatorColor = AccentCyan,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                )
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        content()
                    }
                }
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    content()
                    FloatingBottomBar(
                        currentTab = currentTab,
                        onSelectTab = onSelectTab,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
    }
}
