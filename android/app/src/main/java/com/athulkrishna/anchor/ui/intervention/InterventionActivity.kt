package com.athulkrishna.anchor.ui.intervention

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.athulkrishna.anchor.AnchorApplication
import com.athulkrishna.anchor.domain.AnchorEngine
import com.athulkrishna.anchor.domain.AnchorSettings
import com.athulkrishna.anchor.domain.BypassMode
import com.athulkrishna.anchor.domain.InterventionType
import com.athulkrishna.anchor.service.ReInterventionService
import com.athulkrishna.anchor.ui.theme.AnchorExpressiveTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private enum class OverlayStage {
    HARD_BLOCK,
    REINTERVENTION_PROMPT,
    INTERVENTION,
    DECISION,
    TIME_BUDGET_SLIDER
}

class InterventionActivity : ComponentActivity() {

    private var activeIntentState by mutableStateOf<Intent?>(null)
    private var launchGeneration by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        activeIntentState = intent
        launchGeneration++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeIntentState = intent
        launchGeneration = 1

        // Pressing system Back acts as "I don't want to open this app" (saves the user)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val cur = activeIntentState ?: intent
                val pkg = cur.getStringExtra(EXTRA_PACKAGE_NAME) ?: "com.instagram.android"
                val appLabel = cur.getStringExtra(EXTRA_APP_LABEL) ?: "App"
                val isPreview = cur.getBooleanExtra(EXTRA_IS_PREVIEW, false)
                exitToHome(isPreview, pkg, appLabel, recordSave = !isPreview)
            }
        })

        setContent {
            val curIntent = activeIntentState ?: intent
            val gen = launchGeneration

            key(gen) {
                val pkg = curIntent.getStringExtra(EXTRA_PACKAGE_NAME) ?: "com.instagram.android"
                val appLabel = curIntent.getStringExtra(EXTRA_APP_LABEL) ?: "App"
                val hardBlockReason = curIntent.getStringExtra(EXTRA_HARD_BLOCK_REASON)
                val isReIntervention = curIntent.getBooleanExtra(EXTRA_IS_REINTERVENTION, false)
                val elapsedMinutesExtra = curIntent.getIntExtra(EXTRA_ELAPSED_MINUTES, -1).takeIf { it > 0 }
                val isPreview = curIntent.getBooleanExtra(EXTRA_IS_PREVIEW, false)
                val previewTypeName = curIntent.getStringExtra(EXTRA_PREVIEW_TYPE)
                val productivePackage = curIntent.getStringExtra(EXTRA_PRODUCTIVE_PACKAGE).orEmpty()

                val repo = (application as AnchorApplication).repository
                val settings = repo.settings.value
                val appRule = settings.appRules.find { it.packageName == pkg }
                val now = System.currentTimeMillis()
                val attempts24h = AnchorEngine.countAttempts24hForTarget(repo.attempts.value, pkg, now)
                val streakDays = AnchorEngine.calculateSavedStreakDays(repo.attempts.value, now)

                val resolvedType = when {
                    previewTypeName != null -> runCatching { InterventionType.valueOf(previewTypeName) }.getOrDefault(settings.interventionType)
                    isReIntervention -> appRule?.reInterventionType ?: settings.reInterventionType ?: settings.interventionType
                    else -> appRule?.interventionTypeOverride ?: settings.interventionType
                }

                val effectiveDuration = AnchorEngine.effectiveEscalatingDurationSeconds(
                    settings = settings,
                    perAppOverrideSeconds = appRule?.customDurationSeconds,
                    opensToday = repo.countOpensToday(now)
                )
                val maxSliderMins = (appRule?.reInterventionIntervalMinutes ?: settings.reInterventionIntervalMinutes).coerceIn(1, 120)
                val visitStartedAt = repo.getVisitStartedAt(pkg)

                AnchorExpressiveTheme(darkTheme = true) {
                    InterventionFlowScreen(
                        appLabel = appLabel,
                        settings = settings,
                        interventionType = resolvedType,
                        durationSeconds = effectiveDuration,
                        attempts24h = attempts24h,
                        streakDays = streakDays,
                        maxSliderMinutes = maxSliderMins,
                        hardBlockReason = hardBlockReason,
                        isReIntervention = isReIntervention,
                        visitStartedAt = visitStartedAt,
                        elapsedMinutesOverride = elapsedMinutesExtra,
                        isPreview = isPreview,
                        onBuzz = { ms -> if (settings.hapticsEnabled) vibrateOnce(this@InterventionActivity, ms) },
                        onSaveAndExit = { exitToHome(isPreview, pkg, appLabel, recordSave = !isPreview) },
                        productivePackage = productivePackage,
                        onGoProductive = {
                            val target = if (productivePackage.isNotBlank()) packageManager.getLaunchIntentForPackage(productivePackage) else null
                            if (target != null) {
                                target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                startActivity(target)
                                finish()
                            } else {
                                exitToHome(isPreview, pkg, appLabel, recordSave = !isPreview)
                            }
                        },
                        onProceed = { chosenMinutes, intention ->
                            if (isPreview) {
                                finish()
                                return@InterventionFlowScreen
                            }
                            repo.recordAttempt(pkg, appLabel, "opened", intention)
                            val grantMins = chosenMinutes ?: settings.defaultBypassMinutes
                            repo.grantBypass(pkg, grantMins)
                            val reEnabled = appRule?.reInterventionEnabled ?: settings.reInterventionEnabled
                            if (reEnabled) {
                                ReInterventionService.startCountdown(this@InterventionActivity, pkg, appLabel, grantMins)
                            }
                            finish()
                        }
                    )
                }
            }
        }
    }

    private fun exitToHome(isPreview: Boolean, pkg: String, appLabel: String, recordSave: Boolean) {
        if (recordSave) {
            (application as AnchorApplication).repository.recordAttempt(pkg, appLabel, "saved")
        }
        if (!isPreview) {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(homeIntent)
        }
        finish()
    }

    private fun vibrateOnce(context: Context, durationMs: Long) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(durationMs)
            }
        }
    }

    companion object {
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_APP_LABEL = "extra_app_label"
        const val EXTRA_HARD_BLOCK_REASON = "extra_hard_block_reason"
        const val EXTRA_IS_REINTERVENTION = "extra_is_reintervention"
        const val EXTRA_IS_PREVIEW = "extra_is_preview"
        const val EXTRA_PREVIEW_TYPE = "extra_preview_type"
        const val EXTRA_PRODUCTIVE_PACKAGE = "extra_productive_package"
        const val EXTRA_ELAPSED_MINUTES = "extra_elapsed_minutes"
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InterventionFlowScreen(
    appLabel: String,
    settings: AnchorSettings,
    interventionType: InterventionType,
    durationSeconds: Int,
    attempts24h: Int,
    streakDays: Int,
    maxSliderMinutes: Int,
    hardBlockReason: String?,
    isReIntervention: Boolean,
    visitStartedAt: Long?,
    elapsedMinutesOverride: Int? = null,
    isPreview: Boolean,
    onBuzz: (Long) -> Unit,
    onSaveAndExit: () -> Unit,
    productivePackage: String = "",
    onGoProductive: () -> Unit = {},
    onProceed: (chosenMinutes: Int?, intention: String?) -> Unit
) {
    var stage by remember {
        mutableStateOf(
            when {
                hardBlockReason != null -> OverlayStage.HARD_BLOCK
                isReIntervention -> OverlayStage.REINTERVENTION_PROMPT
                else -> OverlayStage.INTERVENTION
            }
        )
    }
    var selectedIntention by remember { mutableStateOf<String?>(null) }

    val gradientBg = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF0F172A),
            Color(0xFF09090B),
            Color(0xFF111827)
        )
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(gradientBg)
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (isPreview) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.padding(bottom = 16.dp)
                ) {
                    Text(
                        text = "PREVIEW MODE",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            when (stage) {
                OverlayStage.HARD_BLOCK -> {
                    Icon(
                        imageVector = Icons.Rounded.Block,
                        contentDescription = null,
                        tint = Color(0xFFEF4444),
                        modifier = Modifier.size(68.dp)
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = "$appLabel is blocked",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = hardBlockReason ?: "Blocked by your active Anchor rules.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color(0xFFA1A1AA),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(32.dp))
                    if (productivePackage.isNotBlank()) {
                        Button(
                            onClick = onGoProductive,
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            shape = RoundedCornerShape(28.dp)
                        ) {
                            Text("Go to Productive Destination", style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Button(
                        onClick = onSaveAndExit,
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(28.dp)
                    ) {
                        Text("Stay Focused & Go Home", style = MaterialTheme.typography.titleMedium)
                    }
                }

                OverlayStage.REINTERVENTION_PROMPT -> {
                    Icon(
                        imageVector = Icons.Rounded.HourglassTop,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = "Do you still need $appLabel?",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    val elapsedMins = elapsedMinutesOverride ?: visitStartedAt?.let {
                        ((System.currentTimeMillis() - it) / 60_000L).toInt().coerceAtLeast(1)
                    } ?: 1
                    Text(
                        text = "You have spent about $elapsedMins minute${if (elapsedMins > 1) "s" else ""} on $appLabel this stretch. That time does not come back.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color(0xFFFACC15),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(32.dp))
                    Button(
                        onClick = onSaveAndExit,
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(28.dp)
                    ) {
                        Text("Close $appLabel", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { stage = OverlayStage.INTERVENTION }) {
                        Text("Run another mindful pause", color = Color(0xFFA1A1AA))
                    }
                }

                OverlayStage.INTERVENTION -> {
                    when (interventionType) {
                        InterventionType.BASIC_BREATH -> BreathingInterventionView(
                            appLabel = appLabel,
                            phrase = settings.breathPhrase,
                            durationSeconds = durationSeconds,
                            showStats = true,
                            attempts24h = attempts24h,
                            streakDays = streakDays,
                            onComplete = { stage = OverlayStage.DECISION }
                        )
                        InterventionType.MINIMAL_BREATH -> BreathingInterventionView(
                            appLabel = appLabel,
                            phrase = "",
                            durationSeconds = durationSeconds,
                            showStats = false,
                            attempts24h = attempts24h,
                            streakDays = streakDays,
                            onComplete = { stage = OverlayStage.DECISION }
                        )
                        InterventionType.MATH_PUZZLE -> MathPuzzleInterventionView(
                            appLabel = appLabel,
                            settings = settings,
                            onBuzz = onBuzz,
                            onCancel = onSaveAndExit,
                            onSolved = {
                                if (settings.bypassMode == BypassMode.COOLDOWN && settings.reInterventionEnabled) {
                                    stage = OverlayStage.TIME_BUDGET_SLIDER
                                } else {
                                    onProceed(null, null)
                                }
                            }
                        )
                        InterventionType.INTENTION -> IntentionInterventionView(
                            appLabel = appLabel,
                            settings = settings,
                            onBuzz = onBuzz,
                            onCancel = onSaveAndExit,
                            onContinue = { intention ->
                                selectedIntention = intention
                                if (settings.bypassMode == BypassMode.COOLDOWN && settings.reInterventionEnabled) {
                                    stage = OverlayStage.TIME_BUDGET_SLIDER
                                } else {
                                    onProceed(null, intention)
                                }
                            }
                        )
                        InterventionType.ALTERNATIVES -> AlternativesInterventionView(
                            appLabel = appLabel,
                            alternatives = settings.healthyAlternatives,
                            onCancel = onSaveAndExit,
                            onContinue = {
                                if (settings.bypassMode == BypassMode.COOLDOWN && settings.reInterventionEnabled) {
                                    stage = OverlayStage.TIME_BUDGET_SLIDER
                                } else {
                                    onProceed(null, null)
                                }
                            }
                        )
                        InterventionType.FUTURE_SELF -> FutureSelfInterventionView(
                            appLabel = appLabel,
                            attempts24h = attempts24h,
                            streakDays = streakDays,
                            onCancel = onSaveAndExit,
                            onContinue = {
                                if (settings.bypassMode == BypassMode.COOLDOWN && settings.reInterventionEnabled) {
                                    stage = OverlayStage.TIME_BUDGET_SLIDER
                                } else {
                                    onProceed(null, null)
                                }
                            }
                        )
                    }
                }

                OverlayStage.DECISION -> {
                    DecisionCheckInView(
                        appLabel = appLabel,
                        streakDays = streakDays,
                        onCancel = onSaveAndExit,
                        onContinue = {
                            if (settings.bypassMode == BypassMode.COOLDOWN && settings.reInterventionEnabled) {
                                stage = OverlayStage.TIME_BUDGET_SLIDER
                            } else {
                                onProceed(null, selectedIntention)
                            }
                        }
                    )
                }

                OverlayStage.TIME_BUDGET_SLIDER -> {
                    TimeBudgetSliderView(
                        appLabel = appLabel,
                        maxMinutes = maxSliderMinutes,
                        attempts24h = attempts24h,
                        onStepTick = { onBuzz(14L) },
                        onCancel = onSaveAndExit,
                        onConfirmMinutes = { mins -> onProceed(mins, selectedIntention) }
                    )
                }
            }
        }
    }
}

@Composable
private fun BreathingInterventionView(
    appLabel: String,
    phrase: String,
    durationSeconds: Int,
    showStats: Boolean,
    attempts24h: Int,
    streakDays: Int,
    onComplete: () -> Unit
) {
    var secondsLeft by remember { mutableIntStateOf(durationSeconds.coerceAtLeast(1)) }
    var elapsed by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (secondsLeft > 0) {
            delay(1000L)
            elapsed++
            secondsLeft--
        }
        onComplete()
    }

    val isInhale = (elapsed % 8) < 4
    val orbScale by animateFloatAsState(
        targetValue = if (isInhale) 1.32f else 0.86f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 22f
        ),
        label = "breathOrbScale"
    )

    if (showStats && phrase.isNotBlank()) {
        Text(
            text = phrase,
            style = MaterialTheme.typography.headlineSmall,
            color = Color(0xFFE2E8F0),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(36.dp))
    }

    Box(
        modifier = Modifier
            .size(164.dp)
            .scale(orbScale)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = if (isInhale) {
                        listOf(Color(0x5522D3EE), Color(0xAA4F46E5))
                    } else {
                        listOf(Color(0x336366F1), Color(0x6606B6D4))
                    }
                )
            )
            .border(2.dp, Color(0x9922D3EE), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (isInhale) "Inhale" else "Exhale",
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${secondsLeft}s left",
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xCCFFFFFF)
            )
        }
    }

    if (showStats) {
        Spacer(Modifier.height(36.dp))
        val statLine = buildString {
            if (attempts24h > 0) append("Attempts to open $appLabel in last 24h: $attempts24h")
            else append("First attempt to open $appLabel today")
            if (streakDays >= 2) append(" • $streakDays-day streak")
        }
        Text(
            text = statLine,
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF94A3B8),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun DecisionCheckInView(
    appLabel: String,
    streakDays: Int,
    onCancel: () -> Unit,
    onContinue: () -> Unit
) {
    val urgeLine = remember(streakDays) {
        val pool = mutableListOf(
            "An urge peaks after about a minute and fades if you do not feed it.",
            "Nothing on this feed will matter in an hour. Your evening could.",
            "You came here on autopilot. Staying is a decision — make it one.",
            "The feed is infinite. Your attention is not."
        )
        if (streakDays >= 2) {
            pool.add("$streakDays days in a row you chose real life instead. Keep the streak.")
        }
        pool.random()
    }

    Icon(
        imageVector = Icons.Rounded.Spa,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.secondary,
        modifier = Modifier.size(56.dp)
    )
    Spacer(Modifier.height(16.dp))
    Text(
        text = "Mindful Check-in",
        style = MaterialTheme.typography.headlineMedium,
        color = Color(0xFFFACC15)
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = "You paused. Do you still want to open $appLabel?",
        style = MaterialTheme.typography.bodyLarge,
        color = Color(0xFFE2E8F0),
        textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(12.dp))
    Text(
        text = urgeLine,
        style = MaterialTheme.typography.bodyMedium,
        color = Color(0xFFFACC15),
        textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(32.dp))
    Button(
        onClick = onCancel,
        modifier = Modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(28.dp)
    ) {
        Text("No, I don't want to open $appLabel", style = MaterialTheme.typography.titleMedium)
    }
    Spacer(Modifier.height(12.dp))
    OutlinedButton(
        onClick = onContinue,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(28.dp)
    ) {
        Text("Yes, I need to open it", color = Color(0xFFA1A1AA))
    }
}

@Composable
private fun TimeBudgetSliderView(
    appLabel: String,
    maxMinutes: Int,
    attempts24h: Int,
    onStepTick: () -> Unit,
    onCancel: () -> Unit,
    onConfirmMinutes: (Int) -> Unit
) {
    val safeMax = maxMinutes.coerceAtLeast(2)
    var sliderValue by remember { mutableIntStateOf(1) }
    val eq = remember(sliderValue) { AnchorEngine.calculateTimeEquivalents(sliderValue) }

    Text(
        text = "How much time do you need on $appLabel?",
        style = MaterialTheme.typography.headlineMedium,
        color = Color.White,
        textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = "Be realistic — give yourself only the time you need for the task in mind.",
        style = MaterialTheme.typography.bodyMedium,
        color = Color(0xFFA1A1AA),
        textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(32.dp))
    Text(
        text = "$sliderValue minute${if (sliderValue > 1) "s" else ""}",
        style = MaterialTheme.typography.displaySmall,
        color = MaterialTheme.colorScheme.secondary
    )
    Spacer(Modifier.height(12.dp))
    Slider(
        value = sliderValue.toFloat(),
        onValueChange = { raw ->
            val next = raw.roundToInt().coerceIn(1, safeMax)
            if (next != sliderValue) {
                sliderValue = next
                onStepTick()
            }
        },
        valueRange = 1f..safeMax.toFloat(),
        steps = (safeMax - 2).coerceAtLeast(0),
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(16.dp))
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF18181B)),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        val costMsg = buildString {
            append("That is about ${eq.bookPages} book page${if (eq.bookPages > 1) "s" else ""}, ")
            append("${eq.walkMeters} m of a walk, or ${eq.languageWords} new language words.")
            if (attempts24h > 0) {
                append(" You already opened $appLabel $attempts24h time${if (attempts24h > 1) "s" else ""} today.")
            }
        }
        Text(
            text = costMsg,
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFFFACC15),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(16.dp)
        )
    }
    Spacer(Modifier.height(32.dp))
    Button(
        onClick = onCancel,
        modifier = Modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(28.dp)
    ) {
        Text("I don't want to open $appLabel", style = MaterialTheme.typography.titleMedium)
    }
    Spacer(Modifier.height(12.dp))
    TextButton(onClick = { onConfirmMinutes(sliderValue) }) {
        Text("Continue to $appLabel for $sliderValue min", color = Color(0xFFA1A1AA))
    }
}

