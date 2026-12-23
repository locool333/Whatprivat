package com.example.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

enum class StickerAnimStyle {
    PULSE, BOUNCE, WOBBLE, FLOAT
}

data class BuiltinStickerSpec(
    val id: String,
    val emoji: String,
    val badgeLabel: String,
    val bgStart: Color,
    val bgEnd: Color,
    val animStyle: StickerAnimStyle
)

data class BuiltinStickerPack(
    val packId: String,
    @StringRes val titleRes: Int,
    val iconEmoji: String,
    val stickers: List<BuiltinStickerSpec>
)

object StickerCatalog {
    const val PREFIX = "builtin:"

    val packs: List<BuiltinStickerPack> = listOf(
        BuiltinStickerPack(
            packId = "family",
            titleRes = R.string.sticker_pack_family,
            iconEmoji = "💚",
            stickers = listOf(
                BuiltinStickerSpec("builtin:family:love", "💚", "HUG", Color(0xFF008069), Color(0xFF25D366), StickerAnimStyle.PULSE),
                BuiltinStickerSpec("builtin:family:kiss", "😘", "MUAK", Color(0xFFE11D48), Color(0xFFFB7185), StickerAnimStyle.BOUNCE),
                BuiltinStickerSpec("builtin:family:coffee", "☕", "KAFFEE", Color(0xFF78350F), Color(0xFFD97706), StickerAnimStyle.FLOAT),
                BuiltinStickerSpec("builtin:family:morning", "☀️", "MOIN!", Color(0xFFEA580C), Color(0xFFFACC15), StickerAnimStyle.WOBBLE),
                BuiltinStickerSpec("builtin:family:night", "🌙", "GUTE NACHT", Color(0xFF1E1B4B), Color(0xFF4F46E5), StickerAnimStyle.FLOAT),
                BuiltinStickerSpec("builtin:family:flower", "💐", "DANKE", Color(0xFFBE185D), Color(0xFFF472B6), StickerAnimStyle.PULSE)
            )
        ),
        BuiltinStickerPack(
            packId = "reactions",
            titleRes = R.string.sticker_pack_reactions,
            iconEmoji = "😂",
            stickers = listOf(
                BuiltinStickerSpec("builtin:reactions:lol", "🤣", "HAHA", Color(0xFFD97706), Color(0xFFFDE047), StickerAnimStyle.WOBBLE),
                BuiltinStickerSpec("builtin:reactions:top", "👍", "TOP!", Color(0xFF0284C7), Color(0xFF38BDF8), StickerAnimStyle.BOUNCE),
                BuiltinStickerSpec("builtin:reactions:100", "💯", "100%", Color(0xFFDC2626), Color(0xFFF97316), StickerAnimStyle.PULSE),
                BuiltinStickerSpec("builtin:reactions:wow", "🤯", "KRASS", Color(0xFF7C3AED), Color(0xFFC084FC), StickerAnimStyle.WOBBLE),
                BuiltinStickerSpec("builtin:reactions:pray", "🙏", "BITTE", Color(0xFF0D9488), Color(0xFF5EEAD4), StickerAnimStyle.FLOAT),
                BuiltinStickerSpec("builtin:reactions:cool", "😎", "SAFE", Color(0xFF111827), Color(0xFF374151), StickerAnimStyle.BOUNCE)
            )
        ),
        BuiltinStickerPack(
            packId = "privacy",
            titleRes = R.string.sticker_pack_privacy,
            iconEmoji = "🛡️",
            stickers = listOf(
                BuiltinStickerSpec("builtin:privacy:lock", "🔒", "SECRET", Color(0xFF065F46), Color(0xFF10B981), StickerAnimStyle.PULSE),
                BuiltinStickerSpec("builtin:privacy:shield", "🛡️", "0 TRACK", Color(0xFF0F766E), Color(0xFF2DD4BF), StickerAnimStyle.FLOAT),
                BuiltinStickerSpec("builtin:privacy:ghost", "👻", "STEALTH", Color(0xFF334155), Color(0xFF64748B), StickerAnimStyle.WOBBLE),
                BuiltinStickerSpec("builtin:privacy:key", "🔑", "E2EE", Color(0xFFB45309), Color(0xFFF59E0B), StickerAnimStyle.BOUNCE),
                BuiltinStickerSpec("builtin:privacy:shh", "🤫", "PSST!", Color(0xFF4338CA), Color(0xFF818CF8), StickerAnimStyle.PULSE),
                BuiltinStickerSpec("builtin:privacy:verified", "✅", "SAFE", Color(0xFF15803D), Color(0xFF4ADE80), StickerAnimStyle.BOUNCE)
            )
        ),
        BuiltinStickerPack(
            packId = "celebrate",
            titleRes = R.string.sticker_pack_celebrate,
            iconEmoji = "🎉",
            stickers = listOf(
                BuiltinStickerSpec("builtin:celebrate:party", "🥳", "PARTY", Color(0xFF9333EA), Color(0xFFF43F5E), StickerAnimStyle.WOBBLE),
                BuiltinStickerSpec("builtin:celebrate:cake", "🎂", "HAPPY!", Color(0xFFDB2777), Color(0xFFFBBF24), StickerAnimStyle.BOUNCE),
                BuiltinStickerSpec("builtin:celebrate:rocket", "🚀", "NEXT LVL", Color(0xFF1D4ED8), Color(0xFF06B6D4), StickerAnimStyle.FLOAT),
                BuiltinStickerSpec("builtin:celebrate:fire", "🔥", "HEFTIG", Color(0xFFB91C1C), Color(0xFFF59E0B), StickerAnimStyle.PULSE),
                BuiltinStickerSpec("builtin:celebrate:trophy", "🏆", "CHAMP", Color(0xFFA16207), Color(0xFFFACC15), StickerAnimStyle.BOUNCE),
                BuiltinStickerSpec("builtin:celebrate:sparkle", "✨", "NICE!", Color(0xFF6D28D9), Color(0xFFEC4899), StickerAnimStyle.PULSE)
            )
        )
    )

