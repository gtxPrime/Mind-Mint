package com.gxdevs.mindmint.Activities

import android.app.AlertDialog
import android.app.Dialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.LayoutInflater
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Dialog as ComposeDialog
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.gxdevs.mindmint.Common.IntentActions
import com.gxdevs.mindmint.R
import com.gxdevs.mindmint.Services.AppUsageAccessibilityService
import com.gxdevs.mindmint.Utils.ChallengeLockManager
import com.gxdevs.mindmint.Utils.PauseManager
import com.gxdevs.mindmint.Utils.ProtectionRules
import com.gxdevs.mindmint.Utils.SettingsLockManager
import com.gxdevs.mindmint.Utils.Utils
import com.gxdevs.mindmint.Activities.LockChallengeActivity
import com.gxdevs.mindmint.db.MindMintRoomDatabase
import com.gxdevs.mindmint.db.dao.BlockedAppDao
import com.gxdevs.mindmint.db.entities.BlockedAppEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.gxdevs.mindmint.Utils.AdultDomainListManager
import com.gxdevs.mindmint.Utils.BlockedSitesManager
import kotlin.time.Duration.Companion.milliseconds

class BlockerControlActivity : AppCompatActivity() {

    private lateinit var sharedPrefs: SharedPreferences
    private lateinit var database: MindMintRoomDatabase
    private lateinit var blockedAppDao: BlockedAppDao
    private lateinit var settingsLockMgr: SettingsLockManager
    private lateinit var challengeLockMgr: ChallengeLockManager

    private val isAuthenticatedState = mutableStateOf(false)

    private fun showAdultListDownloadDialogAndEnsure(onFinished: (Boolean) -> Unit) {
        val builder = AlertDialog.Builder(this)
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_adult_list_progress, null)
        builder.setView(dialogView)
        builder.setCancelable(false)
        val progressDialog = builder.create()
        progressDialog.window?.setBackgroundDrawable(0.toDrawable())
        progressDialog.show()

        AdultDomainListManager.downloadAndBuildList(this,
            object : AdultDomainListManager.OnDownloadCompleteListener {
                override fun onSuccess(mergedFileBytes: Long, sha256Hex: String?, deduped: Boolean) {
                    runOnUiThread {
                        progressDialog.dismiss()
                        Toast.makeText(this@BlockerControlActivity, "List updated successfully", Toast.LENGTH_SHORT).show()
                        onFinished(true)
                    }
                }

                override fun onError(e: Exception) {
                    runOnUiThread {
                        progressDialog.dismiss()
                        Toast.makeText(this@BlockerControlActivity, "Update failed: ${e.message}", Toast.LENGTH_SHORT).show()
                        onFinished(false)
                    }
                }
            }, false)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        sharedPrefs = PreferenceManager.getDefaultSharedPreferences(this)
        database = MindMintRoomDatabase.getInstance(this)
        blockedAppDao = database.blockedAppDao()
        settingsLockMgr = SettingsLockManager(this)
        challengeLockMgr = ChallengeLockManager(this)

        settingsLockMgr.authenticate(this, "Access Blocker & Lock Center", object : SettingsLockManager.AuthCallback {
            override fun onSuccess() { isAuthenticatedState.value = true }
            override fun onFailure(reason: String?) { finish() }
        })

        setContent {
            val isAuthenticated by remember { isAuthenticatedState }

            if (isAuthenticated) {
                BlockerControlScreen(
                    onBackClick = { finish() },
                    sharedPrefs = sharedPrefs,
                    blockedAppDao = blockedAppDao,
                    settingsLockMgr = settingsLockMgr,
                    activityContext = this@BlockerControlActivity,
                    onShowAdultListDownload = { onFinished ->
                        showAdultListDownloadDialogAndEnsure(onFinished)
                    }
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(themeColor(R.attr.app_bg, Color(0xFFF2F4F6))),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = themeColor(R.attr.brand_pink, Color(0xFFFF6B6B))
                    )
                }
            }
        }
    }
}

/** Compose dialogs wrap the context, so a plain cast to an activity fails inside them. */
private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}