@Composable
private fun MathPuzzleInterventionView(
    appLabel: String,
    settings: AnchorSettings,
    onBuzz: (Long) -> Unit,
    onCancel: () -> Unit,
    onSolved: () -> Unit
) {
    var problem by remember { mutableStateOf(AnchorEngine.generateMathProblem(settings.mathComplexity)) }
    var input by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf("") }
    val isSolved = input.trim().trimStart('0').ifEmpty { input.trim() } == problem.answer

    Text(
        text = "Solve to unlock $appLabel",
        style = MaterialTheme.typography.headlineMedium,
        color = Color(0xFFFACC15),
        textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(16.dp))
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF18181B)),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = problem.question,
            fontFamily = FontFamily.Monospace,
            fontSize = 32.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color(0xFFFACC15),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(24.dp)
        )
    }
    Spacer(Modifier.height(16.dp))
    OutlinedTextField(
        value = input,
        onValueChange = { raw ->
            val clean = raw.trim().replace(Regex("^0+(?=\\d)"), "")
            if (clean == problem.answer) {
                input = clean
                statusMsg = "Match! You can proceed."
                onBuzz(20L)
            } else if (problem.answer.startsWith(clean)) {
                input = clean
                statusMsg = ""
            } else {
                onBuzz(70L)
                input = ""
                problem = AnchorEngine.generateMathProblem(settings.mathComplexity)
                statusMsg = "Incorrect — new puzzle generated!"
            }
        },
        label = { Text("Answer") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth()
    )
    if (statusMsg.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = statusMsg,
            color = if (isSolved) Color(0xFF4ADE80) else Color(0xFFFCA5A5),
            style = MaterialTheme.typography.bodyMedium
        )
    }
    Spacer(Modifier.height(24.dp))
    Button(
        onClick = onCancel,
        modifier = Modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(28.dp)
    ) {
        Text("No, go back to Home")
    }
    Spacer(Modifier.height(10.dp))
    FilledTonalButton(
        onClick = onSolved,
        enabled = isSolved,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(28.dp)
    ) {
        Text("Open $appLabel")
    }
}

