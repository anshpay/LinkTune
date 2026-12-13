package dev.linktune.app.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.painterResource
import dev.linktune.app.R
import dev.linktune.app.engine.RuleEngine
import dev.linktune.app.LinkTuneApp
import dev.linktune.app.data.StatsTracker
import dev.linktune.app.data.TunnelStats
import dev.linktune.app.data.UpstreamDnsPreset
import dev.linktune.app.engine.BankingAppDetector
import dev.linktune.app.engine.FilterListManager
import dev.linktune.app.service.TunnelService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val isBanking: Boolean,
    val isExcluded: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    app: LinkTuneApp,
    onToggleTunnel: () -> Unit,
    onOpenNetworkSettings: () -> Unit
) {
    val stats by StatsTracker.state.collectAsStateWithLifecycle()
    var showAdvanced by remember { mutableStateOf(false) }
    val numFmt = remember { NumberFormat.getIntegerInstance() }

    val ringColor by animateColorAsState(
        targetValue = if (stats.isRunning) AccentEmerald else BorderSubtle,
        label = "ring"
    )

    Scaffold(
        containerColor = BgObsidian
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Minimal Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "LinkTune",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                IconButton(
                    onClick = { showAdvanced = true },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(SurfaceCard)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Advanced",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Box(
                modifier = Modifier
                    .size(210.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                (if (stats.isRunning) AccentEmerald else AccentCyan).copy(alpha = 0.26f),
                                Color.Transparent
                            )
                        )
                    )
                    .clickable { onToggleTunnel() },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.size(152.dp),
                    shape = CircleShape,
                    color = SurfaceCard,
                    border = BorderStroke(3.dp, ringColor)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_power),
                            contentDescription = "Toggle Protection",
                            modifier = Modifier.size(48.dp),
                            tint = if (stats.isRunning) AccentEmerald else TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (stats.isRunning) "ON" else "OFF",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (stats.isRunning) AccentEmerald else TextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = if (stats.isRunning) "DNS filter active" else "Tap once to turn on",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stats.error ?: "Filters ad and tracker domains using a local VPN",
                fontSize = 12.sp,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            // Warning banner ONLY if Android's system Private DNS is actively bypassing LinkTune
            if (stats.privateDnsBypassWarning) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AccentAmber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, AccentAmber.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenNetworkSettings() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = AccentAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Private DNS may bypass filtering. Tap to review network settings.",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = AccentAmber
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Compact Live Stats Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatCard(
                    title = "Blocked Today",
                    value = numFmt.format(stats.blockedToday),
                    accent = AccentEmerald,
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    title = "Total Blocked",
                    value = numFmt.format(stats.blockedTotal),
                    accent = AccentCyan,
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    title = "Rules",
                    value = formatCompact(stats.activeDomainRules),
                    accent = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showAdvanced) {
        ModalBottomSheet(
            onDismissRequest = { showAdvanced = false },
            containerColor = BgObsidian,
            dragHandle = { BottomSheetDefaults.DragHandle(color = BorderSubtle) }
        ) {
            AdvancedSheetContent(
                app = app,
                stats = stats,
            )
        }
    }
}

@Composable
private fun AdvancedSheetContent(
    app: LinkTuneApp,
    stats: TunnelStats,
) {
    var sheetTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.86f)
            .padding(horizontal = 18.dp)
    ) {
        Text(
            text = "Advanced",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        Spacer(modifier = Modifier.height(10.dp))

        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf("Shield", "Log", "Bypass", "Filters").forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = sheetTab == idx,
                    onClick = { sheetTab = idx },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = 4)
                ) {
                    Text(label, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))

        when (sheetTab) {
            0 -> AdvancedShieldOptions(app)
            1 -> LiveQueryLogTab(app = app, stats = stats)
            2 -> AppsBypassList(app = app)
            3 -> FiltersAndDnsOptions(app = app, stats = stats)
        }
    }
}

