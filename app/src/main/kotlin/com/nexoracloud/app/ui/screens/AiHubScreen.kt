package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.ai.AiCommandAction
import com.nexoracloud.app.ai.AiCommandExecutor
import com.nexoracloud.app.ai.AiCommandPlan
import com.nexoracloud.app.ai.FirebaseConfigHealth
import com.nexoracloud.app.ai.GeminiAiService
import com.nexoracloud.app.ai.HybridAiCoordinator
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.index.IndexStats
import com.nexoracloud.app.data.index.SmartGalleryIndexer
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun AiHubScreen(
    settings: SettingsStore,
    padding: PaddingValues,
    onBack: () -> Unit,
    onNavigateRoute: (String) -> Unit,
    onSearchQuery: (String) -> Unit,
    onOpenAiLive: (() -> Unit)? = null,
) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()

    val indexTick by Graph.indexDb.indexTick.collectAsState()
    val indexProgress by SmartGalleryIndexer.progress.collectAsState()
    val stats = remember(indexTick) { runCatching { Graph.indexDb.stats() }.getOrDefault(IndexStats()) }
    val fbStatus = remember(ctx) { FirebaseConfigHealth.status(ctx) }

    val showPowerTab = settings.aiHubShowPowerTab
    val visibleTabs = remember(showPowerTab) {
        buildList {
            add(AiHubTab.ASSISTANT)
            add(AiHubTab.SWITCHES)
            add(AiHubTab.STATS)
            if (showPowerTab) add(AiHubTab.POWER)
        }
    }

    var activeTab by remember {
        mutableStateOf(AiHubTab.fromId(settings.aiHubDefaultTab, showPowerTab))
    }
    LaunchedEffect(showPowerTab) {
        if (!showPowerTab && activeTab == AiHubTab.POWER) activeTab = AiHubTab.ASSISTANT
    }
    LaunchedEffect(activeTab) {
        scroll.scrollTo(0)
    }

    var showCustomize by remember { mutableStateOf(false) }
    var expandedMedia by remember { mutableStateOf(true) }
    var expandedBehavior by remember { mutableStateOf(settings.aiHubExpandAllGroups) }
    var expandedAuthority by remember { mutableStateOf(settings.aiHubExpandAllGroups) }

    var commandInput by remember { mutableStateOf("") }
    var commandBusy by remember { mutableStateOf(false) }
    var streamingPreview by remember { mutableStateOf("") }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var testError by remember { mutableStateOf(false) }
    var testingConnection by remember { mutableStateOf(false) }
    val history = remember { mutableStateListOf<AiChatEntry>() }

    suspend fun runAction(entryIndex: Int, actionIndex: Int, action: AiCommandAction) {
        val outcome = AiCommandExecutor.execute(ctx, settings, action)
        if (entryIndex in history.indices) {
            val cur = history[entryIndex]
            val updated = cur.executedResults + (actionIndex to outcome.message)
            history[entryIndex] = cur.copy(executedResults = updated)
        }
        Toast.makeText(ctx, outcome.message, Toast.LENGTH_SHORT).show()
        outcome.navigateRoute?.let { onNavigateRoute(it) }
        outcome.searchQuery?.let { onSearchQuery(it) }
    }

    fun submitCommand(raw: String) {
        val cmd = raw.trim()
        if (cmd.isEmpty() || commandBusy) return
        commandInput = ""
        history += AiChatEntry(isUser = true, text = cmd)
        commandBusy = true
        streamingPreview = ""
        scope.launch {
            try {
                val (cloudOk, reason) = HybridAiCoordinator.canUseCloud(ctx, settings)
                val plan: AiCommandPlan = if (!cloudOk) {
                    if (settings.aiEngineMode == SettingsStore.AI_MODE_CLOUD) {
                        history += AiChatEntry(
                            isUser = false,
                            text = reason ?: "Cloud AI tidak tersedia.",
                            isError = true,
                        )
                        return@launch
                    }
                    AiCommandExecutor.planLocalCommand(cmd, ctx)
                } else {
                    val contextSummary = HybridAiCoordinator.buildContextSummary(ctx, settings)
                    GeminiAiService.planCommand(
                        userCommand = cmd,
                        appContextSummary = contextSummary,
                        onStreamText = { streamingPreview = "Merencanakan aksi… (${it.length} karakter)" },
                    )
                }

                val entryIdx = history.size
                history += AiChatEntry(
                    isUser = false,
                    text = plan.reply.ifBlank { "Perintah dipahami." },
                    model = plan.modelUsed,
                    actions = plan.actions,
                )

                if (settings.aiCommandAutoSafe) {
                    plan.actions.forEachIndexed { actIdx, act ->
                        if (!act.requiresConfirmation && act.type != "ANSWER_ONLY") {
                            runAction(entryIdx, actIdx, act)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                history += AiChatEntry(
                    isUser = false,
                    text = "Gagal menjalankan AI Cloud: ${com.nexoracloud.app.ai.NexoraEngineBridge.formatUiError(e)}",
                    isError = true,
                )
            } finally {
                streamingPreview = ""
                commandBusy = false
            }
        }
    }

    val engineLabel = when (settings.aiEngineMode) {
        SettingsStore.AI_MODE_CLOUD -> "Cloud AI"
        SettingsStore.AI_MODE_HYBRID -> "Hibrida"
        else -> "Lokal"
    }
    val statusSubtitle = if (settings.aiHubShowStatusPill) {
        "$engineLabel • ${fbStatus.badgeText}"
    } else null

    Column(Modifier.fillMaxSize()) {
        // Header tetap (pinned) dengan latar kaca frosted — tidak pernah tertabrak status bar
        PinnedScreenHeader(
            title = "Pusat AI & Perintah",
            subtitle = statusSubtitle,
            onBack = onBack,
            scrolled = false,
            actions = {
                GlassSurface(
                    Modifier.size(48.dp).testTag("ai_hub_customize_btn"),
                    shape = CircleShape,
                    strong = true,
                    onClick = { showCustomize = true },
                ) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Tune, "Kustomisasi Pusat AI", tint = t.accent, modifier = Modifier.size(21.dp))
                    }
                }
            },
        )

        // Bar tab terpadu yang tetap menempel tepat di bawah header
        Column(
            Modifier
                .fillMaxWidth()
                .background(t.palette.bg.copy(alpha = if (t.perf.glassEffects) 0.88f else 0.98f))
                .padding(horizontal = 12.dp)
                .padding(bottom = 10.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(t.palette.surface.copy(alpha = if (t.perf.glassEffects) 0.72f else 0.96f))
                    .border(1.dp, t.palette.muted.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                visibleTabs.forEach { tab ->
                    val selected = activeTab == tab
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) t.accent else Color.Transparent)
                            .clickable { activeTab = tab }
                            .padding(horizontal = 4.dp, vertical = 8.dp)
                            .testTag("ai_hub_tab_${tab.id}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            tab.label,
                            color = if (selected) Color.White else t.palette.text,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (scroll.value > 6) {
            HorizontalDivider(color = t.palette.muted.copy(alpha = 0.16f))
        }

        // Area gulir terklip & aman dari navigation bar bawah
        Column(
            Modifier
                .weight(1f)
                .clipToBounds()
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp)
                .padding(top = 10.dp, bottom = 28.dp),
        ) {
            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    if (t.motion == MotionLevel.OFF || !t.perf.screenTransitions) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                        (slideInHorizontally(tween(220)) { it / 8 * dir } + fadeIn(tween(180))) togetherWith
                            (slideOutHorizontally(tween(180)) { -it / 10 * dir } + fadeOut(tween(140)))
                    }
                },
                label = "ai_hub_tab_content",
            ) { tab ->
                when (tab) {
                    AiHubTab.ASSISTANT -> AiHubAssistantTab(
                        settings = settings,
                        fbStatus = fbStatus,
                        history = history,
                        commandInput = commandInput,
                        commandBusy = commandBusy,
                        streamingPreview = streamingPreview,
                        onCommandInputChange = { commandInput = it },
                        onSubmitCommand = ::submitCommand,
                        onClearHistory = { history.clear() },
                        onRunAction = { eIdx, aIdx, act ->
                            scope.launch { runAction(eIdx, aIdx, act) }
                        },
                        onOpenAiLive = onOpenAiLive,
                    )
                    AiHubTab.SWITCHES -> AiHubSwitchesTab(
                        settings = settings,
                        fbStatus = fbStatus,
                        expandedMedia = expandedMedia,
                        expandedBehavior = expandedBehavior,
                        expandedAuthority = expandedAuthority,
                        onToggleMedia = { expandedMedia = !expandedMedia },
                        onToggleBehavior = { expandedBehavior = !expandedBehavior },
                        onToggleAuthority = { expandedAuthority = !expandedAuthority },
                        onOpenStatsTab = { activeTab = AiHubTab.STATS },
                    )
                    AiHubTab.STATS -> AiHubStatsTab(
                        settings = settings,
                        fbStatus = fbStatus,
                        stats = stats,
                        indexProgress = indexProgress,
                        testingConnection = testingConnection,
                        testStatus = testStatus,
                        testError = testError,
                        onRunLocalIndex = {
                            settings.put("smart_gallery_ai_indexing", true)
                            FeatureSwitches.syncFrom(settings)
                            SmartGalleryIndexer.schedule(ctx, settings, immediate = true)
                            Toast.makeText(ctx, "Indeks AI lokal dimulai", Toast.LENGTH_SHORT).show()
                        },
                        onTestGemini = {
                            if (testingConnection) return@AiHubStatsTab
                            testingConnection = true
                            testStatus = null
                            testError = false
                            scope.launch {
                                try {
                                    val msg = GeminiAiService.testConnection()
                                    testStatus = msg
                                    testError = false
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    testStatus = com.nexoracloud.app.ai.NexoraEngineBridge.formatUiError(e)
                                    testError = true
                                } finally {
                                    testingConnection = false
                                }
                            }
                        },
                    )
                    AiHubTab.POWER -> AiHubPowerTab(settings = settings)
                }
            }
        }
    }

    if (showCustomize) {
        AiHubCustomizeSheet(
            settings = settings,
            onDismiss = { showCustomize = false },
            onLayoutChanged = {
                val expandAll = settings.aiHubExpandAllGroups
                expandedBehavior = expandAll
                expandedAuthority = expandAll
                if (!settings.aiHubShowPowerTab && activeTab == AiHubTab.POWER) {
                    activeTab = AiHubTab.ASSISTANT
                }
            },
        )
    }
}
