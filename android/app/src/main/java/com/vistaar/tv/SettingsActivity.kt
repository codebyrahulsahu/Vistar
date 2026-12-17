package com.vistaar.tv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Locale

/** Settings: Library, Account, About. Every row does something real; nothing here is a placeholder. */
class SettingsActivity : Activity() {
    /** [selected] is set only for the rows of a one-of-many choice: it shows a tick on the chosen row instead of an arrow. */
    private class Row(val label: String, val desc: String = "", val value: String = "", val kind: Int = 0, val destructive: Boolean = false, val selected: Boolean? = null, val act: (() -> Unit)? = null)
    private class Cat(val label: String, val icon: Int, val intro: String, val rows: () -> List<Row>)

    private lateinit var cats: List<Cat>
    private lateinit var navBox: LinearLayout
    private lateinit var title: android.widget.TextView
    private lateinit var intro: android.widget.TextView
    private lateinit var rowsBox: LinearLayout
    private lateinit var scroll: android.widget.ScrollView
    private var current = 0
    private var updateState = ""
    private var signOutState = ""
    private var signingOut = false

    private val portrait get() = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun settingSize(tv: Int, mobile: Int) = if (portrait) dp(mobile) else px(tv)
    private fun settingsText(text: String, tv: Int, mobile: Int, color: Int = N.TEXT, weight: Int = 400, mono: Boolean = false, tag: String? = null) =
        txt(text, tv, color, weight, mono, tag).apply { if (portrait) textSize = mobile.toFloat() }

    /** Logs this TV out on Jio's side first (so it stops counting against the device limit), then clears the local sign-in. */
    private fun signOut() {
        if (signingOut) return
        if (!Store.loggedIn) {
            android.app.AlertDialog.Builder(this).setMessage("You are not signed in to Jio.").setPositiveButton("OK", null).show()
            return
        }
        android.app.AlertDialog.Builder(this).setTitle("Sign out to Jio")
            .setMessage("Sign out from your Jio account?").setNegativeButton("Cancel", null)
            .setPositiveButton("Sign out") { _, _ -> completeSignOut() }.show()
    }

    private fun completeSignOut() {
        if (signingOut || !Store.loggedIn) return
        signingOut = true; signOutState = "Signing out…"; render()
        Thread {
            Api.logoutRemote()
            runOnUiThread {
                Store.clear(); Store.freeOnly = true; Catalog.reset() // back to the free channels; Jio sign-in stays in Settings
                signingOut = false; signOutState = ""
                if (!isFinishing && !isDestroyed) render()
            }
        }.start()
    }

    private fun checkUpdate() {
        updateState = "Checking…"; render()
        Updater.check(this) { r, e ->
            updateState = if (e != null) "Couldn’t check" else if (r == null) "You’re up to date" else "Version ${r.version} available"
            render(); if (r != null) Updater.show(this, r)
        }
    }