/** Runs [onAllowed] at once when blocking gets stronger, and only after the lock is passed when it gets weaker. */
private fun guardWeakening(
    activity: FragmentActivity?,
    lockMgr: SettingsLockManager,
    weaker: Boolean,
    reason: String,
    onDenied: () -> Unit = {},
    onAllowed: () -> Unit
) {
    if (!weaker || !lockMgr.needsWeakeningCheck()) {
        onAllowed()
    } else if (activity == null) {
        onDenied()
    } else {
        lockMgr.authorizeWeakening(activity, reason, object : SettingsLockManager.AuthCallback {
            override fun onSuccess() = onAllowed()
            override fun onFailure(reason: String?) = onDenied()
        })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockerControlScreen(
    onBackClick: () -> Unit,
    sharedPrefs: SharedPreferences,
    blockedAppDao: BlockedAppDao?,
    settingsLockMgr: SettingsLockManager,
    activityContext: FragmentActivity?,
    onShowAdultListDownload: ((Boolean) -> Unit) -> Unit
) {
    val context = LocalContext.current
    // B4: removed unused rememberCoroutineScope()

    val PoppinsFamily = remember { FontFamily(Font(R.font.poppins_semibold)) }
    val InterFamily = remember { FontFamily(Font(R.font.inter18regular)) }

    val appBg = themeColor(R.attr.app_bg, Color(0xFFF2F4F6))
    val textPrimary = themeColor(R.attr.text_primary, Color(0xFF1F2937))
    val textTertiary = themeColor(R.attr.text_tertiary, Color(0xFF94A3B8))
    val brandPink = themeColor(R.attr.brand_pink, Color(0xFFFF6B6B))

    // Preferences States
    var isServicePaused by remember { mutableStateOf(PauseManager.isPaused(context)) }
    var blockerIntensity by remember { mutableIntStateOf(sharedPrefs.getInt(ChallengeLockManager.PREF_BLOCKER_INTENSITY, 0)) }
    var blockWebsites by remember { mutableStateOf(sharedPrefs.getBoolean(AppUsageAccessibilityService.PREF_BLOCK_BROWSERS_DOOMSCROLLING_ENABLED, false)) }
    var blockAdultContent by remember { mutableStateOf(sharedPrefs.getBoolean(AppUsageAccessibilityService.PREF_BLOCK_ADULT_SITES_ENABLED, false)) }
    var settingsLockEnabled by remember { mutableStateOf(settingsLockMgr.isLockEnabled) }
    var deviceAdminActive by remember {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val component = ComponentName(context, "com.gxdevs.mindmint.Receivers.MindMintDeviceAdminReceiver")
        mutableStateOf(dpm?.isAdminActive(component) == true)
    }

    // Apps state from Room Database
    val defaultDisplayApps = remember {
        listOf(
            BlockedAppEntity().apply { packageName = "com.google.android.youtube"; appName = "YouTube Shorts"; isRestricted = false; scope = "section"; useMod = false; sectionViewId = Utils.YtViewId },
            BlockedAppEntity().apply { packageName = "com.instagram.android"; appName = "Instagram Reels"; isRestricted = false; scope = "section"; useMod = false; sectionViewId = Utils.instaViewId },
            BlockedAppEntity().apply { packageName = "com.snapchat.android"; appName = "Snapchat Highlights"; isRestricted = false; scope = "section"; useMod = false; sectionViewId = Utils.snapViewId },
            BlockedAppEntity().apply { packageName = "com.facebook.katana"; appName = "Facebook"; isRestricted = false; scope = "section"; useMod = false; sectionViewId = Utils.facebookViewId },
            BlockedAppEntity().apply { packageName = "com.linkedin.android"; appName = "LinkedIn"; isRestricted = false; scope = "section"; useMod = false; sectionViewId = Utils.linkedinViewId },
            BlockedAppEntity().apply { packageName = "com.reddit.frontpage"; appName = "Reddit"; isRestricted = false; scope = "section"; useMod = false; sectionViewId = Utils.redditViewId },
            BlockedAppEntity().apply { packageName = "com.ss.android.ugc.trill"; appName = "TikTok"; isRestricted = false; scope = "section"; useMod = false; sectionViewId = Utils.tiktokViewId },
            BlockedAppEntity().apply { packageName = "com.twitter.android"; appName = "Twitter"; isRestricted = false; scope = "section"; useMod = false; sectionViewId = Utils.twitterViewId }
        )
    }
    var appsList by remember { mutableStateOf(defaultDisplayApps, neverEqualPolicy()) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            blockedAppDao?.let { dao ->
                val allApps = dao.getAllSync()
                val displayApps = allApps.filter { !isModPackage(it.packageName) }
                if (displayApps.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        appsList = displayApps
                    }
                }
            }
        }
    }

    // Pause Dialog States
    var showPauseDialog by remember { mutableStateOf(false) }
    var showNuclearWarningDialog by remember { mutableStateOf(false) }

    // U3: Live countdown text shown while the blocker is paused
    var pauseCountdownText by remember { mutableStateOf("") }
    LaunchedEffect(isServicePaused) {
        if (isServicePaused) {
            while (true) {
                val resumeTime = sharedPrefs.getLong("resumeTime", 0L)
                val remaining = resumeTime - System.currentTimeMillis()
                if (remaining <= 0 || !PauseManager.isPaused(context)) { isServicePaused = false; pauseCountdownText = ""; break }
                val h = remaining / 3_600_000L
                val m = (remaining / 60_000L) % 60
                val s = (remaining / 1_000L) % 60
                pauseCountdownText = "%02dh %02dm %02ds".format(h, m, s)
                delay(1000L.milliseconds)
            }
        } else {
            pauseCountdownText = ""
        }
    }

    fun notifyServiceConfigChanged() {
        activityContext?.let {
            val intent = Intent(IntentActions.getActionUpdatePackages(it)).apply {
                setPackage(it.packageName)
            }
            it.sendBroadcast(intent)
        }
    }

    fun setServicePauseState(paused: Boolean, duration: Long) {
        activityContext?.let {
            val changed = if (paused) PauseManager.pause(it, duration) else { PauseManager.resume(it); true }
            if (changed) isServicePaused = paused
            else Toast.makeText(it, "Blocking can't be paused right now.", Toast.LENGTH_SHORT).show()
        }
    }

    fun saveIntensity(level: Int) {
        // B3: Combined into a single atomic edit{} call (was two separate calls)
        sharedPrefs.edit {
            putInt(ChallengeLockManager.PREF_BLOCKER_INTENSITY, level)
            // "oneday" belongs to Permanent. Left behind, it would lock lower levels for a day too.
            if (level != 4 && sharedPrefs.getString(ChallengeLockManager.PREF_BLOCKER_CHALLENGE_TYPE, "none") == "oneday") {
                putString(ChallengeLockManager.PREF_BLOCKER_CHALLENGE_TYPE, "math")
            }
            when (level) {
                2 -> {
                    putBoolean(AppUsageAccessibilityService.PREF_REMIND_DOOM_SCROLLING_ENABLED, true)
                    putBoolean(AppUsageAccessibilityService.PREF_BLOCK_AFTER_WASTED_TIME_ENABLED, false)
                }
                3 -> {
                    putBoolean(AppUsageAccessibilityService.PREF_REMIND_DOOM_SCROLLING_ENABLED, true)
                    putBoolean(AppUsageAccessibilityService.PREF_BLOCK_AFTER_WASTED_TIME_ENABLED, true)
                }
                4 -> {
                    putBoolean(AppUsageAccessibilityService.PREF_REMIND_DOOM_SCROLLING_ENABLED, false)
                    putBoolean(AppUsageAccessibilityService.PREF_BLOCK_AFTER_WASTED_TIME_ENABLED, false)
                    putString(ChallengeLockManager.PREF_BLOCKER_CHALLENGE_TYPE, "oneday")
                }
                else -> {
                    putBoolean(AppUsageAccessibilityService.PREF_REMIND_DOOM_SCROLLING_ENABLED, false)
                    putBoolean(AppUsageAccessibilityService.PREF_BLOCK_AFTER_WASTED_TIME_ENABLED, false)
                }
            }
        }
        // A finished wait only counts for the Permanent period it was started in.
        ChallengeLockManager(context).clearPermanentRelease()
        if (level == 4 && isServicePaused) setServicePauseState(false, 0)
        blockerIntensity = level
        notifyServiceConfigChanged()
    }

    fun requestIntensity(level: Int) {
        val current = sharedPrefs.getInt(ChallengeLockManager.PREF_BLOCKER_INTENSITY, 0)
        if (level == current) return
        val weaker = ProtectionRules.isWeakerLevel(context, current, level)
        guardWeakening(activityContext, settingsLockMgr, weaker, "Lower Blocker Level") {
            if (level == ProtectionRules.INTENSITY_PERMANENT) showNuclearWarningDialog = true
            else saveIntensity(level)
        }
    }

    val pageScroll = rememberScrollState()
    val pageScope = rememberCoroutineScope()

    // Can change in Settings while this screen is in the background
    var accessibilityOn by remember { mutableStateOf(Utils.isAccessibilityPermissionGranted(context)) }
    DisposableEffect(activityContext) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibilityOn = Utils.isAccessibilityPermissionGranted(context)
                isServicePaused = PauseManager.isPaused(context)
                val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                deviceAdminActive = dpm?.isAdminActive(
                    ComponentName(context, "com.gxdevs.mindmint.Receivers.MindMintDeviceAdminReceiver")
                ) == true
            }
        }
        activityContext?.lifecycle?.addObserver(observer)
        onDispose { activityContext?.lifecycle?.removeObserver(observer) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(appBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .animateContentSize()
                .verticalScroll(pageScroll)
                .padding(bottom = 24.dp)
        ) {
            // Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "APPS AND WEBSITES",
                        fontFamily = PoppinsFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        color = textTertiary,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "Blocker",
                        fontFamily = PoppinsFamily,
                        fontWeight = FontWeight.Normal,
                        fontSize = 28.sp,
                        color = textPrimary
                    )
                }
            }

            // Says what is really happening, so nobody relies on a blocker that isn't blocking
            val blockedAppCount = appsList.count { it.isRestricted }
            val blocksSomething = blockedAppCount > 0 || blockWebsites || blockAdultContent
            val isBlocking = accessibilityOn && !isServicePaused && blockerIntensity > 0
            val statusTitle = when {
                !accessibilityOn || blockerIntensity == 0 -> "Blocking is off"
                isServicePaused -> "Blocking is paused"
                !blocksSomething -> "Nothing to block yet"
                blockerIntensity == ProtectionRules.INTENSITY_REMINDER -> "Reminders are on"
                else -> "Blocking is on"
            }
            val statusText = when {
                !accessibilityOn -> "Turn on accessibility access to start"
                blockerIntensity == 0 -> "Choose a blocker level below to start"
                isServicePaused -> if (pauseCountdownText.isNotEmpty()) "Resumes in $pauseCountdownText" else "Resumes soon"
                !blocksSomething -> "Pick at least one app below"
                else -> {
                    val level = blockerLevels.first { it.value == blockerIntensity }.name
                    when (blockedAppCount) {
                        0 -> "Websites · $level"
                        1 -> "1 app · $level"
                        else -> "$blockedAppCount apps · $level"
                    }
                }
            }

            // Blocker Switch Card
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = themeColor(R.attr.surface_card, Color.White)
                ),
                border = BorderStroke(1.dp, themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(themeColor(R.attr.block_bg, Color(0xFFFFF1F2))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.shield),
                            contentDescription = null,
                            tint = if (isBlocking && blocksSomething) brandPink else textTertiary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = statusTitle,
                            fontFamily = PoppinsFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp,
                            color = textPrimary
                        )
                        Text(
                            text = statusText,
                            fontFamily = InterFamily,
                            fontSize = 13.sp,
                            color = textTertiary
                        )
                    }
                    Switch(
                        checked = isBlocking,
                        onCheckedChange = { checked ->
                            if (!checked) {
                                // S5: PERMANENT mode cannot be paused
                                if (blockerIntensity == 4) {
                                    Toast.makeText(activityContext, "Cannot pause — Permanent lock is active.", Toast.LENGTH_SHORT).show()
                                } else if (settingsLockMgr.needsWeakeningCheck() && activityContext != null) {
                                    settingsLockMgr.authorizeWeakening(activityContext, "Pause Blocker Protection", object : SettingsLockManager.AuthCallback {
                                        override fun onSuccess() { showPauseDialog = true }
                                        override fun onFailure(reason: String?) {}
                                    })
                                } else {
                                    showPauseDialog = true
                                }
                            } else if (!accessibilityOn) {
                                activityContext?.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            } else {
                                if (isServicePaused) setServicePauseState(false, 0)
                                if (blockerIntensity == 0) requestIntensity(ProtectionRules.INTENSITY_FRICTION)
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = brandPink,
                            uncheckedThumbColor = textTertiary,
                            uncheckedTrackColor = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))
                        )
                    )
                }
            }
            Spacer(modifier = Modifier.height(20.dp))

            val coroutineScope = rememberCoroutineScope()
            fun reloadAppsList() {
                coroutineScope.launch(Dispatchers.IO) {
                    blockedAppDao?.let { dao ->
                        val allApps = dao.getAllSync()
                        val displayApps = allApps.filter { !isModPackage(it.packageName) }
                        withContext(Dispatchers.Main) {
                            appsList = displayApps
                        }
                    }
                }
            }

            // Both locks start off, so blocking could be switched off with one tap
            if (isBlocking && blocksSomething && (!settingsLockEnabled || !deviceAdminActive)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(brandPink.copy(alpha = 0.12f))
                        .clickable(role = Role.Button) {
                            pageScope.launch { pageScroll.animateScrollTo(pageScroll.maxValue) }
                        }
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Make it harder to quit",
                            fontFamily = PoppinsFamily,
                            fontSize = 15.sp,
                            color = textPrimary
                        )
                        Text(
                            text = when {
                                settingsLockEnabled -> "Turn on Uninstall Protection"
                                deviceAdminActive -> "Turn on Settings Lock"
                                else -> "Turn on Settings Lock and Uninstall Protection"
                            },
                            fontFamily = InterFamily,
                            fontSize = 12.sp,
                            color = textTertiary
                        )
                    }
                    Icon(
                        painter = painterResource(id = R.drawable.ic_chevron_right),
                        contentDescription = null,
                        tint = brandPink,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            RestrictedAppsGridSection(
                appsList = appsList,
                blockedAppDao = blockedAppDao,
                notifyService = { notifyServiceConfigChanged() },
                PoppinsFamily = PoppinsFamily,
                InterFamily = InterFamily,
                textPrimary = textPrimary,
                textTertiary = textTertiary,
                brandPink = brandPink,
                settingsLockMgr = settingsLockMgr,
                activityContext = activityContext,
                onAppUpdated = { updatedApp ->
                    appsList = appsList.map {
                        if (it.packageName != updatedApp.packageName) it
                        else BlockedAppEntity().apply {
                            packageName = updatedApp.packageName
                            appName = updatedApp.appName
                            isRestricted = updatedApp.isRestricted
                            scope = updatedApp.scope
                            useMod = updatedApp.useMod
                            sectionViewId = updatedApp.sectionViewId
                        }
                    }
                }
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Intensity Card
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = themeColor(R.attr.surface_card, Color.White)
                ),
                border = BorderStroke(1.dp, themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "Blocker Level",
                        fontFamily = PoppinsFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        color = textPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    BlockerLevelPicker(
                        selected = blockerIntensity,
                        onSelect = { requestIntensity(it) },
                        PoppinsFamily = PoppinsFamily,
                        InterFamily = InterFamily,
                        textPrimary = textPrimary,
                        textSecondary = themeColor(R.attr.text_secondary, Color(0xFF64748B)),
                        brandPink = brandPink
                    )
                }
            }

            // Dynamic Level Settings Card
            AnimatedVisibility(
                visible = blockerIntensity > 0,
                enter = expandVertically(animationSpec = tween(400)) + fadeIn(),
                exit = shrinkVertically(animationSpec = tween(300)) + fadeOut()
            ) {
                Column {
                    Spacer(modifier = Modifier.height(20.dp))
                    Card(
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = themeColor(R.attr.surface_nested, Color(0xFFF8FAFC))
                        ),
                        border = BorderStroke(1.dp, themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))),
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize()
                            .padding(horizontal = 16.dp)
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            when (blockerIntensity) {
                                1 -> { // FRICTION
                                    ChallengeSelectorSection(
                                        sharedPrefs = sharedPrefs,
                                        settingsLockMgr = settingsLockMgr,
                                        activityContext = activityContext,
                                        PoppinsFamily = PoppinsFamily,
                                        brandPink = brandPink,
                                        textPrimary = textPrimary,
                                        textTertiary = textTertiary,
                                        onChanged = { notifyServiceConfigChanged() }
                                    )
                                }
                                2 -> { // REMINDER
                                    ReminderIntervalSliders(
                                        sharedPrefs = sharedPrefs,
                                        settingsLockMgr = settingsLockMgr,
                                        activityContext = activityContext,
                                        PoppinsFamily = PoppinsFamily,
                                        InterFamily = InterFamily,
                                        brandPink = brandPink,
                                        textPrimary = textPrimary,
                                        textTertiary = textTertiary,
                                        onChanged = { notifyServiceConfigChanged() }
                                    )
                                }
                                3 -> { // TEMP LOCK
                                    TempLockSliders(
                                        sharedPrefs = sharedPrefs,
                                        settingsLockMgr = settingsLockMgr,
                                        activityContext = activityContext,
                                        PoppinsFamily = PoppinsFamily,
                                        InterFamily = InterFamily,
                                        brandPink = brandPink,
                                        textPrimary = textPrimary,
                                        textTertiary = textTertiary,
                                        onChanged = { notifyServiceConfigChanged() }
                                    )
                                }
                                4 -> { // PERMANENT
                                    Text(
                                        text = "⚠️ WARNING: Selected apps are permanently locked. You cannot bypass or disable blocker features while this mode is active.",
                                        fontFamily = InterFamily,
                                        fontSize = 13.sp,
                                        color = brandPink,
                                        lineHeight = 18.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Other Blocker Switches Card
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = themeColor(R.attr.surface_card, Color.White)
                ),
                border = BorderStroke(1.dp, themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Column {
                    // Web Blocker
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (activityContext != null && !Utils.isAccessibilityPermissionGranted(activityContext)) {
                                    Toast.makeText(activityContext, "Accessibility permission is required.", Toast.LENGTH_SHORT).show()
                                } else if (activityContext != null) {
                                    val intent = ComponentName(activityContext, "com.gxdevs.mindmint.Activities.SiteBlockerActivity")
                                    activityContext.startActivity(Intent().setComponent(intent))
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Web Blocker", fontFamily = PoppinsFamily, fontSize = 15.sp, color = textPrimary)
                            Text(
                                text = if (blockWebsites) "Block the websites you choose (Tap to edit sites)" else "Block the websites you choose",
                                fontFamily = InterFamily,
                                fontSize = 12.sp,
                                color = textTertiary
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Switch(
                            checked = blockWebsites,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    if (activityContext != null && !Utils.isAccessibilityPermissionGranted(activityContext)) {
                                        Toast.makeText(activityContext, "Accessibility permission is required.", Toast.LENGTH_SHORT).show()
                                    } else {
                                        sharedPrefs.edit {
                                            putBoolean(
                                                AppUsageAccessibilityService.PREF_BLOCK_BROWSERS_DOOMSCROLLING_ENABLED,
                                                true
                                            )
                                        }
                                        blockWebsites = true
                                        if (activityContext != null) {
                                            BlockedSitesManager.seedDefaultsIfFirstTimeAndEmpty(activityContext)
                                        }
                                        notifyServiceConfigChanged()
                                    }
                                } else {
                                    if (settingsLockMgr.needsWeakeningCheck() && activityContext != null) {
                                        settingsLockMgr.authorizeWeakening(activityContext, "Disable Web Blocker", object : SettingsLockManager.AuthCallback {
                                            override fun onSuccess() {
                                                sharedPrefs.edit {
                                                    putBoolean(
                                                        AppUsageAccessibilityService.PREF_BLOCK_BROWSERS_DOOMSCROLLING_ENABLED,
                                                        false
                                                    )
                                                }
                                                blockWebsites = false
                                                notifyServiceConfigChanged()
                                            }
                                            override fun onFailure(reason: String?) {}
                                        })
                                    } else {
                                        sharedPrefs.edit {
                                            putBoolean(
                                                AppUsageAccessibilityService.PREF_BLOCK_BROWSERS_DOOMSCROLLING_ENABLED,
                                                false
                                            )
                                        }
                                        blockWebsites = false
                                        notifyServiceConfigChanged()
                                    }
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = brandPink,
                                uncheckedThumbColor = textTertiary,
                                uncheckedTrackColor = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))
                            )
                        )
                    }

                    HorizontalDivider(color = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)), modifier = Modifier.padding(horizontal = 16.dp))

                    // Adult Blocker
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = blockAdultContent) {
                                onShowAdultListDownload { }
                            }
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Block Adult Sites", fontFamily = PoppinsFamily, fontSize = 15.sp, color = textPrimary)
                            Text(
                                text = if (blockAdultContent) "Block known adult websites (Tap to update list)" else "Block known adult websites",
                                fontFamily = InterFamily,
                                fontSize = 12.sp,
                                color = textTertiary
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Switch(
                            checked = blockAdultContent,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    if (activityContext != null && !Utils.isAccessibilityPermissionGranted(activityContext)) {
                                        Toast.makeText(
                                            activityContext,
                                            "Accessibility permission is required.",
                                            Toast.LENGTH_SHORT).show()
                                    } else {
                                        onShowAdultListDownload { success ->
                                            if (success) {
                                                sharedPrefs.edit {putBoolean(AppUsageAccessibilityService.PREF_BLOCK_ADULT_SITES_ENABLED, true)}
                                                blockAdultContent = true
                                                notifyServiceConfigChanged()
                                            } else {
                                                sharedPrefs.edit {putBoolean(AppUsageAccessibilityService.PREF_BLOCK_ADULT_SITES_ENABLED, false)}
                                                blockAdultContent = false
                                            }
                                        }
                                    }
                                } else {
                                    if (settingsLockMgr.needsWeakeningCheck() && activityContext != null) {
                                        settingsLockMgr.authorizeWeakening(activityContext, "Disable Adult Sites Blocker", object : SettingsLockManager.AuthCallback {
                                            override fun onSuccess() {
                                                sharedPrefs.edit {putBoolean(AppUsageAccessibilityService.PREF_BLOCK_ADULT_SITES_ENABLED, false)}
                                                blockAdultContent = false
                                                notifyServiceConfigChanged()
                                            }
                                            override fun onFailure(reason: String?) {}
                                        })
                                    } else {
                                        sharedPrefs.edit {putBoolean(AppUsageAccessibilityService.PREF_BLOCK_ADULT_SITES_ENABLED, false)}
                                        blockAdultContent = false
                                        notifyServiceConfigChanged()
                                    }
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = brandPink,
                                uncheckedThumbColor = textTertiary,
                                uncheckedTrackColor = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))
                            )
                        )
                    }
 
                    HorizontalDivider(color = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)), modifier = Modifier.padding(horizontal = 16.dp))
 
                    // Settings Lock
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Settings Lock", fontFamily = PoppinsFamily, fontSize = 15.sp, color = textPrimary)
                            Text("Ask before blocking can be weakened", fontFamily = InterFamily, fontSize = 12.sp, color = textTertiary)
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Switch(
                            checked = settingsLockEnabled,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    val turnOn = {
                                        settingsLockMgr.isLockEnabled = true
                                        settingsLockEnabled = true
                                    }
                                    if (activityContext != null) {
                                        settingsLockMgr.prepareLockType(activityContext, settingsLockMgr.lockType, turnOn)
                                    } else {
                                        turnOn()
                                    }
                                } else {
                                    settingsLockEnabled = true // temporary revert until authed
                                    activityContext?.let { act ->
                                        settingsLockMgr.authorizeWeakening(act, "Disable Settings Lock", object : SettingsLockManager.AuthCallback {
                                            override fun onSuccess() {
                                                settingsLockMgr.isLockEnabled = false
                                                settingsLockEnabled = false
                                            }
                                            override fun onFailure(reason: String?) {}
                                        })
                                    }
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = brandPink,
                                uncheckedThumbColor = textTertiary,
                                uncheckedTrackColor = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))
                            )
                        )
                    }

                    AnimatedVisibility(
                        visible = settingsLockEnabled,
                        enter = expandVertically(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        ) + fadeIn(animationSpec = tween(200)),
                        exit = shrinkVertically(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium
                            )
                        ) + fadeOut(animationSpec = tween(150))
                    ) {
                        Box(modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
                            SettingsLockTypeSelectorSection(
                                sharedPrefs = sharedPrefs,
                                settingsLockMgr = settingsLockMgr,
                                activityContext = activityContext,
                                PoppinsFamily = PoppinsFamily,
                                InterFamily = InterFamily,
                                brandPink = brandPink,
                                textPrimary = textPrimary,
                                textTertiary = textTertiary,
                                onChanged = { notifyServiceConfigChanged() }
                            )
                        }
                    }
 
                    HorizontalDivider(color = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)), modifier = Modifier.padding(horizontal = 16.dp))
 
                    // Device Admin
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Uninstall Protection", fontFamily = PoppinsFamily, fontSize = 15.sp, color = textPrimary)
                            Text("Stop Mind Mint from being removed", fontFamily = InterFamily, fontSize = 12.sp, color = textTertiary)
                        }
                        Switch(
                            checked = deviceAdminActive,
                            onCheckedChange = { checked ->
                                val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                                val component = ComponentName(context, "com.gxdevs.mindmint.Receivers.MindMintDeviceAdminReceiver")
                                if (checked) {
                                    if (dpm?.isAdminActive(component) == false && activityContext != null) {
                                        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                                            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component)
                                            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Stops Mind Mint from being uninstalled until you turn this off in the app.")
                                        }
                                        activityContext.startActivity(intent)
                                    }
                                } else {
                                    deviceAdminActive = true // temp revert
                                    activityContext?.let { act ->
                                        settingsLockMgr.authorizeWeakening(act, "Disable Uninstall Protection", object : SettingsLockManager.AuthCallback {
                                            override fun onSuccess() {
                                                sharedPrefs.edit {putLong(
                                                    AppUsageAccessibilityService.PREF_ADMIN_GUARD_TRUSTED_TOKEN,
                                                    System.currentTimeMillis()
                                                )
                                                }
                                                Toast.makeText(act, "Disable it from security settings.", Toast.LENGTH_LONG).show()
                                                act.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                                            }
                                            override fun onFailure(reason: String?) {}
                                        })
                                    }
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = brandPink,
                                uncheckedThumbColor = textTertiary,
                                uncheckedTrackColor = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))
                            )
                        )
                    }
                }
            }


        }

        // Blocker Pause Dialog Picker
        if (showPauseDialog) {
            ComposeDialog(onDismissRequest = { showPauseDialog = false }) {
                var selectedHour by remember { mutableIntStateOf(0) }
                var selectedMinute by remember { mutableIntStateOf(30) }

                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = themeColor(R.attr.surface_card, Color.White)
                    ),
                    border = BorderStroke(1.dp, themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Pause Blocker Protection",
                            fontFamily = PoppinsFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 18.sp,
                            color = textPrimary,
                            modifier = Modifier.padding(bottom = 16.dp)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Hour selector
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Hours", fontFamily = InterFamily, fontSize = 12.sp, color = textTertiary)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(themeColor(R.attr.brand_tint_bg, Color(0xFFFFF1F2)))
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "$selectedHour h",
                                        fontFamily = PoppinsFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp,
                                        color = brandPink
                                    )
                                }
                                Row {
                                    IconButton(onClick = { if (selectedHour > 0) selectedHour-- }) {
                                        Text("-", fontSize = 20.sp, color = textPrimary)
                                    }
                                    IconButton(onClick = { if (selectedHour < 23) selectedHour++ }) {
                                        Text("+", fontSize = 20.sp, color = textPrimary)
                                    }
                                }
                            }

                            // Minute selector
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Minutes", fontFamily = InterFamily, fontSize = 12.sp, color = textTertiary)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(themeColor(R.attr.brand_tint_bg, Color(0xFFFFF1F2)))
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "$selectedMinute m",
                                        fontFamily = PoppinsFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp,
                                        color = brandPink
                                    )
                                }
                                Row {
                                    IconButton(onClick = { if (selectedMinute >= 5) selectedMinute -= 5 }) {
                                        Text("-", fontSize = 20.sp, color = textPrimary)
                                    }
                                    IconButton(onClick = { if (selectedMinute <= 50) selectedMinute += 5 }) {
                                        Text("+", fontSize = 20.sp, color = textPrimary)
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = { showPauseDialog = false }
                            ) {
                                Text("Cancel", color = textTertiary)
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Button(
                                onClick = {
                                    val pauseDuration = (selectedHour * 3600L + selectedMinute * 60L) * 1000L
                                    // E4: Prevent zero-duration from silently calling resume
                                    if (pauseDuration > 0) {
                                        setServicePauseState(true, pauseDuration)
                                        if (isServicePaused) {
                                            Toast.makeText(activityContext, "Blocker paused for ${selectedHour}h ${selectedMinute}m", Toast.LENGTH_SHORT).show()
                                        }
                                        showPauseDialog = false
                                    } else {
                                        Toast.makeText(activityContext, "Please select a pause duration greater than 0 minutes.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = brandPink),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Pause Blocker", color = Color.White)
                            }
                        }
                    }
                }
            }
        }

        // Strict Level 4 Nuclear Warning Dialog
        if (showNuclearWarningDialog) {
            var warnSecondsLeft by remember { mutableIntStateOf(5) }
            LaunchedEffect(Unit) {
                while (warnSecondsLeft > 0) {
                    delay(1000L.milliseconds)
                    warnSecondsLeft--
                }
            }

            ComposeDialog(onDismissRequest = {
                blockerIntensity = sharedPrefs.getInt(ChallengeLockManager.PREF_BLOCKER_INTENSITY, 0)
                showNuclearWarningDialog = false
            }) {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = themeColor(R.attr.surface_card, Color.White)
                    ),
                    border = BorderStroke(1.dp, themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp)
                    ) {
                        Text(
                            text = "⚠️ Enable Permanent Block?",
                            fontFamily = PoppinsFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 18.sp,
                            color = textPrimary,
                            modifier = Modifier.padding(bottom = 12.dp)
                        )

                        Text(
                            text = "Are you sure? Once Permanent lock level is active, you CANNOT bypass any locks, pauses, or change control settings. To leave Permanent mode you have to ask for it and then wait 24 hours.",
                            fontFamily = InterFamily,
                            fontSize = 14.sp,
                            color = themeColor(R.attr.text_secondary, Color(0xFF64748B)),
                            modifier = Modifier.padding(bottom = 24.dp),
                            lineHeight = 20.sp
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    blockerIntensity = sharedPrefs.getInt(ChallengeLockManager.PREF_BLOCKER_INTENSITY, 0)
                                    showNuclearWarningDialog = false
                                },
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                Text("Cancel", color = textTertiary)
                            }

                            Button(
                                onClick = {
                                    saveIntensity(4)
                                    showNuclearWarningDialog = false
                                },
                                enabled = warnSecondsLeft <= 0,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = brandPink,
                                    disabledContainerColor = brandPink.copy(alpha = 0.5f)
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = if (warnSecondsLeft > 0) "Understand (${warnSecondsLeft}s)" else "Understand",
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private class BlockerLevel(val value: Int, val name: String, val description: String)

/** From mildest to strictest, which is not the order of the saved numbers. */
private val blockerLevels = listOf(
    BlockerLevel(ProtectionRules.INTENSITY_NONE, "Off", "Nothing is blocked."),
    BlockerLevel(ProtectionRules.INTENSITY_REMINDER, "Reminder", "Pop-ups nudge you while you scroll. Apps still open."),
    BlockerLevel(ProtectionRules.INTENSITY_FRICTION, "Friction", "Solve a challenge each time you open an app."),
    BlockerLevel(ProtectionRules.INTENSITY_TEMP_LOCK, "Temp lock", "Apps lock for 24 hours once you hit your daily limit."),
    BlockerLevel(ProtectionRules.INTENSITY_PERMANENT, "Permanent", "Apps never open. Leaving this level takes 24 hours.")
)

@Composable
private fun BlockerLevelPicker(
    selected: Int,
    onSelect: (Int) -> Unit,
    PoppinsFamily: FontFamily,
    InterFamily: FontFamily,
    textPrimary: Color,
    textSecondary: Color,
    brandPink: Color
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        blockerLevels.forEach { level ->
            val isSelected = level.value == selected
            val shape = RoundedCornerShape(16.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (isSelected) brandPink.copy(alpha = 0.12f) else Color.Transparent)
                    .border(
                        1.dp,
                        if (isSelected) brandPink else themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)),
                        shape
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(level.value) }
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = level.name,
                        fontFamily = PoppinsFamily,
                        fontSize = 14.sp,
                        color = if (isSelected) brandPink else textPrimary
                    )
                    Text(
                        text = level.description,
                        fontFamily = InterFamily,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = textSecondary
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                RadioButton(
                    selected = isSelected,
                    onClick = null,
                    colors = RadioButtonDefaults.colors(selectedColor = brandPink, unselectedColor = textSecondary)
                )
            }
        }
    }
}

