package com.vistaar.tv

import android.app.Activity
import android.view.Menu
import android.view.View
import android.widget.PopupMenu

/** Controls shared by the three tab previews. Captions are supplied by the stream, not generated. */
private fun captionItems(menu: Menu, player: PreviewPlayer) {
    menu.add("Auto (stream captions)").setOnMenuItemClickListener { player.setCaptionLanguage("auto"); true }
    menu.add("Off").setOnMenuItemClickListener { player.setCaptionLanguage(null); true }
    menu.add("Hindi (if available)").setOnMenuItemClickListener { player.setCaptionLanguage("hi"); true }
    menu.add("English (if available)").setOnMenuItemClickListener { player.setCaptionLanguage("en"); true }
}
internal fun showInlineCaptionsMenu(activity: Activity, anchor: View, player: PreviewPlayer) {
    PopupMenu(activity, anchor).apply {
        captionItems(menu, player); setOnDismissListener { player.setMenuOpen(false) }
        player.setMenuOpen(true); show()
    }
}
internal fun showInlinePlayerMenu(activity: Activity, anchor: View, player: PreviewPlayer) {
    PopupMenu(activity, anchor).apply {
        val quality = menu.addSubMenu("Video quality")
        quality.add("Auto").setOnMenuItemClickListener { player.setQualityHeight(null); true }
        player.qualityHeights().forEach { height ->
            quality.add("${height}p").setOnMenuItemClickListener { player.setQualityHeight(height); true }
        }
        captionItems(menu.addSubMenu("Stream captions"), player)
        setOnDismissListener { player.setMenuOpen(false) }
        player.setMenuOpen(true); show()
    }
}