    private val byId: Map<String, BuiltinStickerSpec> =
        packs.flatMap { it.stickers }.associateBy { it.id }

    fun findById(id: String): BuiltinStickerSpec? = byId[id]
}

@Composable
fun AnimatedStickerGraphic(
    stickerId: String,
    size: Dp = 132.dp,
    animate: Boolean = true,
    modifier: Modifier = Modifier
) {
    val spec = StickerCatalog.findById(stickerId) ?: BuiltinStickerSpec(
        id = stickerId,
        emoji = "🛡️",
        badgeLabel = "PRIV",
        bgStart = Color(0xFF008069),
        bgEnd = Color(0xFF25D366),
        animStyle = StickerAnimStyle.PULSE
    )

    val phase = if (animate) {
        val transition = rememberInfiniteTransition(label = "sticker_${spec.id}")
        val valState by transition.animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "phase"
        )
        valState
    } else 0f

    val emojiModifier = Modifier.graphicsLayer {
        when (spec.animStyle) {
            StickerAnimStyle.PULSE -> {
                val s = 1f + 0.08f * phase
                scaleX = s
                scaleY = s
            }
            StickerAnimStyle.BOUNCE -> {
                translationY = -phase * (size.toPx() * 0.05f)
            }
            StickerAnimStyle.WOBBLE -> {
                rotationZ = phase * 9f
            }
            StickerAnimStyle.FLOAT -> {
                translationY = phase * (size.toPx() * 0.04f)
                rotationZ = phase * 4f
            }
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(Brush.linearGradient(listOf(spec.bgStart, spec.bgEnd)))
            .border(3.dp, Color.White, RoundedCornerShape(size * 0.28f))
            .padding(6.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = spec.emoji,
                fontSize = (size.value * 0.44f).sp,
                modifier = emojiModifier
            )
            Surface(
                color = Color.White,
                shape = CircleShape,
                shadowElevation = 1.dp
            ) {
                Text(
                    text = spec.badgeLabel,
                    color = spec.bgStart,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = (size.value * 0.095f).coerceAtLeast(8f).sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}