@Composable
fun ChallengeSelectorSection(
    sharedPrefs: SharedPreferences,
    settingsLockMgr: SettingsLockManager,
    activityContext: FragmentActivity?,
    PoppinsFamily: FontFamily,
    brandPink: Color,
    textPrimary: Color,
    textTertiary: Color,
    onChanged: () -> Unit
) {
    var selectedChallenge by remember {
        mutableStateOf(sharedPrefs.getString(ChallengeLockManager.PREF_BLOCKER_CHALLENGE_TYPE, "math") ?: "math")
    }

    Text(
        text = "Challenge Type",
        fontFamily = PoppinsFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        color = textPrimary,
        modifier = Modifier.padding(bottom = 10.dp)
    )

    val challenges = listOf("math", "shake", "scream", "breath")
    val labels = listOf("Math", "Shake", "Scream", "Breathe")
    val tabCount = challenges.size
    val selectedIndex = challenges.indexOf(selectedChallenge).coerceAtLeast(0)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)))
            .padding(2.dp)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val indicatorWidth = maxWidth / tabCount
            val animatedOffset by animateDpAsState(
                targetValue = indicatorWidth * selectedIndex,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "challengeOffset"
            )

            Box(
                modifier = Modifier
                    .width(indicatorWidth)
                    .fillMaxHeight()
                    .offset(x = animatedOffset)
                    .clip(RoundedCornerShape(18.dp))
                    .background(brandPink)
            )
        }

        Row(modifier = Modifier.fillMaxSize()) {
            challenges.forEachIndexed { i, key ->
                val isSelected = selectedChallenge == key
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (selectedChallenge != key) {
                                if (settingsLockMgr.needsWeakeningCheck() && activityContext != null) {
                                    settingsLockMgr.authorizeWeakening(activityContext, "Change Challenge Type", object : SettingsLockManager.AuthCallback {
                                        override fun onSuccess() {
                                            sharedPrefs.edit { putString(ChallengeLockManager.PREF_BLOCKER_CHALLENGE_TYPE, key) }
                                            selectedChallenge = key
                                            onChanged()
                                        }
                                        override fun onFailure(reason: String?) {}
                                    })
                                } else {
                                    sharedPrefs.edit { putString(ChallengeLockManager.PREF_BLOCKER_CHALLENGE_TYPE, key) }
                                    selectedChallenge = key
                                    onChanged()
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = labels[i],
                        fontFamily = PoppinsFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) Color.White else textTertiary
                    )
                }
            }
        }
    }
}

