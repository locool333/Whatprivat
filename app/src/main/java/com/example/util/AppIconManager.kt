package com.example.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import com.example.R

enum class AppIconStyle(
    val aliasClassName: String,
    @StringRes val labelRes: Int,
    val bgStartColor: Color,
    val bgEndColor: Color,
    val fgTintColor: Color,
    val lockInnerTint: Color
) {
    EMERALD(
        aliasClassName = "com.example.MainActivityEmerald",
        labelRes = R.string.app_icon_emerald,
        bgStartColor = Color(0xFF008069),
        bgEndColor = Color(0xFF25D366),
        fgTintColor = Color.White,
        lockInnerTint = Color(0xFF008069)
    ),
    MIDNIGHT(
        aliasClassName = "com.example.MainActivityMidnight",
        labelRes = R.string.app_icon_midnight,
        bgStartColor = Color(0xFF0B141A),
        bgEndColor = Color(0xFF112822),
        fgTintColor = Color(0xFF25D366),
        lockInnerTint = Color(0xFF0B141A)
    ),
    GOLD(
        aliasClassName = "com.example.MainActivityGold",
        labelRes = R.string.app_icon_gold,
        bgStartColor = Color(0xFF1C1917),
        bgEndColor = Color(0xFF292524),
        fgTintColor = Color(0xFFF59E0B),
        lockInnerTint = Color(0xFF1C1917)
    ),
    BERRY(
        aliasClassName = "com.example.MainActivityBerry",
        labelRes = R.string.app_icon_berry,
        bgStartColor = Color(0xFF9F1239),
        bgEndColor = Color(0xFFE11D48),
        fgTintColor = Color.White,
        lockInnerTint = Color(0xFF9F1239)
    ),
    OCEAN(
        aliasClassName = "com.example.MainActivityOcean",
        labelRes = R.string.app_icon_ocean,
        bgStartColor = Color(0xFF075985),
        bgEndColor = Color(0xFF0284C7),
        fgTintColor = Color.White,
        lockInnerTint = Color(0xFF075985)
    ),
    MINIMAL(
        aliasClassName = "com.example.MainActivityMinimal",
        labelRes = R.string.app_icon_minimal,
        bgStartColor = Color(0xFFF1F5F9),
        bgEndColor = Color(0xFFE2E8F0),
        fgTintColor = Color(0xFF111B21),
        lockInnerTint = Color.White
    )
}

object AppIconManager {
    fun applyIcon(context: Context, style: AppIconStyle) {
        val pm = context.packageManager
        val pkg = context.packageName
        // Enable the new alias BEFORE disabling others so launcher always sees an active entry
        runCatching {
            pm.setComponentEnabledSetting(
                ComponentName(pkg, style.aliasClassName),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        }
        AppIconStyle.entries.filter { it != style }.forEach { other ->
            runCatching {
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, other.aliasClassName),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }
}
