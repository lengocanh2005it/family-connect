package com.familyconnect.app.ui.moments.feed.components

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.familyconnect.app.R
import com.familyconnect.app.model.ReactionType

/*
 * Reaction icons are Tabler Icons (MIT) kept as vector drawables in res/drawable/ic_reaction_*.
 * The outline is shown while the reaction is not chosen, the filled variant once it is.
 * Both are drawn in black and tinted by Icon with reactionColor.
 */

@DrawableRes
internal fun reactionIconRes(type: ReactionType, selected: Boolean): Int = when (type) {
    ReactionType.LIKE -> if (selected) R.drawable.ic_reaction_like_filled else R.drawable.ic_reaction_like_outline
    ReactionType.LOVE -> if (selected) R.drawable.ic_reaction_love_filled else R.drawable.ic_reaction_love_outline
    ReactionType.HAHA -> if (selected) R.drawable.ic_reaction_haha_filled else R.drawable.ic_reaction_haha_outline
    ReactionType.WOW -> if (selected) R.drawable.ic_reaction_wow_filled else R.drawable.ic_reaction_wow_outline
    ReactionType.SAD -> if (selected) R.drawable.ic_reaction_sad_filled else R.drawable.ic_reaction_sad_outline
}

internal fun reactionColor(type: ReactionType): Color = when (type) {
    ReactionType.LIKE -> Color(0xFF3B82F6)
    ReactionType.LOVE -> Color(0xFFE5484D)
    ReactionType.HAHA, ReactionType.WOW, ReactionType.SAD -> Color(0xFFE9A90C)
}