@Composable
fun ReminderIntervalSliders(
    sharedPrefs: SharedPreferences,
    settingsLockMgr: SettingsLockManager,
    activityContext: FragmentActivity?,
    PoppinsFamily: FontFamily,
    InterFamily: FontFamily,
    brandPink: Color,
    textPrimary: Color,
    textTertiary: Color,
    onChanged: () -> Unit
) {
    var intervalMinutes by remember {
        mutableIntStateOf(sharedPrefs.getInt(AppUsageAccessibilityService.PREF_REMIND_DOOM_SCROLLING_MINUTES, 5))
    }
    var popupSeconds by remember {
        mutableIntStateOf(sharedPrefs.getInt(AppUsageAccessibilityService.PREF_BLOCKING_POPUP_DURATION_SEC, 5))
    }
    var requireFriction by remember {
        mutableStateOf(sharedPrefs.getBoolean("pref_reminder_friction_enabled", false))
    }

    // 1. Reminder Interval
    CustomLabelSlider(
        title = "Reminder Interval",
        subtitle = "Popup warning interval frequency",
        value = intervalMinutes,
        valueRange = 1f..60f,
        unit = "m",
        brandPink = brandPink,
        textPrimary = textPrimary,
        textTertiary = textTertiary,
        PoppinsFamily = PoppinsFamily,
        InterFamily = InterFamily,
        onValueChange = { intervalMinutes = it },
        onFinished = {
            val saved = sharedPrefs.getInt(AppUsageAccessibilityService.PREF_REMIND_DOOM_SCROLLING_MINUTES, 5)
            val chosen = intervalMinutes
            guardWeakening(activityContext, settingsLockMgr, chosen > saved, "Show Reminders Less Often", { intervalMinutes = saved }) {
                sharedPrefs.edit { putInt(AppUsageAccessibilityService.PREF_REMIND_DOOM_SCROLLING_MINUTES, chosen) }
                onChanged()
            }
        }
    )

    Spacer(modifier = Modifier.height(16.dp))
    HorizontalDivider(color = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)))
    Spacer(modifier = Modifier.height(16.dp))

    // 2. Warning Popup Duration
    CustomLabelSlider(
        title = "Popup Warning Duration",
        subtitle = "Display length before auto-dismiss",
        value = popupSeconds,
        valueRange = 3f..15f,
        unit = "s",
        brandPink = brandPink,
        textPrimary = textPrimary,
        textTertiary = textTertiary,
        PoppinsFamily = PoppinsFamily,
        InterFamily = InterFamily,
        onValueChange = { popupSeconds = it },
        onFinished = {
            val chosen = popupSeconds
            val saved = sharedPrefs.getInt(AppUsageAccessibilityService.PREF_BLOCKING_POPUP_DURATION_SEC, chosen)
            guardWeakening(activityContext, settingsLockMgr, chosen < saved, "Shorten Warning Popup", { popupSeconds = saved }) {
                sharedPrefs.edit { putInt(AppUsageAccessibilityService.PREF_BLOCKING_POPUP_DURATION_SEC, chosen) }
                onChanged()
            }
        }
    )

    Spacer(modifier = Modifier.height(16.dp))
    HorizontalDivider(color = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)))
    Spacer(modifier = Modifier.height(12.dp))

    // 3. Friction switch for Reminder
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Require Friction on Open", fontFamily = PoppinsFamily, fontSize = 14.sp, color = textPrimary)
            Text("Force challenge when opening app", fontFamily = InterFamily, fontSize = 11.sp, color = textTertiary)
        }
        Switch(
            checked = requireFriction,
            onCheckedChange = { checked ->
                guardWeakening(activityContext, settingsLockMgr, !checked, "Turn Off Friction") {
                    sharedPrefs.edit { putBoolean("pref_reminder_friction_enabled", checked) }
                    requireFriction = checked
                    onChanged()
                }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = brandPink,
                uncheckedThumbColor = textTertiary,
                uncheckedTrackColor = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))
            )
        )
    }

    if (requireFriction) {
        Spacer(modifier = Modifier.height(16.dp))
        ChallengeSelectorSection(
            sharedPrefs = sharedPrefs,
            settingsLockMgr = settingsLockMgr,
            activityContext = activityContext,
            PoppinsFamily = PoppinsFamily,
            brandPink = brandPink,
            textPrimary = textPrimary,
            textTertiary = textTertiary,
            onChanged = onChanged
        )
    }
}

