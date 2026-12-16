package com.vistaar.tv

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Language and category choice, shown on first run as two steps and again from Settings one at a time. Languages limit which channels are listed;
 * categories, in the order they are picked, set the order of the rows on Home. Same look as the sign-in screen (left: heading, right: card).
 */
class LanguageActivity : Activity() {
    private val picked = LinkedHashSet<Int>()
    private val chips = LinkedHashMap<Int, LinearLayout>()
    private lateinit var go: FrameLayout
    private lateinit var goLabel: TextView
    private val first get() = intent.getBooleanExtra("first", false)
    private var categories = false // which step is showing
    private var chosenLangs: Set<Int> = emptySet()
    private lateinit var grid: LinearLayout
    private lateinit var step: TextView
    private lateinit var heading: TextView
    private lateinit var lead: TextView
    private lateinit var skipLabel: TextView
    private val mobile get() = portraitMode
    private var mobileScroll: android.widget.ScrollView? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Store.init(this)
        if (mobile) { buildPortrait(); showStep(intent.getBooleanExtra("categories", false)); return }
        grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; noClip() }
        goLabel = txt("", 26, N.INK, 600)
        go = FrameLayout(this).apply {
            addView(goLabel, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)); setOnClickListener { if (picked.isNotEmpty()) save(picked) }
        }
        val all = LinearLayout(this).apply {
            gravity = Gravity.CENTER; focusSkin(px(16), N.FILL, 1.04f); setPadding(px(28), 0, px(28), 0)
            skipLabel = txt("", 22, N.TEXT, 500, tag = "p"); addView(skipLabel); setOnClickListener { save(emptySet()) }
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; noClip(); background = rr(0xDB0E1014.toInt(), px(32), N.HAIR, px(1)); setPadding(px(48), px(48), px(48), px(40))
            addView(grid)
            addView(LinearLayout(context).apply {
                noClip(); gravity = Gravity.CENTER_VERTICAL
                addView(go, LinearLayout.LayoutParams(0, px(80), 1f)); addView(all, LinearLayout.LayoutParams(-2, px(80)).apply { marginStart = px(16) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(32) })
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(N.BG); noClip()
            addView(ArtView(context, 0).apply { alpha = 0.55f }, FrameLayout.LayoutParams(-1, -1))
            addView(View(context).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x8C07080A.toInt(), 0xCC07080A.toInt(), 0xEB07080A.toInt())) }, FrameLayout.LayoutParams(-1, -1))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(BrandMark(context), LinearLayout.LayoutParams(px(40), px(40)))
                addView(txt("Vistaar", 28, N.TEXT, 600), LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(14) })
            }, FrameLayout.LayoutParams(-2, px(64)).apply { setMargins(px(96), px(54), 0, 0) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                step = txt("", 20, N.MUTED, 500).apply { letterSpacing = 0.08f }; addView(step)
                heading = txt("", 72, N.TEXT, 600).apply { letterSpacing = -0.025f; setLineSpacing(0f, 1.05f) }
                addView(heading, LinearLayout.LayoutParams(px(700), -2).apply { topMargin = px(24) })
                lead = txt("", 26, N.TEXT2).apply { setLineSpacing(0f, 1.3f) }
                addView(lead, LinearLayout.LayoutParams(px(640), -2).apply { topMargin = px(24) })
            }, FrameLayout.LayoutParams(-2, -2).apply { setMargins(px(96), px(300), 0, 0) })
            addView(card, FrameLayout.LayoutParams(px(900), -2).apply { setMargins(px(960), px(110), 0, 0) })
        })
        showStep(intent.getBooleanExtra("categories", false))
    }

    private fun buildPortrait() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(android.graphics.Color.BLACK) }
        root.addView(mobileBrand(), LinearLayout.LayoutParams(-1, mobileDp(56)))
        val scroll = android.widget.ScrollView(this).apply { isFillViewport = true; setPadding(mobileDp(14), mobileDp(8), mobileDp(14), mobileDp(12)) }
        mobileScroll = scroll
        step = mobileText("", 12, N.MUTED, true)
        heading = mobileText("", 28, bold = true)
        lead = mobileText("", 14, N.TEXT2).apply { setLineSpacing(0f, 1.18f) }
        grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        skipLabel = mobileText("", 14, N.TEXT2, true).apply {
            gravity = Gravity.CENTER; background = rr(N.SURFACE, mobileDp(10), N.HAIR, mobileDp(1)); isFocusable = true; setOnClickListener { save(emptySet()) }
        }
        scroll.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(step); addView(heading, LinearLayout.LayoutParams(-1, -2).apply { topMargin = mobileDp(6) })
            addView(lead, LinearLayout.LayoutParams(-1, -2).apply { topMargin = mobileDp(7) })
            addView(grid, LinearLayout.LayoutParams(-1, -2).apply { topMargin = mobileDp(14) })
            addView(skipLabel, LinearLayout.LayoutParams(-1, mobileDp(46)).apply { topMargin = mobileDp(10) })
        })
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        goLabel = mobileText("Continue", 16, N.INK, true)
        go = FrameLayout(this).apply {
            addView(goLabel, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)); setOnClickListener { if (picked.isNotEmpty()) save(picked) }
        }
        root.addView(go, LinearLayout.LayoutParams(-1, mobileDp(52)).apply { setMargins(mobileDp(14), mobileDp(8), mobileDp(14), mobileDp(12)) })
        setContentView(root)
    }

    /** Fills the heading and the chips for the languages step or the categories step. */
    private fun showStep(cats: Boolean) {
        categories = cats
        picked.clear(); picked.addAll(if (cats) Store.genres else if (Store.langsDone) Store.langs else chosenLangs)
        step.text = (if (cats) "CATEGORIES" else "LANGUAGES").let { if (first) "STEP ${if (cats) 2 else 1} OF 2  ·  $it" else it }
        heading.text = if (cats) "What do you like?" else "What do you watch?"
        lead.text = if (cats) "Pick your favourites, most important first. Home shows their rows in that order. You can change this any time in Settings."
            else "Pick one or more. Only channels in these languages are listed, and they are checked first. You can change this any time in Settings."
        skipLabel.text = if (cats) "No preference" else if (mobile) "All Languages" else "All languages"
        chips.clear(); grid.removeAllViews()
        val columns = if (mobile) 2 else 3
        val height = if (mobile) mobileDp(48) else px(76)
        val gap = if (mobile) mobileDp(8) else px(12)
        (if (cats) GENRES else LANGUAGES).entries.chunked(columns).forEachIndexed { r, row ->
            grid.addView(LinearLayout(this).apply {
                noClip()
                row.forEachIndexed { i, (id, name) -> addView(chip(id, name), LinearLayout.LayoutParams(0, height, 1f).apply { if (i > 0) marginStart = gap }) }
                repeat(columns - row.size) { addView(View(context), LinearLayout.LayoutParams(0, height, 1f).apply { marginStart = gap }) }
            }, LinearLayout.LayoutParams(-1, -2).apply { if (r > 0) topMargin = gap })
        }
        paint()
        if (mobile) mobileScroll?.scrollTo(0, 0) else grid.post { chips.values.firstOrNull()?.requestFocus() }
    }

    private fun chip(id: Int, name: String) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL; if (mobile) setPadding(mobileDp(11), 0, mobileDp(10), 0) else setPadding(px(22), 0, px(18), 0)
        addView(if (mobile) mobileText(name, 14, bold = true) else txt(name, 24, N.TEXT, 500, tag = "p"), LinearLayout.LayoutParams(0, -2, 1f))
        // A category shows its place in your order; a language just a tick.
        if (mobile) addView(mobileText("", 16, N.LIVE, true))
        else if (categories) addView(txt("", 22, N.ACCENT, 700, tag = "a"))
        else addView(icon(R.drawable.ic_check, 24, N.ACCENT, "a"), LinearLayout.LayoutParams(px(24), px(24)))
        setOnClickListener { if (!picked.remove(id)) picked.add(id); paint() }
        chips[id] = this
    }

    private fun paint() {
        chips.forEach { (id, v) ->
            val on = id in picked
            if (mobile) {
                v.isSelected = on; v.isFocusable = true
                v.background = rr(if (on) N.SEL else N.SURFACE, mobileDp(10), if (on) N.LIVE else N.HAIR, mobileDp(1))
                (v.getChildAt(1) as TextView).text = if (on) if (categories) "${picked.indexOf(id) + 1}" else "✓" else ""
                return@forEach
            }
            v.focusSkin(px(16), if (on) N.SEL else N.SURFACE, 1.04f)
            val mark = v.getChildAt(1)
            mark.visibility = if (on) View.VISIBLE else View.INVISIBLE
            if (mark is TextView) { mark.text = if (on) "${picked.indexOf(id) + 1}" else ""; mark.setTextColor(if (v.isFocused) N.ACCENT_DK else N.ACCENT) }
            if (v.isFocused) v.background = rr(N.TEXT, px(16))
        }
        val ready = picked.isNotEmpty()
        if (mobile) {
            go.isEnabled = ready; go.isFocusable = ready; go.alpha = if (ready) 1f else .5f
            go.background = rr(if (ready) N.TEXT else N.SURFACE, mobileDp(12)); goLabel.setTextColor(if (ready) N.INK else N.MUTED)
            return
        }
        goLabel.text = if (ready) "Continue  ·  ${picked.size} selected" else "Pick at least one"
        goLabel.setTextColor(if (ready) N.INK else N.DIM)
        go.focusSkin(px(16), if (ready) N.TEXT else 0x0FFFFFFF, 1.03f)
        go.isFocusable = ready
        if (go.isFocused) go.background = rr(N.TEXT, px(16))
    }

    private fun save(l: Collection<Int>) {
        if (categories) { Store.setGenres(l.toList()); if (first) Store.setLangs(chosenLangs); finish() }
        else if (first) { chosenLangs = l.toSet(); showStep(true) } // first run goes on to the categories before anything is stored
        else { Store.setLangs(l.toSet()); finish() }
    }

    // First run: Back on step 2 returns to the languages; leaving from step 1 means every language, so the picker never reappears on its own.
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (first && categories) return showStep(false)
        if (first && !Store.langsDone) Store.setLangs(emptySet())
        super.onBackPressed()
    }
}