@Composable
private fun LiveQueryLogTab(app: LinkTuneApp, stats: TunnelStats) {
    var search by remember { mutableStateOf("") }
    var recent by remember { mutableStateOf(StatsTracker.log.recent()) }
    LaunchedEffect(Unit) {
        while (true) {
            recent = StatsTracker.log.recent()
            kotlinx.coroutines.delay(500)
        }
    }
    val filtered = remember(recent, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) recent
        else recent.filter { it.domain.contains(q) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Filter live domains (e.g. x.com, twitter)…") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (stats.isRunning) "Waiting for DNS traffic…" else "Turn on LinkTune to inspect live queries",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filtered, key = { it.domain }) { entry ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceCard,
                        border = BorderStroke(1.dp, if (entry.blocked) AccentEmerald.copy(alpha = 0.35f) else BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = entry.domain,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (entry.blocked) AccentEmerald else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = (if (entry.blocked) "BLOCKED" else "ALLOWED") +
                                        if (entry.count > 1) " • ×${entry.count}" else "",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (entry.blocked) AccentEmerald else TextSecondary
                                )
                            }
                            TextButton(
                                onClick = {
                                    val nowBlocked = !entry.blocked
                                    if (nowBlocked) {
                                        app.prefs.userBlocklistDomains = app.prefs.userBlocklistDomains + entry.domain
                                        app.prefs.userAllowlistDomains = app.prefs.userAllowlistDomains - entry.domain
                                    } else {
                                        app.prefs.userAllowlistDomains = app.prefs.userAllowlistDomains + entry.domain
                                        app.prefs.userBlocklistDomains = app.prefs.userBlocklistDomains - entry.domain
                                    }
                                    app.filterManager.applyUserRules()
                                    StatsTracker.log.record(entry.domain, app.ruleEngine.isDomainBlocked(entry.domain))
                                    recent = StatsTracker.log.recent()
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (entry.blocked) "Allow" else "Block",
                                    fontSize = 12.sp,
                                    color = if (entry.blocked) TextSecondary else AccentAmber
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdvancedShieldOptions(app: LinkTuneApp) {
    val context = LocalContext.current
    var autoBanking by remember { mutableStateOf(app.prefs.autoExcludeBanking) }
    var autoBoot by remember { mutableStateOf(app.prefs.autoStartOnBoot) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceCard,
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ToggleRow(
                        title = "Auto-Bypass Banking & Payment Apps",
                        subtitle = "Recognized payment apps use their normal DNS settings",
                        checked = autoBanking,
                        onCheckedChange = {
                            autoBanking = it
                            app.prefs.autoExcludeBanking = it
                            TunnelService.restartIfRunning(context)
                        }
                    )
                    HorizontalDivider(color = BorderSubtle)
                    ToggleRow(
                        title = "Start Automatically on Boot",
                        subtitle = "Resume protection after phone restart",
                        checked = autoBoot,
                        onCheckedChange = {
                            autoBoot = it
                            app.prefs.autoStartOnBoot = it
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AppsBypassList(app: LinkTuneApp) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshKey) {
        loading = true
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
            val userExcluded = app.prefs.userExcludedPackages
            val userIncluded = app.prefs.userIncludedPackages
            val autoBanking = app.prefs.autoExcludeBanking

            installed
                .filter { info ->
                    info.packageName != context.packageName &&
                        ((info.flags and ApplicationInfo.FLAG_SYSTEM) == 0 ||
                            BankingAppDetector.isBankingOrSensitiveApp(info.packageName))
                }
                .map { info ->
                    val label = runCatching { pm.getApplicationLabel(info).toString() }
                        .getOrDefault(info.packageName)
                    val isBank = BankingAppDetector.isBankingOrSensitiveApp(info.packageName, label)
                    val excluded = when {
                        info.packageName in userIncluded -> false
                        info.packageName in userExcluded -> true
                        autoBanking && isBank -> true
                        else -> false
                    }
                    InstalledAppItem(info.packageName, label, isBank, excluded)
                }
                .sortedWith(compareByDescending<InstalledAppItem> { it.isExcluded }.thenBy { it.label.lowercase() })
        }
        loading = false
    }

    val filtered = remember(apps, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) apps
        else apps.filter { it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("Search apps…") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AccentCyan)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filtered, key = { it.packageName }) { item ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = SurfaceCard,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = item.label,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.isBanking) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = AccentAmber.copy(alpha = 0.16f)
                                        ) {
                                            Text(
                                                text = "Banking",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = AccentAmber,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = item.packageName,
                                    fontSize = 11.sp,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = item.isExcluded,
                                onCheckedChange = { shouldExclude ->
                                    val ex = app.prefs.userExcludedPackages.toMutableSet()
                                    val inc = app.prefs.userIncludedPackages.toMutableSet()
                                    if (shouldExclude) {
                                        ex.add(item.packageName)
                                        inc.remove(item.packageName)
                                    } else {
                                        ex.remove(item.packageName)
                                        if (item.isBanking) inc.add(item.packageName)
                                    }
                                    app.prefs.userExcludedPackages = ex
                                    app.prefs.userIncludedPackages = inc
                                    TunnelService.restartIfRunning(context)
                                    refreshKey++
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FiltersAndDnsOptions(app: LinkTuneApp, stats: TunnelStats) {
    var enabledFilters by remember { mutableStateOf(app.prefs.enabledFilterIds) }
    var selectedDns by remember { mutableStateOf(app.prefs.upstreamDnsPreset) }
    var customDoh by remember { mutableStateOf(app.prefs.customDohUrl) }
    fun chooseResolver(preset: UpstreamDnsPreset) {
        selectedDns = preset
        if (preset != UpstreamDnsPreset.CUSTOM) app.prefs.upstreamDnsPreset = preset
    }
    var customDomainInput by remember { mutableStateOf("") }
    var allowlist by remember { mutableStateOf(app.prefs.userAllowlistDomains.sorted()) }

    val dateStr = remember(stats.lastFilterUpdateMs) {
        if (stats.lastFilterUpdateMs <= 0L) "Bundled defaults"
        else SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(stats.lastFilterUpdateMs))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(if (stats.syncFailed) "Sync incomplete" else "Last sync: $dateStr", fontSize = 12.sp, color = TextSecondary)
                Button(
                    onClick = { app.appScope.launch { app.filterManager.updateAllEnabled() } },
                    enabled = !stats.isUpdatingFilters,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    if (stats.isUpdatingFilters) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = BgObsidian
                        )
                    } else {
                        Text("Sync Now", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceCard,
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Auto-Updating Lists", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AccentCyan)
                    FilterListManager.ALL_LISTS.forEachIndexed { idx, spec ->
                        if (idx > 0) HorizontalDivider(color = BorderSubtle)
                        ToggleRow(
                            title = spec.name,
                            subtitle = spec.description,
                            checked = spec.id in enabledFilters,
                            onCheckedChange = { on ->
                                val updated = enabledFilters.toMutableSet()
                                if (on) updated.add(spec.id) else updated.remove(spec.id)
                                enabledFilters = updated
                                app.prefs.enabledFilterIds = updated
                                app.appScope.launch {
                                    app.filterManager.loadCachedAndBundled()
                                    if (on) app.filterManager.updateAllEnabled()
                                }
                            }
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceCard,
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Upstream DNS", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AccentCyan)
                    UpstreamDnsPreset.entries.forEach { preset ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { chooseResolver(preset) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedDns == preset,
                                onClick = { chooseResolver(preset) }
                            )
                            Text(preset.label, fontSize = 14.sp, color = TextPrimary)
                        }
                    }
                    if (selectedDns == UpstreamDnsPreset.CUSTOM) {
                        OutlinedTextField(
                            value = customDoh,
                            onValueChange = { customDoh = it },
                            placeholder = { Text("https://dns.example.com/dns-query") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            enabled = customDoh.trim().toHttpUrlOrNull()?.isHttps == true,
                            onClick = {
                                app.prefs.customDohUrl = customDoh
                                app.prefs.upstreamDnsPreset = UpstreamDnsPreset.CUSTOM
                                android.widget.Toast.makeText(app, "Custom DNS saved", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("Use custom DNS")
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceCard,
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Custom Allowlist", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = AccentCyan)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = customDomainInput,
                            onValueChange = { customDomainInput = it },
                            placeholder = { Text("example.com") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val d = customDomainInput.trim().lowercase()
                                if (RuleEngine.isValidDomain(d)) {
                                    val next = app.prefs.userAllowlistDomains + d
                                    app.prefs.userAllowlistDomains = next
                                    allowlist = next.sorted()
                                    customDomainInput = ""
                                    app.filterManager.applyUserRules()
                                }
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Allow")
                        }
                    }
                    allowlist.forEach { dom ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(dom, fontSize = 13.sp, color = TextPrimary)
                            IconButton(onClick = {
                                val next = app.prefs.userAllowlistDomains - dom
                                app.prefs.userAllowlistDomains = next
                                allowlist = next.sorted()
                                app.filterManager.applyUserRules()
                            }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove", tint = TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceCard,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = accent, maxLines = 1)
            Spacer(modifier = Modifier.height(2.dp))
            Text(title, fontSize = 11.sp, color = TextSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
            Text(subtitle, fontSize = 12.sp, color = TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun formatCompact(count: Int): String = when {
    count >= 1_000_000 -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
    count >= 1_000 -> String.format(Locale.US, "%.0fk", count / 1_000.0)
    else -> count.toString()
}
