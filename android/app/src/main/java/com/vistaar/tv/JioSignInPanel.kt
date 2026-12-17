package com.vistaar.tv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout

/** Tab-local entry point to the same phone/OTP screen used by Settings. */
internal class JioSignInPanel(private val activity: Activity, private val signedIn: () -> Unit) {
    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.BLACK)
        addView(activity.mobileText("Sign in to watch Jio TV", 14, N.TEXT2), LinearLayout.LayoutParams(-2, -2))
        addView(activity.mobileText("Sign In", 14, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = rr(N.SEL, activity.mobileDp(12)); isFocusable = true
            setOnClickListener { activity.startActivity(Intent(activity, LoginActivity::class.java).putExtra("add", true).putExtra("return_to_jio", true)) }
        }, LinearLayout.LayoutParams(activity.mobileDp(180), activity.mobileDp(48)).apply { topMargin = activity.mobileDp(16) })
    }
    fun close() = Unit
}
