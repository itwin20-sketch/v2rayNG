package com.v2ray.ang.ui.mobile.compose

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class RelayLauncherIcon(val label: Int, val artwork: Int) {
    Original(R.string.relay_icon_original, R.mipmap.relay_launcher),
    AquaGlass(R.string.relay_icon_aqua_glass, R.mipmap.relay_icon_aqua_glass),
    MonoWhite(R.string.relay_icon_mono_white, R.mipmap.relay_icon_mono_white),
    AmoledR(R.string.relay_icon_amoled_r, R.mipmap.relay_icon_amoled_r),
    GlassR(R.string.relay_icon_glass_r, R.mipmap.relay_icon_glass_r),
    CrystalTeal(R.string.relay_icon_crystal_teal, R.mipmap.relay_icon_crystal_teal),
    IceCrystal(R.string.relay_icon_ice_crystal, R.mipmap.relay_icon_ice_crystal),
    LiquidBlue(R.string.relay_icon_liquid_blue, R.mipmap.relay_icon_liquid_blue),
    LiquidGold(R.string.relay_icon_liquid_gold, R.mipmap.relay_icon_liquid_gold),
    FrozenOne(R.string.relay_icon_frozen_one, R.mipmap.relay_icon_frozen_one),
    FrozenTwo(R.string.relay_icon_frozen_two, R.mipmap.relay_icon_frozen_two);

    val alias: String get() = "com.v2ray.ang.ui.mobile.main.Launcher$name"

    fun component(packageName: String) = ComponentName(packageName, alias)
}

internal fun <T> launcherActivationOrder(choices: List<T>, selected: T): List<T> =
    listOf(selected) + choices.filterNot { it == selected }

internal data class LauncherResolution(val packageName: String, val alias: String, val icon: Int)

internal fun verifiedLauncherIcon(
    packageName: String, enabled: List<RelayLauncherIcon>, resolved: List<LauncherResolution>,
): RelayLauncherIcon? {
    val icon = enabled.singleOrNull() ?: return null
    return icon.takeIf { resolved.singleOrNull() == LauncherResolution(packageName, icon.alias, icon.artwork) }
}

internal class LauncherIconSettings(private val context: Context) {
    private val manager = context.packageManager
    // Keep retired aliases as migration bridges for Android's persisted component overrides.
    private val retired = listOf("Orbit", "Neon", "Titanium", "MonoSilver").map {
        ComponentName(context.packageName, "com.v2ray.ang.ui.mobile.main.Launcher$it")
    }

    fun migrateRetired() = synchronized(lock) {
        if (retired.any { manager.getComponentEnabledSetting(it) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED }) {
            apply(RelayLauncherIcon.Original)
        }
    }

    @Suppress("DEPRECATION")
    fun current(): RelayLauncherIcon? = synchronized(lock) {
        val enabled = RelayLauncherIcon.entries.filter {
            val state = manager.getComponentEnabledSetting(it.component(context.packageName))
            state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (it == RelayLauncherIcon.Original && state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        }
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
        val resolved = manager.queryIntentActivities(intent, 0).mapNotNull { result ->
            result.activityInfo?.let { LauncherResolution(it.packageName, it.name, it.icon) }
        }
        verifiedLauncherIcon(context.packageName, enabled, resolved).also {
            if (it == null) {
                val visible = resolved.map { result ->
                    RelayLauncherIcon.entries.firstOrNull { it.alias == result.alias }?.name to result.icon
                }
                LogUtil.w(AppConfig.TAG, "Launcher icon state mismatch: enabled=$enabled; resolved=$visible")
            }
        }
    }

    fun apply(selected: RelayLauncherIcon): RelayLauncherIcon = synchronized(lock) {
        val choices = launcherActivationOrder(RelayLauncherIcon.entries, selected)
        val states = choices.associate { icon ->
            icon.component(context.packageName) to if (icon == selected) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } + retired.associateWith { PackageManager.COMPONENT_ENABLED_STATE_DISABLED }
        val flags = PackageManager.DONT_KILL_APP or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) PackageManager.SYNCHRONOUS else 0
        val previous = states.keys.associateWith(manager::getComponentEnabledSetting)
        try {
            writeStates(states, flags)
            val actual = current()
            check(actual == selected) { "Android did not resolve the selected alias and icon" }
            selected
        } catch (error: RuntimeException) {
            // Restore the previous states on a partial write or when Android rejects the new resolution.
            val restore = previous.entries.sortedBy { it.value == PackageManager.COMPONENT_ENABLED_STATE_DISABLED }
                .associate { it.key to it.value }
            runCatching { writeStates(restore, flags) }.onFailure(error::addSuppressed)
            throw error
        }
    }