@Composable
fun TempLockSliders(
    sharedPrefs: SharedPreferences,
    settingsLockMgr: SettingsLockManager,
    activityContext: FragmentActivity?,
    PoppinsFamily: FontFamily,
    InterFamily: FontFamily,
    brandPink: Color,
    textPrimary: Color,
    textTertiary: Color,
    onChanged: () -> Unit
) {
    var limitType by remember {
        mutableStateOf(sharedPrefs.getString("pref_temp_lock_limit_type", "both") ?: "both")
    }
    var scrollLimit by remember {
        mutableIntStateOf(sharedPrefs.getLong("pref_daily_scroll_limit", 100).toInt())
    }
    var timeLimitMinutes by remember {
        mutableIntStateOf((sharedPrefs.getFloat(AppUsageAccessibilityService.PREF_BLOCK_AFTER_WASTED_TIME_HOURS, 1f) * 60).toInt())
    }
    var requireReminders by remember {
        mutableStateOf(sharedPrefs.getBoolean("pref_temp_lock_reminders_enabled", false))
    }
    var requireFriction by remember {
        mutableStateOf(sharedPrefs.getBoolean("pref_temp_lock_friction_enabled", false))
    }

    Text(
        text = "Temp Lock Trigger Type",
        fontFamily = PoppinsFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        color = textPrimary,
        modifier = Modifier.padding(bottom = 10.dp)
    )

    val options = listOf("scroll", "time", "both")
    val labels = listOf("Scroll Limit", "Time Limit", "Both Limits")
    val tabCount = options.size
    val selectedIndex = options.indexOf(limitType).coerceAtLeast(0)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)))
            .padding(2.dp)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val indicatorWidth = maxWidth / tabCount
            val animatedOffset by animateDpAsState(
                targetValue = indicatorWidth * selectedIndex,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "tempLockOffset"
            )

            Box(
                modifier = Modifier
                    .width(indicatorWidth)
                    .fillMaxHeight()
                    .offset(x = animatedOffset)
                    .clip(RoundedCornerShape(18.dp))
                    .background(brandPink)
            )
        }

        Row(modifier = Modifier.fillMaxSize()) {
            options.forEachIndexed { i, key ->
                val isSelected = limitType == key
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (limitType != key) {
                                if (settingsLockMgr.needsWeakeningCheck() && activityContext != null) {
                                    settingsLockMgr.authorizeWeakening(activityContext, "Change Temp Lock Trigger Type", object : SettingsLockManager.AuthCallback {
                                        override fun onSuccess() {
                                            sharedPrefs.edit {
                                                putString("pref_temp_lock_limit_type", key)
                                                // Auto-enable scroll counting when scroll limit is active
                                                if (key == "scroll" || key == "both") {
                                                    putBoolean("pref_scroll_counter_enabled", true)
                                                }
                                            }
                                            limitType = key
                                            onChanged()
                                        }
                                        override fun onFailure(reason: String?) {}
                                    })
                                } else {
                                    sharedPrefs.edit {
                                        putString("pref_temp_lock_limit_type", key)
                                        // Auto-enable scroll counting when scroll limit is active
                                        if (key == "scroll" || key == "both") {
                                            putBoolean("pref_scroll_counter_enabled", true)
                                        }
                                    }
                                    limitType = key
                                    onChanged()
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = labels[i],
                        fontFamily = PoppinsFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) Color.White else textTertiary
                    )
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(16.dp))

    // 1. Daily Scrolls Limit
    if (limitType == "scroll" || limitType == "both") {
        CustomLabelSlider(
            title = "Daily Scroll Limit",
            subtitle = "Max scroll limit before strict lockout (Applied per app individually)",
            value = scrollLimit,
            valueRange = 10f..500f,
            unit = " scrolls",
            brandPink = brandPink,
            textPrimary = textPrimary,
            textTertiary = textTertiary,
            PoppinsFamily = PoppinsFamily,
            InterFamily = InterFamily,
            onValueChange = { scrollLimit = it },
            onFinished = {
                val chosen = scrollLimit
                val saved = sharedPrefs.getLong("pref_daily_scroll_limit", chosen.toLong())
                guardWeakening(activityContext, settingsLockMgr, chosen > saved, "Raise Scroll Limit", { scrollLimit = saved.toInt() }) {
                    sharedPrefs.edit { putLong("pref_daily_scroll_limit", chosen.toLong()) }
                    onChanged()
                }
            }
        )
        Spacer(modifier = Modifier.height(16.dp))
    }

    // 2. Daily Time Limit
    if (limitType == "time" || limitType == "both") {
        if (limitType == "both") {
            HorizontalDivider(color = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)))
            Spacer(modifier = Modifier.height(16.dp))
        }
        CustomLabelSlider(
            title = "Daily Time Limit",
            subtitle = "Time usage allowed per day (Combined across all blocked apps)",
            value = timeLimitMinutes,
            valueRange = 1f..240f,
            unit = "m",
            brandPink = brandPink,
            textPrimary = textPrimary,
            textTertiary = textTertiary,
            PoppinsFamily = PoppinsFamily,
            InterFamily = InterFamily,
            onValueChange = { timeLimitMinutes = it },
            onFinished = {
                val chosen = timeLimitMinutes
                val saved = Math.round(
                    sharedPrefs.getFloat(AppUsageAccessibilityService.PREF_BLOCK_AFTER_WASTED_TIME_HOURS, chosen / 60f) * 60
                )
                guardWeakening(activityContext, settingsLockMgr, chosen > saved, "Raise Time Limit", { timeLimitMinutes = saved }) {
                    sharedPrefs.edit { putFloat(AppUsageAccessibilityService.PREF_BLOCK_AFTER_WASTED_TIME_HOURS, chosen / 60f) }
                    onChanged()
                }
            }
        )
        Spacer(modifier = Modifier.height(16.dp))
    }

    HorizontalDivider(color = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)))
    Spacer(modifier = Modifier.height(12.dp))

    // 3. Reminders switch for Temp Lock
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Show Reminder Popups", fontFamily = PoppinsFamily, fontSize = 14.sp, color = textPrimary)
            Text("Popup warning alerts show periodically under limit", fontFamily = InterFamily, fontSize = 11.sp, color = textTertiary)
        }
        Switch(
            checked = requireReminders,
            onCheckedChange = { checked ->
                guardWeakening(activityContext, settingsLockMgr, !checked, "Turn Off Reminder Popups") {
                    sharedPrefs.edit { putBoolean("pref_temp_lock_reminders_enabled", checked) }
                    requireReminders = checked
                    onChanged()
                }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = brandPink,
                uncheckedThumbColor = textTertiary,
                uncheckedTrackColor = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))
            )
        )
    }

    if (requireReminders) {
        Spacer(modifier = Modifier.height(16.dp))
        ReminderIntervalSliders(
            sharedPrefs = sharedPrefs,
            settingsLockMgr = settingsLockMgr,
            activityContext = activityContext,
            PoppinsFamily = PoppinsFamily,
            InterFamily = InterFamily,
            brandPink = brandPink,
            textPrimary = textPrimary,
            textTertiary = textTertiary,
            onChanged = onChanged
        )
    }

    Spacer(modifier = Modifier.height(16.dp))
    HorizontalDivider(color = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)))
    Spacer(modifier = Modifier.height(12.dp))

    // 4. Hybrid Friction Switch Row
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Require Friction on Open", fontFamily = PoppinsFamily, fontSize = 14.sp, color = textPrimary)
            Text("Force challenge when opening under limit", fontFamily = InterFamily, fontSize = 11.sp, color = textTertiary)
        }
        Switch(
            checked = requireFriction,
            onCheckedChange = { checked ->
                guardWeakening(activityContext, settingsLockMgr, !checked, "Turn Off Friction") {
                    sharedPrefs.edit { putBoolean("pref_temp_lock_friction_enabled", checked) }
                    requireFriction = checked
                    onChanged()
                }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = brandPink,
                uncheckedThumbColor = textTertiary,
                uncheckedTrackColor = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))
            )
        )
    }

    if (requireFriction) {
        Spacer(modifier = Modifier.height(16.dp))
        ChallengeSelectorSection(
            sharedPrefs = sharedPrefs,
            settingsLockMgr = settingsLockMgr,
            activityContext = activityContext,
            PoppinsFamily = PoppinsFamily,
            brandPink = brandPink,
            textPrimary = textPrimary,
            textTertiary = textTertiary,
            onChanged = onChanged
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomLabelSlider(
    title: String,
    subtitle: String,
    value: Int,
    valueRange: ClosedFloatingPointRange<Float>,
    unit: String,
    brandPink: Color,
    textPrimary: Color,
    textTertiary: Color,
    PoppinsFamily: FontFamily,
    InterFamily: FontFamily,
    onValueChange: (Int) -> Unit,
    onFinished: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontFamily = PoppinsFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = textPrimary
                )
                Text(
                    text = subtitle,
                    fontFamily = InterFamily,
                    fontSize = 11.sp,
                    color = textTertiary
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(themeColor(R.attr.brand_tint_bg, Color(0xFFFFF1F2)))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "$value$unit",
                    fontFamily = PoppinsFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = brandPink
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        val interactionSource = remember { MutableInteractionSource() }
        val isPressed by interactionSource.collectIsPressedAsState()
        val isDragged by interactionSource.collectIsDraggedAsState()
        val isSliderActive = isPressed || isDragged

        val thumbHeight by animateDpAsState(
            targetValue = if (isSliderActive) 30.dp else 24.dp,
            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy)
        )
        val trackHeight by animateDpAsState(
            targetValue = if (isSliderActive) 18.dp else 16.dp,
            animationSpec = tween(200)
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${valueRange.start.toInt()}",
                fontFamily = PoppinsFamily,
                fontSize = 11.sp,
                color = textTertiary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Slider(
                value = value.toFloat(),
                onValueChange = { onValueChange(it.toInt()) },
                onValueChangeFinished = onFinished,
                valueRange = valueRange,
                interactionSource = interactionSource,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                colors = SliderDefaults.colors(
                    thumbColor = brandPink,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent
                ),
                track = { state ->
                    val fraction = state.coercedValueAsFraction
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(trackHeight)
                            .clip(RoundedCornerShape(trackHeight / 2))
                            .background(themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fraction = fraction)
                                .clip(RoundedCornerShape(trackHeight / 2))
                                .background(brandPink)
                        )
                        if (fraction < 0.95f) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 8.dp)
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(brandPink)
                            )
                        }
                    }
                },
                thumb = {
                    Box(
                        modifier = Modifier
                            .size(width = 4.dp, height = thumbHeight)
                            .clip(RoundedCornerShape(2.dp))
                            .background(brandPink)
                    )
                }
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "${valueRange.endInclusive.toInt()}",
                fontFamily = PoppinsFamily,
                fontSize = 11.sp,
                color = textTertiary
            )
        }
    }
}

