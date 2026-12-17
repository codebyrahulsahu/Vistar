package com.vistaar.tv

import android.app.Activity
import android.view.View
import android.widget.PopupMenu

/** Controls shared by the three tab previews. Captions are supplied by the stream, not generated. */
internal fun showInlinePlayerMenu(activity: Activity, anchor: View, player: PreviewPlayer) {
    PopupMenu(activity, anchor).apply {
        val quality = menu.addSubMenu("Video quality")
        quality.add("Auto").setOnMenuItemClickListener { player.setQualityHeight(null); true }
        player.qualityHeights().forEach { height ->
            quality.add("${height}p").setOnMenuItemClickListener { player.setQualityHeight(height); true }
        }
        val captions = menu.addSubMenu("Stream captions")
        captions.add("Off").setOnMenuItemClickListener { player.setCaptionLanguage(null); true }
        captions.add("Hindi (if available)").setOnMenuItemClickListener { player.setCaptionLanguage("hi"); true }
        captions.add("English (if available)").setOnMenuItemClickListener { player.setCaptionLanguage("en"); true }
        show()
    }
}