@Composable
private fun IntentionInterventionView(
    appLabel: String,
    settings: AnchorSettings,
    onBuzz: (Long) -> Unit,
    onCancel: () -> Unit,
    onContinue: (String) -> Unit
) {
    val options = listOf(
        "work" to "Essential for work or study",
        "comm" to "Message someone / quick reply",
        "info" to "Look up specific information",
        "bored" to "Mindless scrolling / bored"
    )
    var selectedId by remember { mutableStateOf<String?>(null) }
    var showBoredMath by remember { mutableStateOf(false) }
    var boredProblem by remember { mutableStateOf(AnchorEngine.generateMathProblem(settings.mathComplexity)) }
    var boredAnswer by remember { mutableStateOf("") }
    val boredSolved = boredAnswer.trim() == boredProblem.answer

    Text(
        text = "State Your Intention",
        style = MaterialTheme.typography.headlineMedium,
        color = Color(0xFFFACC15)
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = "Why are you opening $appLabel right now?",
        style = MaterialTheme.typography.bodyLarge,
        color = Color(0xFFA1A1AA)
    )
    Spacer(Modifier.height(20.dp))
    options.forEach { (id, label) ->
        val selected = selectedId == id
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (selected) Color(0xFF27272A) else Color(0xFF18181B)
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .clickable {
                    selectedId = id
                    showBoredMath = false
                    boredAnswer = ""
                }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(12.dp)
            ) {
                RadioButton(selected = selected, onClick = {
                    selectedId = id
                    showBoredMath = false
                    boredAnswer = ""
                })
                Text(label, color = Color.White, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }

    if (selectedId == "bored" && settings.intentionWarningEnabled) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Warning: Mindless browsing is a time sink. Consider closing $appLabel instead.",
            color = Color(0xFFFCA5A5),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
    }

    if (showBoredMath) {
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Prove you mean it: ${boredProblem.question}",
            fontFamily = FontFamily.Monospace,
            color = Color(0xFFFACC15),
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = boredAnswer,
            onValueChange = { raw ->
                val clean = raw.trim().replace(Regex("^0+(?=\\d)"), "")
                if (clean == boredProblem.answer || boredProblem.answer.startsWith(clean)) {
                    boredAnswer = clean
                    if (clean == boredProblem.answer) onBuzz(20L)
                } else {
                    onBuzz(70L)
                    boredAnswer = ""
                    boredProblem = AnchorEngine.generateMathProblem(settings.mathComplexity)
                }
            },
            label = { Text("Solve to open anyway") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
    }

    Spacer(Modifier.height(24.dp))
    Button(
        onClick = onCancel,
        modifier = Modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(28.dp)
    ) {
        Text("Close & Stay Focused")
    }
    Spacer(Modifier.height(10.dp))
    FilledTonalButton(
        onClick = {
            val id = selectedId ?: return@FilledTonalButton
            if (id == "bored" && settings.intentionWarningEnabled && !showBoredMath) {
                showBoredMath = true
                boredProblem = AnchorEngine.generateMathProblem(settings.mathComplexity)
            } else {
                onContinue(id)
            }
        },
        enabled = selectedId != null && (!showBoredMath || boredSolved),
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(28.dp)
    ) {
        Text(if (showBoredMath && !boredSolved) "Solve above to open anyway" else "Open $appLabel")
    }
}

@Composable
private fun AlternativesInterventionView(
    appLabel: String,
    alternatives: List<String>,
    onCancel: () -> Unit,
    onContinue: () -> Unit
) {
    var countdown by remember { mutableIntStateOf(5) }
    LaunchedEffect(Unit) {
        while (countdown > 0) {
            delay(1000L)
            countdown--
        }
    }

    Text(
        text = "Healthy Alternatives",
        style = MaterialTheme.typography.headlineMedium,
        color = Color(0xFFFACC15)
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = "Would you rather do one of these instead of opening $appLabel?",
        style = MaterialTheme.typography.bodyLarge,
        color = Color(0xFFA1A1AA),
        textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(20.dp))
    alternatives.forEach { alt ->
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF18181B)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
        ) {
            Text(alt, color = Color.White, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(14.dp))
        }
    }
    Spacer(Modifier.height(24.dp))
    Button(
        onClick = onCancel,
        modifier = Modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(28.dp)
    ) {
        Text("Yes, I will do one of these!")
    }
    Spacer(Modifier.height(10.dp))
    OutlinedButton(
        onClick = onContinue,
        enabled = countdown == 0,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(28.dp)
    ) {
        Text(if (countdown > 0) "No, open $appLabel (${countdown}s)" else "No, open $appLabel")
    }
}