@Composable
fun BlockedAppRowItem(
    app: BlockedAppEntity,
    blockedAppDao: BlockedAppDao?,
    notifyService: () -> Unit,
    PoppinsFamily: FontFamily,
    InterFamily: FontFamily,
    textPrimary: Color,
    textTertiary: Color,
    brandPink: Color,
    hasDivider: Boolean
) {
    val context = LocalContext.current
    val sharedPrefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    val scope = rememberCoroutineScope()
    var isRestricted by remember { mutableStateOf(app.isRestricted) }
    var scopeSetting by remember { mutableStateOf(app.scope ?: "full") }
    var useModSetting by remember { mutableStateOf(app.useMod) }

    fun syncModPackagesLocal(parentApp: BlockedAppEntity) {
        scope.launch(Dispatchers.IO) {
            blockedAppDao?.let { dao ->
                val allApps = dao.getAllSync()
                for (a in allApps) {
                    if (isModPackage(a.packageName)) {
                        var match = false
                        if (parentApp.packageName == "com.google.android.youtube" && a.packageName.contains("youtube")) {
                            match = true
                        } else if (parentApp.packageName == "com.instagram.android" && (a.packageName.contains("insta") || a.packageName.contains("honista"))) {
                            match = true
                        } else if (parentApp.packageName == "com.facebook.katana" && a.packageName == "com.facebook.lite") {
                            match = true
                        } else if (parentApp.packageName == "com.ss.android.ugc.trill" &&
                            (a.packageName == "com.zhiliaoapp.musically" ||
                             a.packageName == "com.ss.android.ugc.aweme" ||
                             a.packageName == "com.ss.android.ugc.aweme.lite")) {
                            match = true
                        } else if (parentApp.packageName == "com.reddit.frontpage" &&
                            (a.packageName == "com.andrewshu.android.reddit" ||
                             a.packageName == "ml.docilealligator.infinityforreddit" ||
                             a.packageName == "free.reddit.news" ||
                             a.packageName == "com.laurencedawson.reddit_sync" ||
                             a.packageName == "com.reddit.frontpage.lite")) {
                            match = true
                        } else if (parentApp.packageName == "com.twitter.android" && a.packageName == "com.twitter.android.lite") {
                            match = true
                        }
                        if (match) {
                            a.isRestricted = parentApp.isRestricted && parentApp.useMod
                            a.scope = parentApp.scope
                            a.useMod = parentApp.useMod
                            dao.update(a)
                        }
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        if (hasDivider) {
            HorizontalDivider(
                color = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)),
                thickness = 1.dp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // App Icon with glass colored backgrounds
            AppIconImage(packageName = app.packageName)

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.appName,
                    fontFamily = PoppinsFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = textPrimary
                )
            }

            Switch(
                checked = isRestricted,
                onCheckedChange = { checked ->
                    if (checked) {
                        isRestricted = true
                        app.isRestricted = true
                        sharedPrefs.edit {
                            when (app.packageName) {
                                "com.google.android.youtube", "com.rvx.android.youtube", "com.revance.android.youtube", "app.morphe.android.youtube" -> {
                                    putBoolean("ytSwitchState", true)
                                }
                                "com.instagram.android", "com.instagram.lite", "com.myinsta.android", "com.instafel.android", "com.instander.android", "com.instagold.android", "com.instapro2.android", "com.instaflow.android", "cc.honista.app", "com.instaprime.android" -> {
                                    putBoolean("instaSwitchState", true)
                                }
                                "com.snapchat.android" -> {
                                    putBoolean("snapSwitchState", true)
                                }
                                "com.facebook.katana" -> { putBoolean("facebookSwitchState", true) }
                                "com.linkedin.android" -> { putBoolean("linkedinSwitchState", true) }
                                "com.reddit.frontpage" -> { putBoolean("redditSwitchState", true) }
                                "com.ss.android.ugc.trill" -> { putBoolean("tiktokSwitchState", true) }
                                "com.twitter.android" -> { putBoolean("twitterSwitchState", true) }
                            }
                        }
                        scope.launch(Dispatchers.IO) {
                            blockedAppDao?.update(app)
                            syncModPackagesLocal(app)
                            withContext(Dispatchers.Main) {
                                notifyService()
                            }
                        }
                    } else {
                        val settingsLockMgr = SettingsLockManager(context)
                        val activityContext = context.findFragmentActivity()
                        if (settingsLockMgr.needsWeakeningCheck() && activityContext != null) {
                            settingsLockMgr.authorizeWeakening(activityContext, "Remove App Restriction", object : SettingsLockManager.AuthCallback {
                                override fun onSuccess() {
                                    isRestricted = false
                                    app.isRestricted = false
                                    sharedPrefs.edit {
                                        when (app.packageName) {
                                            "com.google.android.youtube", "com.rvx.android.youtube", "com.revance.android.youtube", "app.morphe.android.youtube" -> {
                                                putBoolean("ytSwitchState", false)
                                            }
                                            "com.instagram.android", "com.instagram.lite", "com.myinsta.android", "com.instafel.android", "com.instander.android", "com.instagold.android", "com.instapro2.android", "com.instaflow.android", "cc.honista.app", "com.instaprime.android" -> {
                                                putBoolean("instaSwitchState", false)
                                            }
                                            "com.snapchat.android" -> {
                                                putBoolean("snapSwitchState", false)
                                            }
                                            "com.facebook.katana" -> { putBoolean("facebookSwitchState", false) }
                                            "com.linkedin.android" -> { putBoolean("linkedinSwitchState", false) }
                                            "com.reddit.frontpage" -> { putBoolean("redditSwitchState", false) }
                                            "com.ss.android.ugc.trill" -> { putBoolean("tiktokSwitchState", false) }
                                            "com.twitter.android" -> { putBoolean("twitterSwitchState", false) }
                                        }
                                    }
                                    scope.launch(Dispatchers.IO) {
                                        blockedAppDao?.update(app)
                                        syncModPackagesLocal(app)
                                        withContext(Dispatchers.Main) {
                                            notifyService()
                                        }
                                    }
                                }
                                override fun onFailure(reason: String?) {}
                            })
                        } else {
                            isRestricted = false
                            app.isRestricted = false
                            sharedPrefs.edit {
                                when (app.packageName) {
                                    "com.google.android.youtube", "com.rvx.android.youtube", "com.revance.android.youtube", "app.morphe.android.youtube" -> {
                                        putBoolean("ytSwitchState", false)
                                    }
                                    "com.instagram.android", "com.instagram.lite", "com.myinsta.android", "com.instafel.android", "com.instander.android", "com.instagold.android", "com.instapro2.android", "com.instaflow.android", "cc.honista.app", "com.instaprime.android" -> {
                                        putBoolean("instaSwitchState", false)
                                    }
                                    "com.snapchat.android" -> {
                                        putBoolean("snapSwitchState", false)
                                    }
                                    "com.facebook.katana" -> { putBoolean("facebookSwitchState", false) }
                                    "com.linkedin.android" -> { putBoolean("linkedinSwitchState", false) }
                                    "com.reddit.frontpage" -> { putBoolean("redditSwitchState", false) }
                                    "com.ss.android.ugc.trill" -> { putBoolean("tiktokSwitchState", false) }
                                    "com.twitter.android" -> { putBoolean("twitterSwitchState", false) }
                                }
                            }
                            scope.launch(Dispatchers.IO) {
                                blockedAppDao?.update(app)
                                syncModPackagesLocal(app)
                                withContext(Dispatchers.Main) {
                                    notifyService()
                                }
                            }
                        }
                    }
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = brandPink,
                    uncheckedThumbColor = textTertiary,
                    uncheckedTrackColor = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))
                )
            )
        }

        // App config expansion
        val hasViewId = app.sectionViewId != null && !app.sectionViewId.trim().isEmpty()
        AnimatedVisibility(
            visible = isRestricted && hasViewId,
            enter = expandVertically(animationSpec = tween(300)) + fadeIn(),
            exit = shrinkVertically(animationSpec = tween(200)) + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 76.dp, end = 16.dp, bottom = 14.dp)
            ) {
                // Scope Row Toggle: Section vs Full
                Text(
                    text = "Blocking Scope",
                    fontFamily = PoppinsFamily,
                    fontSize = 12.sp,
                    color = textTertiary,
                    modifier = Modifier.padding(bottom = 6.dp)
                )

                val options = listOf("section", "full")
                val selectedIndex = options.indexOf(scopeSetting).coerceAtLeast(0)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)))
                        .padding(2.dp)
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val indicatorWidth = maxWidth / 2
                        val animatedOffset by animateDpAsState(
                            targetValue = indicatorWidth * selectedIndex,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "appScopeOffset"
                        )

                        Box(
                            modifier = Modifier
                                .width(indicatorWidth)
                                .fillMaxHeight()
                                .offset(x = animatedOffset)
                                .clip(RoundedCornerShape(14.dp))
                                .background(brandPink)
                        )
                    }

                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    if (scopeSetting != "section") {
                                        val settingsLockMgr = SettingsLockManager(context)
                                        val activityContext = context.findFragmentActivity()
                                        if (settingsLockMgr.needsWeakeningCheck() && activityContext != null) {
                                            settingsLockMgr.authorizeWeakening(activityContext, "Change Blocking Scope", object : SettingsLockManager.AuthCallback {
                                                override fun onSuccess() {
                                                    scopeSetting = "section"
                                                    app.scope = "section"
                                                    scope.launch(Dispatchers.IO) {
                                                        blockedAppDao?.update(app)
                                                        syncModPackagesLocal(app)
                                                        withContext(Dispatchers.Main) {
                                                            notifyService()
                                                        }
                                                    }
                                                }
                                                override fun onFailure(reason: String?) {}
                                            })
                                        } else {
                                            scopeSetting = "section"
                                            app.scope = "section"
                                            scope.launch(Dispatchers.IO) {
                                                blockedAppDao?.update(app)
                                                syncModPackagesLocal(app)
                                                withContext(Dispatchers.Main) {
                                                    notifyService()
                                                }
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Doom-scrolling",
                                fontFamily = PoppinsFamily,
                                fontSize = 10.sp,
                                color = if (scopeSetting == "section") Color.White else textTertiary
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    if (scopeSetting == "section") {
                                        scopeSetting = "full"
                                        app.scope = "full"
                                        scope.launch(Dispatchers.IO) {
                                            blockedAppDao?.update(app)
                                            syncModPackagesLocal(app)
                                            withContext(Dispatchers.Main) {
                                                notifyService()
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Full App",
                                fontFamily = PoppinsFamily,
                                fontSize = 10.sp,
                                color = if (scopeSetting != "section") Color.White else textTertiary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Mod Checkbox option
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = useModSetting,
                        onCheckedChange = { checked ->
                            if (checked) {
                                useModSetting = true
                                app.useMod = true
                                scope.launch(Dispatchers.IO) {
                                    blockedAppDao?.update(app)
                                    syncModPackagesLocal(app)
                                    withContext(Dispatchers.Main) {
                                        notifyService()
                                    }
                                }
                            } else {
                                val settingsLockMgr = SettingsLockManager(context)
                                val activityContext = context.findFragmentActivity()
                                if (settingsLockMgr.needsWeakeningCheck() && activityContext != null) {
                                    settingsLockMgr.authorizeWeakening(activityContext, "Change Mod Client Blocking", object : SettingsLockManager.AuthCallback {
                                        override fun onSuccess() {
                                            useModSetting = false
                                            app.useMod = false
                                            scope.launch(Dispatchers.IO) {
                                                blockedAppDao?.update(app)
                                                syncModPackagesLocal(app)
                                                withContext(Dispatchers.Main) {
                                                    notifyService()
                                                }
                                            }
                                        }
                                        override fun onFailure(reason: String?) {}
                                    })
                                } else {
                                    useModSetting = false
                                    app.useMod = false
                                    scope.launch(Dispatchers.IO) {
                                        blockedAppDao?.update(app)
                                        syncModPackagesLocal(app)
                                        withContext(Dispatchers.Main) {
                                            notifyService()
                                        }
                                    }
                                }
                            }
                        },
                        colors = CheckboxDefaults.colors(checkedColor = brandPink)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Block Mod Client as well",
                            fontFamily = PoppinsFamily,
                            fontSize = 12.sp,
                            color = textPrimary
                        )
                        Text(
                            text = "Locks unofficial mod clones (ReVanced, Honista etc.)",
                            fontFamily = InterFamily,
                            fontSize = 10.sp,
                            color = textTertiary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AppIconImage(packageName: String) {
    val context = LocalContext.current
    var drawableIcon by remember { mutableStateOf<Drawable?>(null) }

    LaunchedEffect(packageName) {
        withContext(Dispatchers.IO) {
            try {
                val icon = context.packageManager.getApplicationIcon(packageName)
                withContext(Dispatchers.Main) {
                    drawableIcon = icon
                }
            } catch (_: Exception) {}
        }
    }

    if (drawableIcon != null) {
        val imageBitmap = remember(drawableIcon) {
            val bitmap = createBitmap(
                drawableIcon!!.intrinsicWidth.coerceAtLeast(1),
                drawableIcon!!.intrinsicHeight.coerceAtLeast(1)
            )
            val canvas = Canvas(bitmap)
            drawableIcon!!.setBounds(0, 0, canvas.width, canvas.height)
            drawableIcon!!.draw(canvas)
            bitmap.asImageBitmap()
        }
        Image(
            bitmap = imageBitmap,
            contentDescription = "App Icon",
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
        )
    } else {
        // Fallbacks
        val iconRes = when {
            packageName.contains("youtube")   -> R.drawable.youtube
            packageName.contains("insta")     -> R.drawable.instagram  // covers instagram.lite too
            packageName.contains("snap")      -> R.drawable.snapchat
            packageName.contains("katana") || packageName.contains("facebook") -> R.drawable.facebook
            packageName.contains("linkedin")  -> R.drawable.linkedin
            packageName.contains("reddit") || packageName.contains("andrewshu") ||
                packageName.contains("infinityforreddit") || packageName.contains("reddit_sync") ||
                packageName == "free.reddit.news" -> R.drawable.reddit
            packageName.contains("trill") || packageName.contains("musically") ||
                packageName.contains("ugc.aweme") -> R.drawable.tiktok
            packageName.contains("twitter")  -> R.drawable.twitter
            else -> R.drawable.shield
        }

        val iconColor = when {
            packageName.contains("youtube")   -> Color(0xFFFF0000)
            packageName.contains("insta")     -> Color(0xFFE1306C)
            packageName.contains("snap")      -> Color(0xFFFFFC00)
            packageName.contains("katana") || packageName.contains("facebook") -> Color(0xFF1877F2)
            packageName.contains("linkedin")  -> Color(0xFF0A66C2)
            packageName.contains("reddit") || packageName.contains("andrewshu") ||
                packageName.contains("infinityforreddit") || packageName.contains("reddit_sync") ||
                packageName == "free.reddit.news" -> Color(0xFFFF4500)
            packageName.contains("trill") || packageName.contains("musically") ||
                packageName.contains("ugc.aweme") -> Color(0xFF010101)
            packageName.contains("twitter")  -> Color(0xFF1DA1F2)
            else -> themeColor(R.attr.text_secondary, Color(0xFF64748B))
        }

        val bgTint = when {
            packageName.contains("youtube")   -> Color(0xFFFF0000).copy(alpha = 0.2f)
            packageName.contains("insta")     -> Color(0xFFE1306C).copy(alpha = 0.2f)
            packageName.contains("snap")      -> Color(0xFFFFFC00).copy(alpha = 0.2f)
            packageName.contains("katana") || packageName.contains("facebook") -> Color(0xFF1877F2).copy(alpha = 0.15f)
            packageName.contains("linkedin")  -> Color(0xFF0A66C2).copy(alpha = 0.15f)
            packageName.contains("reddit") || packageName.contains("andrewshu") ||
                packageName.contains("infinityforreddit") || packageName.contains("reddit_sync") ||
                packageName == "free.reddit.news" -> Color(0xFFFF4500).copy(alpha = 0.15f)
            packageName.contains("trill") || packageName.contains("musically") ||
                packageName.contains("ugc.aweme") -> Color(0xFF69C9D0).copy(alpha = 0.2f)
            packageName.contains("twitter")  -> Color(0xFF1DA1F2).copy(alpha = 0.15f)
            else -> Color.White.copy(alpha = 0.1f)
        }

        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(bgTint)
                .padding(10.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = "App Icon Fallback",
                tint = iconColor,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun isModPackage(packageName: String?): Boolean {
    if (packageName == null) return false
    return packageName == "com.rvx.android.youtube" ||
           packageName == "com.revance.android.youtube" ||
           packageName == "app.morphe.android.youtube" ||
           packageName == "com.myinsta.android" ||
           packageName == "com.instafel.android" ||
           packageName == "com.instander.android" ||
           packageName == "com.instagold.android" ||
           packageName == "com.instapro2.android" ||
           packageName == "com.instaflow.android" ||
           packageName == "cc.honista.app" ||
           packageName == "com.instaprime.android" ||
           // Instagram Lite (grouped under main Instagram)
           packageName == "com.instagram.lite" ||
           // Facebook Lite (mod/lightweight variant of Facebook main)
           packageName == "com.facebook.lite" ||
           // TikTok legacy/regional variants
           packageName == "com.zhiliaoapp.musically" ||
           packageName == "com.ss.android.ugc.aweme" ||
           packageName == "com.ss.android.ugc.aweme.lite" ||
           // Reddit third-party clients
           packageName == "com.andrewshu.android.reddit" ||
           packageName == "ml.docilealligator.infinityforreddit" ||
           packageName == "free.reddit.news" ||
           packageName == "com.laurencedawson.reddit_sync" ||
           packageName == "com.reddit.frontpage.lite" ||
           // Twitter Lite
           packageName == "com.twitter.android.lite"
}

@Preview(showBackground = true)
@Composable
fun BlockerControlScreenPreview() {
    BlockerControlScreen(
        onBackClick = {},
        sharedPrefs = PreferenceManager.getDefaultSharedPreferences(LocalContext.current),
        blockedAppDao = null,
        settingsLockMgr = SettingsLockManager(LocalContext.current),
        activityContext = null,
        onShowAdultListDownload = {}
    )
}

@Composable
fun SettingsLockTypeSelectorSection(
    sharedPrefs: SharedPreferences,
    settingsLockMgr: SettingsLockManager,
    activityContext: FragmentActivity?,
    PoppinsFamily: FontFamily,
    InterFamily: FontFamily,
    brandPink: Color,
    textPrimary: Color,
    textTertiary: Color,
    onChanged: () -> Unit
) {
    var selectedType by remember { mutableStateOf(sharedPrefs.getString(ChallengeLockManager.PREF_SETTINGS_LOCK_TYPE, "device") ?: "device") }

    val options = listOf("device", "custom", "math", "text", "oneday")
    val labels = listOf("Device credentials", "Custom PIN", "Maths Challenge", "Long sentences", "1-Day Lockout")

    Column(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            text = "Select Lock Type",
            fontFamily = PoppinsFamily,
            fontSize = 12.sp,
            color = textTertiary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(themeColor(R.attr.surface_nested, Color(0xFFF8FAFC)))
                .padding(4.dp)
        ) {
            options.forEachIndexed { index, type ->
                val isSelected = selectedType == type
                val handleTypeSelection = {
                    if (selectedType != type) {
                        if (activityContext != null) {
                            settingsLockMgr.authenticate(activityContext, "Change Settings Lock Type", object : SettingsLockManager.AuthCallback {
                                override fun onSuccess() {
                                    settingsLockMgr.prepareLockType(activityContext, type) {
                                        settingsLockMgr.lockType = type
                                        selectedType = type
                                        onChanged()
                                    }
                                }
                                override fun onFailure(reason: String?) {}
                            })
                        } else {
                            settingsLockMgr.lockType = type
                            selectedType = type
                            onChanged()
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) brandPink.copy(alpha = 0.15f) else Color.Transparent)
                        .clickable { handleTypeSelection() }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = { handleTypeSelection() },
                        colors = RadioButtonDefaults.colors(selectedColor = brandPink)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = labels[index],
                            fontFamily = PoppinsFamily,
                            fontSize = 14.sp,
                            color = textPrimary
                        )
                        val subtitle = when (type) {
                            "device" -> "Use device PIN, pattern or biometric fingerprint"
                            "custom" -> "Use a custom 6-digit PIN specific to Mind Mint"
                            "math" -> "Solve a complex equation to gain access"
                            "text" -> "Type a long quote exactly to bypass"
                            "oneday" -> "Strict lockout: 24h cooldown timer on settings"
                            else -> ""
                        }
                        Text(
                            text = subtitle,
                            fontFamily = InterFamily,
                            fontSize = 11.sp,
                            color = textTertiary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun themeColor(attr: Int, default: Color): Color {
    val context = LocalContext.current
    val typedValue = remember { TypedValue() }
    val resolved = context.theme.resolveAttribute(attr, typedValue, true)
    return if (resolved) {
        Color(typedValue.data)
    } else {
        default
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppGridItem(
    app: BlockedAppEntity,
    PoppinsFamily: FontFamily,
    InterFamily: FontFamily,
    textPrimary: Color,
    textTertiary: Color,
    brandPink: Color,
    isExpanded: Boolean,
    onExpandClick: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()

    val isRestricted = app.isRestricted

    val brandColor = remember(app.packageName) {
        when {
            app.packageName.contains("youtube")   -> Color(0xFFFF0000)
            app.packageName.contains("insta")     -> Color(0xFFE1306C)
            app.packageName.contains("snap")      -> Color(0xFFFFFC00)
            app.packageName.contains("katana") || app.packageName.contains("facebook") -> Color(0xFF1877F2)
            app.packageName.contains("linkedin")  -> Color(0xFF0A66C2)
            app.packageName.contains("reddit")    -> Color(0xFFFF4500)
            app.packageName.contains("trill") || app.packageName.contains("musically") ||
                app.packageName.contains("ugc.aweme") -> Color(0xFF101010)
            app.packageName.contains("twitter")  -> Color(0xFF1DA1F2)
            else -> Color(0xFF64748B)
        }
    }

    val iconRes = remember(app.packageName) {
        when {
            app.packageName.contains("youtube")   -> R.drawable.youtube
            app.packageName.contains("insta")     -> R.drawable.instagram
            app.packageName.contains("snap")      -> R.drawable.snapchat
            app.packageName.contains("katana") || app.packageName.contains("facebook") -> R.drawable.facebook
            app.packageName.contains("linkedin")  -> R.drawable.linkedin
            app.packageName.contains("reddit")    -> R.drawable.reddit
            app.packageName.contains("trill") || app.packageName.contains("musically") ||
                app.packageName.contains("ugc.aweme") -> R.drawable.tiktok
            app.packageName.contains("twitter")  -> R.drawable.twitter
            else -> R.drawable.shield
        }
    }

    val borderCol = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))

    val bgCol by animateColorAsState(
        targetValue = if (isRestricted) brandColor else Color.Transparent,
        label = "bg"
    )

    val iconTint by animateColorAsState(
        targetValue = when {
            !isRestricted -> textTertiary
            app.packageName.contains("snap") -> Color(0xFF1A1A1A)
            else -> Color.White
        },
        label = "iconTint"
    )

    val displayName = remember(app.packageName) {
        when (app.packageName) {
            "com.google.android.youtube" -> "YouTube"
            "com.instagram.android" -> "Instagram"
            "com.snapchat.android" -> "Snapchat"
            "com.facebook.katana" -> "Facebook"
            "com.linkedin.android" -> "LinkedIn"
            "com.reddit.frontpage" -> "Reddit"
            "com.ss.android.ugc.trill" -> "TikTok"
            "com.twitter.android" -> "X"
            else -> app.appName ?: ""
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(80.dp)
            .padding(vertical = 8.dp)
            .scale(scale.value)
            .combinedClickable(
                onClick = {
                    scope.launch {
                        scale.animateTo(0.9f, spring(stiffness = Spring.StiffnessHigh))
                        scale.animateTo(1f, spring(stiffness = Spring.StiffnessMedium))
                    }
                    onClick()
                },
                onLongClick = onLongClick
            )
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(bgCol)
                    .border(1.2.dp, borderCol, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = iconRes),
                    contentDescription = displayName,
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(iconTint),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier.size(24.dp)
                )
            }

            if (isRestricted) {
                val rotation by animateFloatAsState(targetValue = if (isExpanded) 90f else 0f, label = "rotate")
                Icon(
                    painter = painterResource(id = R.drawable.ic_chevron_right),
                    contentDescription = "Expand Scope Selection",
                    tint = textTertiary,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 2.dp)
                        .size(16.dp)
                        .graphicsLayer { rotationZ = rotation }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            onExpandClick()
                        }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = displayName,
            fontFamily = InterFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = textPrimary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            // Long names may use the gap between tiles instead of being cut off
            modifier = Modifier.wrapContentWidth(unbounded = true)
        )
        Text(
            text = when {
                !isRestricted -> "Off"
                app.scope == "full" -> "Full app"
                else -> sectionName(app.packageName)
            },
            fontFamily = InterFamily,
            fontSize = 11.sp,
            color = if (isRestricted) brandPink else textTertiary,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

/** The part of the app that is blocked when it isn't blocked completely. */
private fun sectionName(packageName: String): String = when (packageName) {
    "com.google.android.youtube" -> "Shorts"
    "com.instagram.android" -> "Reels"
    "com.snapchat.android" -> "Highlights"
    else -> "Videos"
}

@Composable
fun PackageItemRow(
    item: BlockedAppEntity,
    category: String,
    isInstalled: Boolean,
    InterFamily: FontFamily,
    PoppinsFamily: FontFamily,
    textPrimary: Color,
    textTertiary: Color,
    brandPink: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(
                    when (category) {
                        "Original" -> Color(0xFF1E88E5).copy(alpha = 0.1f)
                        "Lite" -> Color(0xFF00ACC1).copy(alpha = 0.1f)
                        else -> Color(0xFFD81B60).copy(alpha = 0.1f)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(id = R.drawable.shield),
                contentDescription = null,
                tint = when (category) {
                    "Original" -> Color(0xFF1E88E5)
                    "Lite" -> Color(0xFF00ACC1)
                    else -> Color(0xFFD81B60)
                },
                modifier = Modifier.size(16.dp)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = remember(item.packageName) {
                        val simpleName = item.packageName.substringAfterLast('.')
                        simpleName.replaceFirstChar { it.uppercase() }
                    },
                    fontFamily = InterFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = textPrimary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(
                            when (category) {
                                "Original" -> Color(0xFF1E88E5).copy(alpha = 0.15f)
                                "Lite" -> Color(0xFF00ACC1).copy(alpha = 0.15f)
                                else -> Color(0xFFD81B60).copy(alpha = 0.15f)
                            }
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = category,
                        fontFamily = InterFamily,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = when (category) {
                            "Original" -> Color(0xFF1E88E5)
                            "Lite" -> Color(0xFF00ACC1)
                            else -> Color(0xFFD81B60)
                        }
                    )
                }
            }
            Text(
                text = item.packageName,
                fontFamily = InterFamily,
                fontSize = 10.sp,
                color = textTertiary
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (item.isRestricted) brandPink else Color(0xFF4CAF50))
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (item.isRestricted) "Blocked" else "Allowed",
                    fontFamily = InterFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    color = if (item.isRestricted) brandPink else Color(0xFF4CAF50)
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (isInstalled) "Installed" else "Not Installed",
                fontFamily = InterFamily,
                fontSize = 9.sp,
                color = if (isInstalled) Color(0xFF4CAF50) else textTertiary
            )
        }
    }
}

@Composable
fun PackageDetailDialog(
    parentApp: BlockedAppEntity,
    blockedAppDao: BlockedAppDao?,
    PoppinsFamily: FontFamily,
    InterFamily: FontFamily,
    textPrimary: Color,
    textTertiary: Color,
    brandPink: Color,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var packageEntities by remember { mutableStateOf<List<BlockedAppEntity>>(emptyList()) }

    LaunchedEffect(parentApp) {
        withContext(Dispatchers.IO) {
            blockedAppDao?.let { dao ->
                val allApps = dao.getAllSync()
                val matched = mutableListOf<BlockedAppEntity>()
                matched.add(parentApp)

                for (a in allApps) {
                    if (isModPackage(a.packageName)) {
                        var match = false
                        if (parentApp.packageName == "com.google.android.youtube" && a.packageName.contains("youtube")) {
                            match = true
                        } else if (parentApp.packageName == "com.instagram.android" && (a.packageName.contains("insta") || a.packageName.contains("honista"))) {
                            match = true
                        } else if (parentApp.packageName == "com.facebook.katana" && a.packageName == "com.facebook.lite") {
                            match = true
                        } else if (parentApp.packageName == "com.ss.android.ugc.trill" &&
                            (a.packageName == "com.zhiliaoapp.musically" ||
                             a.packageName == "com.ss.android.ugc.aweme" ||
                             a.packageName == "com.ss.android.ugc.aweme.lite")) {
                            match = true
                        } else if (parentApp.packageName == "com.reddit.frontpage" &&
                            (a.packageName == "com.andrewshu.android.reddit" ||
                             a.packageName == "ml.docilealligator.infinityforreddit" ||
                             a.packageName == "free.reddit.news" ||
                             a.packageName == "com.laurencedawson.reddit_sync" ||
                             a.packageName == "com.reddit.frontpage.lite")) {
                            match = true
                        } else if (parentApp.packageName == "com.twitter.android" && a.packageName == "com.twitter.android.lite") {
                            match = true
                        }
                        if (match) {
                            matched.add(a)
                        }
                    }
                }

                withContext(Dispatchers.Main) {
                    packageEntities = matched
                }
            }
        }
    }

    ComposeDialog(onDismissRequest = onDismiss) {
        Card(
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(
                containerColor = themeColor(R.attr.surface_card, Color.White)
            ),
            border = BorderStroke(1.dp, themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AppIconImage(packageName = parentApp.packageName)
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(
                            text = when (parentApp.packageName) {
                                "com.google.android.youtube" -> "YouTube Variants"
                                "com.instagram.android" -> "Instagram Variants"
                                "com.snapchat.android" -> "Snapchat Variants"
                                "com.facebook.katana" -> "Facebook Variants"
                                "com.linkedin.android" -> "LinkedIn Variants"
                                "com.reddit.frontpage" -> "Reddit Variants"
                                "com.ss.android.ugc.trill" -> "TikTok Variants"
                                "com.twitter.android" -> "Twitter Variants"
                                else -> "${parentApp.appName} Variants"
                            },
                            fontFamily = PoppinsFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 18.sp,
                            color = textPrimary
                        )
                        Text(
                            text = "Supported original, mod, and lite clients",
                            fontFamily = InterFamily,
                            fontSize = 12.sp,
                            color = textTertiary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                ) {
                    items(packageEntities.size) { index ->
                        val item = packageEntities[index]
                        val isInstalled = remember(item.packageName) {
                            try {
                                context.packageManager.getPackageInfo(item.packageName, 0)
                                true
                            } catch (e: Exception) {
                                false
                            }
                        }

                        val category = remember(item.packageName) {
                            when {
                                item.packageName == parentApp.packageName -> "Original"
                                item.packageName.contains(".lite") || item.packageName.endsWith("lite") -> "Lite"
                                else -> "Mod"
                            }
                        }

                        PackageItemRow(
                            item = item,
                            category = category,
                            isInstalled = isInstalled,
                            InterFamily = InterFamily,
                            PoppinsFamily = PoppinsFamily,
                            textPrimary = textPrimary,
                            textTertiary = textTertiary,
                            brandPink = brandPink
                        )

                        if (index < packageEntities.lastIndex) {
                            HorizontalDivider(
                                color = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)),
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = brandPink),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "Close",
                            fontFamily = PoppinsFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ScopeControlSection(
    app: BlockedAppEntity,
    blockedAppDao: BlockedAppDao?,
    notifyService: () -> Unit,
    PoppinsFamily: FontFamily,
    InterFamily: FontFamily,
    textPrimary: Color,
    textTertiary: Color,
    brandPink: Color,
    onScopeUpdated: (BlockedAppEntity) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scopeSetting by remember(app.packageName, app.scope) { mutableStateOf(app.scope ?: "section") }

    fun updateScopeInDb(newScope: String) {
        app.scope = newScope
        scopeSetting = newScope
        onScopeUpdated(app)

        // Leaving the screen must not leave this half saved
        scope.launch(Dispatchers.IO + NonCancellable) {
            blockedAppDao?.update(app)

            blockedAppDao?.let { dao ->
                val allApps = dao.getAllSync()
                for (a in allApps) {
                    if (isModPackage(a.packageName)) {
                        var match = false
                        when (app.packageName) {
                            "com.google.android.youtube" if a.packageName.contains("youtube") -> {
                                match = true
                            }
                            "com.instagram.android" if (a.packageName.contains("insta") || a.packageName.contains(
                                "honista"
                            )) -> {
                                match = true
                            }
                            "com.facebook.katana" if a.packageName == "com.facebook.lite" -> {
                                match = true
                            }
                            "com.ss.android.ugc.trill" if (a.packageName == "com.zhiliaoapp.musically" ||
                                    a.packageName == "com.ss.android.ugc.aweme" ||
                                    a.packageName == "com.ss.android.ugc.aweme.lite") -> {
                                match = true
                            }
                            "com.reddit.frontpage" if (a.packageName == "com.andrewshu.android.reddit" ||
                                    a.packageName == "ml.docilealligator.infinityforreddit" ||
                                    a.packageName == "free.reddit.news" ||
                                    a.packageName == "com.laurencedawson.reddit_sync" ||
                                    a.packageName == "com.reddit.frontpage.lite") -> {
                                match = true
                            }
                            "com.twitter.android" if a.packageName == "com.twitter.android.lite" -> {
                                match = true
                            }
                        }
                        if (match) {
                            a.scope = newScope
                            dao.update(a)
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                notifyService()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(themeColor(R.attr.surface_nested, Color(0xFFF8FAFC)))
            .padding(14.dp)
    ) {
        Text(
            text = "What to block",
            fontFamily = PoppinsFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            color = textPrimary,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        val options = listOf("section", "full")
        val selectedIndex = options.indexOf(scopeSetting).coerceAtLeast(0)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)))
                .padding(2.dp)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val indicatorWidth = maxWidth / 2
                val animatedOffset by animateDpAsState(
                    targetValue = if (selectedIndex == 0) 0.dp else indicatorWidth,
                    animationSpec = spring(stiffness = Spring.StiffnessMedium)
                )
                Box(
                    modifier = Modifier
                        .offset(x = animatedOffset)
                        .width(indicatorWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(20.dp))
                        .background(brandPink)
                )

                Row(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (scopeSetting != "section") {
                                    val settingsLockMgr = SettingsLockManager(context)
                                    val activityContext = context.findFragmentActivity()
                                    if (settingsLockMgr.needsWeakeningCheck() && activityContext != null) {
                                        settingsLockMgr.authorizeWeakening(activityContext, "Change Blocking Scope", object : SettingsLockManager.AuthCallback {
                                            override fun onSuccess() {
                                                updateScopeInDb("section")
                                            }
                                            override fun onFailure(reason: String?) {}
                                        })
                                    } else {
                                        updateScopeInDb("section")
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Only ${sectionName(app.packageName)}",
                            fontFamily = PoppinsFamily,
                            fontSize = 13.sp,
                            color = if (scopeSetting == "section") Color.White else textTertiary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (scopeSetting == "section") {
                                    updateScopeInDb("full")
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Full app",
                            fontFamily = PoppinsFamily,
                            fontSize = 13.sp,
                            color = if (scopeSetting != "section") Color.White else textTertiary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun RestrictedAppsGridSection(
    appsList: List<BlockedAppEntity>,
    blockedAppDao: BlockedAppDao?,
    notifyService: () -> Unit,
    PoppinsFamily: FontFamily,
    InterFamily: FontFamily,
    textPrimary: Color,
    textTertiary: Color,
    brandPink: Color,
    settingsLockMgr: SettingsLockManager,
    activityContext: FragmentActivity?,
    onAppUpdated: (BlockedAppEntity) -> Unit
) {
    var longPressedApp by remember { mutableStateOf<BlockedAppEntity?>(null) }
    var expandedAppPackage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = "APPS TO BLOCK",
            fontFamily = PoppinsFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            color = textTertiary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            letterSpacing = 1.sp
        )

        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = themeColor(R.attr.surface_card, Color.White)
            ),
            border = BorderStroke(1.dp, themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0))),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val chunks = appsList.chunked(4)
                chunks.forEachIndexed { rowIndex, rowApps ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        rowApps.forEach { app ->
                            val isExpanded = expandedAppPackage == app.packageName
                            AppGridItem(
                                app = app,
                                PoppinsFamily = PoppinsFamily,
                                InterFamily = InterFamily,
                                textPrimary = textPrimary,
                                textTertiary = textTertiary,
                                brandPink = brandPink,
                                isExpanded = isExpanded,
                                onExpandClick = {
                                    expandedAppPackage = if (isExpanded) null else app.packageName
                                },
                                onClick = {
                                    handleAppClick(
                                        app = app,
                                        blockedAppDao = blockedAppDao,
                                        settingsLockMgr = settingsLockMgr,
                                        activityContext = activityContext,
                                        scope = scope,
                                        notifyService = notifyService,
                                        updateState = { r, m ->
                                            val updated = BlockedAppEntity().apply {
                                                packageName = app.packageName
                                                appName = app.appName
                                                isRestricted = r
                                                useMod = m
                                                this.scope = app.scope
                                                sectionViewId = app.sectionViewId
                                            }
                                            // Blocking starts with one part of the app: show the choice
                                            if (r) expandedAppPackage = app.packageName
                                            else if (isExpanded) expandedAppPackage = null
                                            onAppUpdated(updated)
                                        }
                                    )
                                },
                                onLongClick = {
                                    longPressedApp = app
                                }
                            )
                        }
                    }

                    val expandedAppInRow = rowApps.find { it.packageName == expandedAppPackage }
                    AnimatedVisibility(
                        visible = expandedAppInRow != null && expandedAppInRow.isRestricted,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        expandedAppInRow?.let { app ->
                            ScopeControlSection(
                                app = app,
                                blockedAppDao = blockedAppDao,
                                notifyService = notifyService,
                                PoppinsFamily = PoppinsFamily,
                                InterFamily = InterFamily,
                                textPrimary = textPrimary,
                                textTertiary = textTertiary,
                                brandPink = brandPink,
                                onScopeUpdated = { updatedApp ->
                                    onAppUpdated(updatedApp)
                                }
                            )
                        }
                    }

                    if (rowIndex < chunks.lastIndex) {
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(
                    color = themeColor(R.attr.glass_stroke, Color(0xFFE2E8F0)),
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.info),
                        contentDescription = "Info",
                        tint = textTertiary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Tap an app to block it, including modified and lite versions. Tap its arrow to block one part or the full app. Full app also blocks its website.",
                        fontFamily = InterFamily,
                        fontSize = 12.sp,
                        color = textTertiary,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }

    longPressedApp?.let { app ->
        PackageDetailDialog(
            parentApp = app,
            blockedAppDao = blockedAppDao,
            PoppinsFamily = PoppinsFamily,
            InterFamily = InterFamily,
            textPrimary = textPrimary,
            textTertiary = textTertiary,
            brandPink = brandPink,
            onDismiss = { longPressedApp = null }
        )
    }
}

fun handleAppClick(
    app: BlockedAppEntity,
    blockedAppDao: BlockedAppDao?,
    settingsLockMgr: SettingsLockManager,
    activityContext: FragmentActivity?,
    scope: kotlinx.coroutines.CoroutineScope,
    notifyService: () -> Unit,
    updateState: (Boolean, Boolean) -> Unit
) {
    val context = activityContext ?: return
    val sharedPrefs = PreferenceManager.getDefaultSharedPreferences(context)

    val currentRestricted = app.isRestricted

    // 2-state toggle: when enabling, both isRestricted and useMod become true
    val nextRestricted = !currentRestricted
    val nextUseMod = nextRestricted

    val isTurningOff = currentRestricted // Auth needed only when disabling

    fun performUpdate(restricted: Boolean, useMod: Boolean) {
        app.isRestricted = restricted
        app.useMod = useMod
        if (restricted) {
            app.scope = "section"
        }

        sharedPrefs.edit {
            val key = when (app.packageName) {
                "com.google.android.youtube" -> "ytSwitchState"
                "com.instagram.android" -> "instaSwitchState"
                "com.snapchat.android" -> "snapSwitchState"
                "com.facebook.katana" -> "facebookSwitchState"
                "com.linkedin.android" -> "linkedinSwitchState"
                "com.reddit.frontpage" -> "redditSwitchState"
                "com.ss.android.ugc.trill" -> "tiktokSwitchState"
                "com.twitter.android" -> "twitterSwitchState"
                else -> null
            }
            if (key != null) {
                putBoolean(key, restricted)
            }
        }

        // Leaving the screen must not leave this half saved
        scope.launch(Dispatchers.IO + NonCancellable) {
            blockedAppDao?.update(app)

            blockedAppDao?.let { dao ->
                val allApps = dao.getAllSync()
                for (a in allApps) {
                    if (isModPackage(a.packageName)) {
                        var match = false
                        if (app.packageName == "com.google.android.youtube" && a.packageName.contains("youtube")) {
                            match = true
                        } else if (app.packageName == "com.instagram.android" && (a.packageName.contains("insta") || a.packageName.contains("honista"))) {
                            match = true
                        } else if (app.packageName == "com.facebook.katana" && a.packageName == "com.facebook.lite") {
                            match = true
                        } else if (app.packageName == "com.ss.android.ugc.trill" &&
                            (a.packageName == "com.zhiliaoapp.musically" ||
                             a.packageName == "com.ss.android.ugc.aweme" ||
                             a.packageName == "com.ss.android.ugc.aweme.lite")) {
                            match = true
                        } else if (app.packageName == "com.reddit.frontpage" &&
                            (a.packageName == "com.andrewshu.android.reddit" ||
                             a.packageName == "ml.docilealligator.infinityforreddit" ||
                             a.packageName == "free.reddit.news" ||
                             a.packageName == "com.laurencedawson.reddit_sync" ||
                             a.packageName == "com.reddit.frontpage.lite")) {
                            match = true
                        } else if (app.packageName == "com.twitter.android" && a.packageName == "com.twitter.android.lite") {
                            match = true
                        }
                        if (match) {
                            a.isRestricted = restricted && useMod
                            a.scope = app.scope
                            a.useMod = useMod
                            dao.update(a)
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                updateState(restricted, useMod)
                notifyService()
            }
        }
    }

    if (isTurningOff) {
        if (settingsLockMgr.needsWeakeningCheck()) {
            settingsLockMgr.authorizeWeakening(activityContext, "Remove App Restriction", object : SettingsLockManager.AuthCallback {
                override fun onSuccess() {
                    performUpdate(nextRestricted, nextUseMod)
                }
                override fun onFailure(reason: String?) {}
            })
        } else {
            performUpdate(false, false)
        }
    } else {
        performUpdate(true, true)
    }
}