    private fun writeStates(states: Map<ComponentName, Int>, flags: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            manager.setComponentEnabledSettings(states.map { (component, state) ->
                PackageManager.ComponentEnabledSetting(component, state, flags)
            })
        } else {
            // Activate the replacement first. Older Android APIs cannot update multiple aliases atomically.
            states.forEach { (component, state) ->
                manager.setComponentEnabledSetting(component, state, flags)
            }
        }
    }

    private companion object {
        val lock = Any()
    }
}

@Composable
internal fun RelayLauncherIconPreference() {
    val context = LocalContext.current
    val settings = remember(context) { LauncherIconSettings(context.applicationContext) }
    var selected by rememberSaveable { mutableStateOf<RelayLauncherIcon?>(null) }
    var applied by remember { mutableStateOf<RelayLauncherIcon?>(null) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(settings) {
        applied = withContext(Dispatchers.IO) {
            try {
                settings.migrateRetired()
                settings.current()
            } catch (error: RuntimeException) {
                LogUtil.w(AppConfig.TAG, "Unable to read launcher component state", error)
                null
            }
        }
    }

    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)
        .horizontalScroll(rememberScrollState()).height(IntrinsicSize.Min).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        RelayLauncherIcon.entries.forEach { icon ->
            LauncherIconOption(icon, (selected ?: applied) == icon, !saving, Modifier.width(62.dp).fillMaxHeight()) {
                selected = icon
                failed = false
            }
        }
    }
    if (failed) Text(stringResource(R.string.relay_icon_apply_failed), color = MaterialTheme.colorScheme.error)
    Box(Modifier.fillMaxWidth().padding(horizontal = 6.dp), contentAlignment = Alignment.CenterEnd) {
        TextButton(enabled = selected != null && selected != applied && !saving, onClick = {
            val icon = selected ?: return@TextButton
            saving = true
            failed = false
            scope.launch {
                try {
                    applied = withContext(Dispatchers.IO) { settings.apply(icon) }
                    selected = null
                } catch (error: RuntimeException) {
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    LogUtil.w(AppConfig.TAG, "Unable to apply launcher icon ${icon.name}", error)
                    applied = withContext(Dispatchers.IO) { runCatching { settings.current() }.getOrNull() }
                    failed = true
                } finally {
                    saving = false
                }
            }
        }) { Text(stringResource(R.string.relay_icon_apply), style = MaterialTheme.typography.labelMedium) }
    }

}

@Composable
private fun LauncherIconOption(
    icon: RelayLauncherIcon, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    val context = LocalContext.current
    val artwork by produceState<ImageBitmap?>(null, icon, context) {
        value = withContext(Dispatchers.IO) {
            ContextCompat.getDrawable(context, icon.artwork)?.toBitmap(144, 144)?.asImageBitmap()
        }
    }
    Surface(
        modifier = modifier,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
        shape = GlassCardShape,
    ) {
        Column(
            Modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = 1.dp, vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val bitmap = artwork
            if (bitmap == null) Spacer(Modifier.size(32.dp))
            else Image(bitmap, contentDescription = null, modifier = Modifier.size(32.dp))
            Text(stringResource(icon.label), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}