@Composable
private fun FutureSelfInterventionView(
    appLabel: String,
    attempts24h: Int,
    streakDays: Int,
    onCancel: () -> Unit,
    onContinue: () -> Unit
) {
    var countdown by remember { mutableIntStateOf(5) }
    LaunchedEffect(Unit) {
        while (countdown > 0) {
            delay(1000L)
            countdown--
        }
    }

    val letter = remember(appLabel, attempts24h, streakDays) {
        buildString {
            append("One year from now, I will not remember a single thing from this feed. I will remember what I did with my evenings. ")
            if (attempts24h > 0) {
                append("You have opened $appLabel $attempts24h time${if (attempts24h > 1) "s" else ""} today already — at that pace roughly ${attempts24h * 365} visits a year traded away. ")
            } else {
                append("This is your first visit today. Keep the streak — future you is counting on it. ")
            }
            if (streakDays >= 2) {
                append("Protect your $streakDays-day streak of choosing real life. ")
            }
            append("Close this app and do one real thing with the next few minutes.")
        }
    }

    Text(
        text = "A letter from future you",
        style = MaterialTheme.typography.headlineMedium,
        color = Color(0xFFFACC15),
        textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(20.dp))
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF18181B)),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = letter,
            style = MaterialTheme.typography.bodyLarge,
            color = Color(0xFFE2E8F0),
            modifier = Modifier.padding(20.dp)
        )
    }
    Spacer(Modifier.height(24.dp))
    Button(
        onClick = onCancel,
        modifier = Modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(28.dp)
    ) {
        Text("I will do something real instead")
    }
    Spacer(Modifier.height(10.dp))
    OutlinedButton(
        onClick = onContinue,
        enabled = countdown == 0,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(28.dp)
    ) {
        Text(if (countdown > 0) "Open anyway (${countdown}s)" else "Open anyway")
    }
}