    private fun openLink(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
        catch (e: Exception) { updateState = "No browser on this TV: $url"; render() } // TVs often have none; show the address instead
    }

    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Store.init(this)
        if (!Store.hasAccess) { startActivity(Intent(this, SplashActivity::class.java)); finish(); return }
        val checked = { Store.prefs.getLong("okAt", 0).let { if (it == 0L) "never" else SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(it) } }
        val info = packageManager.getPackageInfo(packageName, 0)
        fun jio() = Store.loggedIn
        val langSummary = { val l = Store.langs; if (l.isEmpty()) "All" else l.mapNotNull { LANGUAGES[it] }.sorted().let { n -> if (n.size <= 2) n.joinToString(", ") else "${n.size} languages" } }
        val playlistName = { Store.playlistUrl.let { u -> if (u == Free.DEFAULT) "India (default)" else u.removePrefix("https://").removePrefix("http://").substringAfterLast('/').ifEmpty { u.take(28) } } }
        cats = listOf(
            Cat("Library", R.drawable.ic_channels, "Keep the channel list and your saved channels tidy.") { listOfNotNull(
                Row("Refresh channels", if (jio()) "Re-check which channels your plan includes" else "Reload the free channel list", if (Catalog.scanning) "Checking ${Catalog.scanned}/${Catalog.all.size}" else if (jio()) "Checked ${checked()}" else "", 1) { Catalog.start(true); render() },
                Row("Live cache size", "Persistent segment storage on this device", LiveDiskCache.limitLabel(LiveDiskCache.limitMb), 1) {
                    android.app.AlertDialog.Builder(this).setTitle("Live cache size")
                        .setSingleChoiceItems(LiveDiskCache.limits.map(LiveDiskCache::limitLabel).toTypedArray(), LiveDiskCache.limits.indexOf(LiveDiskCache.limitMb)) { dialog, i ->
                            LiveDiskCache.setLimit(LiveDiskCache.limits[i]); dialog.dismiss(); render()
                        }.setNegativeButton("Cancel", null).show()
                },
                Row("Languages", "Only channels in these languages are listed", langSummary(), 1) { startActivity(Intent(this, LanguageActivity::class.java)) },
                Row("Home categories", "Choose which rows Home shows first", Store.genres.let { g -> if (g.isEmpty()) "Default order" else g.take(2).joinToString(", ") { GENRES.getValue(it) } + if (g.size > 2) " +${g.size - 2}" else "" }, 1) { startActivity(Intent(this, LanguageActivity::class.java).putExtra("categories", true)) },
                Row("Free TV Playlist", "Add or edit up to five custom playlist tabs", (0 until CustomPlaylist.SLOT_COUNT).count { CustomPlaylist.url(it).isNotEmpty() }.let { if (it == 0) "Not set" else "$it saved" }, 1) { startActivity(Intent(this, CustomPlaylistSettingsActivity::class.java)) },
                Row("Default TV playlist", "Choose a country or paste any M3U link", playlistName(), 1) { startActivity(Intent(this, PlaylistActivity::class.java)) },
                Row("Reminders", "View, change or cancel show reminders", "${ShowReminders.entries(this).size} saved", 1) { ReminderUi.manage(this) },
                Row("Clear favourites", "Remove every saved channel", "${Catalog.favCount()} saved", 1) { Catalog.clearFavs(); render() },
                Row("Reset order", "Put the tabs and categories back in their usual order", "", 1) { Order.resetAll(); render() },
                Row("Clear recently watched", "Resets Home and the remembered audio language of each channel", "", 1) { Catalog.clearRecents(); Store.clearAudioPrefs(); render() }) },
            Cat("Startup", R.drawable.ic_play, "Choose the screen Vistaar opens on.") {
                navTabs().map { (name, _) -> Row(name, kind = 1, selected = name == startTab().first) { Store.startTab = name; render() } }
            },
            Cat("Account", R.drawable.ic_logout, if (jio()) "Manage the account this TV is signed in to." else "You are using the free channels only.") { listOfNotNull(
                if (jio()) Row("Sign out", "Frees this TV on your Jio account and lets you use a different number", signOutState, 1, destructive = true) { signOut() }
                else Row("Sign in to Jio", "Add your Jio channels, guide and HD", "", 1) { startActivity(Intent(this, LoginActivity::class.java).putExtra("add", true)) },
                Row("Sign out to Jio", "Sign out from your Jio account", "", 1) { signOut() }) },
            Cat("Remote", R.drawable.ic_phone, "Use your phone as a remote and a keyboard.") { listOf(
                Row("Phone remote", "Navigate and type with your phone", if (RemoteHub.running) "On" else "Off", 1) { startActivity(Intent(this, RemoteActivity::class.java)) }) },
            Cat("About", R.drawable.ic_info, "Share these details if something isn’t working.") { listOfNotNull(
                Row("Debug mode", "Turn on only if asked, while reporting an issue: sends diagnostic logs so it can be looked into remotely", "", 1, selected = Store.debugMode) { Store.debugMode = !Store.debugMode; render() },
                Row("App version", "", "${info.versionName} (${info.versionCode})", 2),
                Row("Check for updates", "Looks for a newer Vistaar on GitHub", updateState, 1) { checkUpdate() },
                Row("Disclaimer", "What Vistaar is and is not", "", 1) { startActivity(Intent(this, DisclaimerActivity::class.java).putExtra("view", true)) },
                Row("GitHub", "Source code and releases", "fortysev-en/vistaar", 1) { openLink("https://github.com/fortysev-en/vistaar") },
                Row("Documentation", "Guides and how it works", "fortyseven.dev/projects/vistaar", 1) { openLink("https://fortyseven.dev/projects/vistaar") },
                Row("Device", "", "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}", 2),
                if (jio()) Row("Channels on your plan", "", "${Catalog.playableChannels().size} of ${Catalog.all.size}", 2) else null,
                if (jio()) Row("Plan last checked", "", checked(), 2) else null) }
        )
        val back = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; focusSkin(px(26), N.SURFACE, 1.04f); setPadding(px(16), 0, px(22), 0)
            addView(icon(R.drawable.ic_left, 20, N.TEXT2, "p"), LinearLayout.LayoutParams(px(20), px(20)))
            addView(txt("Home", 20, N.TEXT2, 500, tag = "p"), LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(8) })
            setOnClickListener { goTo(HomeActivity::class.java) }
        }
        navBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; noClip() }
        title = settingsText("", 36, 20, N.TEXT, 600); intro = settingsText("", 22, 13, N.MUTED).apply { setLineSpacing(0f, 1.25f) }
        rowsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; noClip() }
        if (portrait) buildPortrait() else setContentView(FrameLayout(this).apply {
            setBackgroundColor(N.BG); noClip()
            addView(View(context).apply { setBackgroundColor(N.SURFACE2) }, FrameLayout.LayoutParams(px(640), -1))
            addView(back, FrameLayout.LayoutParams(-2, px(52)).apply { setMargins(px(96), px(54), 0, 0) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; noClip()
                addView(txt("Settings", 48, N.TEXT, 600).apply { letterSpacing = -0.01f }, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = px(24) })
                addView(navBox)
            }, FrameLayout.LayoutParams(px(448), -2).apply { setMargins(px(96), px(150), 0, 0) })
            scroll = android.widget.ScrollView(context).apply { // About has more rows than fit: scroll with the focus, with room under the last one
                isVerticalScrollBarEnabled = false; clipToPadding = false; clipChildren = false; setPadding(px(24), px(8), px(24), px(140))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; noClip()
                    addView(title); addView(intro, LinearLayout.LayoutParams(px(880), -2).apply { topMargin = px(8); bottomMargin = px(28) }); addView(rowsBox)
                })
            }
            addView(scroll, FrameLayout.LayoutParams(-1, -1).apply { setMargins(px(712), px(142), px(72), 0) })
        })
        render()
    }

    private fun buildPortrait() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(N.BG) }
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(12), 0)
            addView(BrandMark(context), LinearLayout.LayoutParams(dp(27), dp(27)))
            addView(settingsText("Vistaar", 28, 20, weight = 600), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER; background = rr(N.SURFACE, dp(10), N.HAIR, dp(1)); isFocusable = true
                setPadding(dp(8), 0, dp(8), 0)
                addView(icon(R.drawable.ic_left, 20, N.TEXT2), LinearLayout.LayoutParams(dp(14), dp(14)))
                addView(settingsText("Home", 20, 13, N.TEXT2), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(4) })
                setOnClickListener { goTo(HomeActivity::class.java) }
            }, LinearLayout.LayoutParams(-2, dp(44)))
        }, LinearLayout.LayoutParams(-1, dp(56)))
        root.addView(View(this).apply { setBackgroundColor(N.HAIR) }, LinearLayout.LayoutParams(-1, dp(1)))
        val sidebarWidth = dp((resources.configuration.screenWidthDp * .32f).toInt().coerceIn(108, 170))
        val panes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        panes.addView(android.widget.ScrollView(this).apply {
            setBackgroundColor(N.SURFACE2); isFillViewport = true; isVerticalScrollBarEnabled = false
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(7), dp(13), dp(7), dp(14))
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), 0, 0, 0)
                    addView(icon(R.drawable.ic_settings, 24, N.TEXT2), LinearLayout.LayoutParams(dp(19), dp(19)))
                    addView(settingsText("Settings", 48, 15, N.TEXT, 600), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(7) })
                }, LinearLayout.LayoutParams(-1, dp(42)).apply { bottomMargin = dp(8) })
                addView(navBox, LinearLayout.LayoutParams(-1, -2))
            })
        }, LinearLayout.LayoutParams(sidebarWidth, -1))
        panes.addView(View(this).apply { setBackgroundColor(N.HAIR) }, LinearLayout.LayoutParams(dp(1), -1))
        scroll = android.widget.ScrollView(this).apply {
            isFillViewport = true; isVerticalScrollBarEnabled = true; clipToPadding = false
            setPadding(dp(11), dp(13), dp(10), dp(14))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(title, LinearLayout.LayoutParams(-1, -2))
                addView(intro, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(11) })
                addView(rowsBox, LinearLayout.LayoutParams(-1, -2))
            })
        }
        panes.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
        root.addView(panes, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); if (Store.hasAccess) { Catalog.onChange = { render() }; Catalog.start(false); render() } }
    override fun onPause() { super.onPause(); Catalog.onChange = null }

    /** Left from a row goes back to the category it belongs to, not to whichever category sits level with the row. */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT && ::rowsBox.isInitialized && rowsBox.hasFocus()) {
            navBox.getChildAt(current)?.requestFocus(); return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun render(focusNav: Boolean = false) {
        if (!::cats.isInitialized) return
        val hadFocus = rowsBox.hasFocus()
        val focusedRow = rowsBox.indexOfChild(rowsBox.focusedChild).coerceAtLeast(0)
        navBox.removeAllViews()
        cats.forEachIndexed { i, c ->
            val on = i == current
            navBox.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; focusSkin(settingSize(14, 10), if (on) N.SEL else Color.TRANSPARENT, 1.02f); setPadding(settingSize(20, 7), 0, settingSize(20, 5), 0)
                addView(icon(c.icon, 26, if (on) N.TEXT else N.MUTED, if (on) "p" else "m"), LinearLayout.LayoutParams(settingSize(26, 17), settingSize(26, 17)))
                addView(txt(c.label, 22, if (on) N.TEXT else N.MUTED, if (on) 600 else 500, tag = if (on) "p" else "s"), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = settingSize(18, 6) })
                addView(icon(R.drawable.ic_right, 18, N.DIM, "m"), LinearLayout.LayoutParams(settingSize(18, 10), settingSize(18, 10)))
                val skin = onFocusChangeListener
                setOnFocusChangeListener { v, f -> skin.onFocusChange(v, f); if (f && current != i) { current = i; post { render(true) } } }
                setOnClickListener { if (current != i) { current = i; render(); scroll.scrollTo(0, 0) } }
            }, LinearLayout.LayoutParams(-1, settingSize(68, 46)).apply { bottomMargin = settingSize(6, 3) })
        }
        val cat = cats[current]; title.text = cat.label; intro.text = if (cat.label == "Account" && !Store.loggedIn) "You are using the free channels only." else if (cat.label == "Account") "Manage the account this TV is signed in to." else cat.intro
        rowsBox.removeAllViews()
        cat.rows().forEach { r ->
            rowsBox.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(settingSize(28, 9), settingSize(14, 9), settingSize(28, 7), settingSize(14, 9)); minimumHeight = settingSize(92, 52)
                if (r.kind == 2) background = rr(N.SURFACE, settingSize(16, 11)) else focusSkin(settingSize(16, 11), N.SURFACE, if (portrait) 1f else 1.02f)
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(settingsText(r.label, 24, 14, if (r.destructive) 0xFFFF6B6B.toInt() else N.TEXT, 500, tag = if (r.destructive) null else "p"))
                    if (r.desc.isNotEmpty()) addView(settingsText(r.desc, 18, 12, N.MUTED, tag = "s"), LinearLayout.LayoutParams(-1, -2).apply { topMargin = settingSize(4, 3) })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                if (r.value.isNotEmpty()) addView(settingsText(r.value, if (r.kind == 2) 20 else 22, 11, N.MUTED, mono = r.kind == 2, tag = "s").apply { if (portrait) { maxWidth = dp(76); gravity = Gravity.END } }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = settingSize(24, 6) })
                if (r.selected != null) addView(icon(R.drawable.ic_check, 26, N.ACCENT, "a").apply { visibility = if (r.selected) View.VISIBLE else View.INVISIBLE },
                    LinearLayout.LayoutParams(settingSize(26, 14), settingSize(26, 14)).apply { marginStart = settingSize(14, 5) })
                else if (r.kind == 1) addView(icon(R.drawable.ic_right, 18, N.MUTED, "m"), LinearLayout.LayoutParams(settingSize(18, 12), settingSize(18, 12)).apply { marginStart = settingSize(14, 5) })
                r.act?.let { a -> setOnClickListener { a() } }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = settingSize(8, 5) })
        }
        if (current == cats.lastIndex) { // About: the studio wordmark, white + #E63946
            rowsBox.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(android.widget.ImageView(context).apply { setImageResource(R.drawable.brand_wordmark) }, LinearLayout.LayoutParams(settingSize(240, 112), settingSize(53, 25)))
                addView(settingsText("https://fortyseven.dev", 22, 12, N.TEXT2), LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(14); marginStart = px(2) })
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(36); marginStart = px(8) })
        }
        if (hadFocus) rowsBox.getChildAt(focusedRow)?.requestFocus() // stay on the row that was just used
        if (focusNav) { scroll.scrollTo(0, 0); navBox.getChildAt(current)?.requestFocus() } // new category: start at the top
    }
}
