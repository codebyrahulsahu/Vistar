package com.vistaar.tv

import android.app.Activity
import android.graphics.Color
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A local, tab-contained entry point to the existing Jio phone/OTP APIs. */
internal class JioSignInPanel(private val activity: Activity, private val signedIn: () -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private fun dp(n: Int) = activity.mobileDp(n)
    private var otpSent = false
    private var busy = false
    private val phone = EditText(activity).apply {
        hint = "Mobile number"; inputType = InputType.TYPE_CLASS_PHONE; filters = arrayOf(InputFilter.LengthFilter(10))
        setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(N.MUTED)
    }
    private val otp = EditText(activity).apply {
        hint = "OTP"; inputType = InputType.TYPE_CLASS_NUMBER; filters = arrayOf(InputFilter.LengthFilter(6))
        setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(N.MUTED)
    }
    private val status = activity.mobileText("", 13, N.TEXT2)
    private val action = activity.mobileText("Send OTP", 14, Color.WHITE, true).apply {
        gravity = Gravity.CENTER; background = rr(N.SEL, dp(12)); setOnClickListener { submit() }
    }
    private val fields = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL; visibility = View.GONE
        addView(phone, LinearLayout.LayoutParams(-1, dp(52)))
        addView(otp, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(6) }); otp.visibility = View.GONE
        addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        addView(action, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(12) })
    }
    val view: View = ScrollView(activity).apply {
        setBackgroundColor(Color.BLACK); isFillViewport = true
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(24))
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(20), dp(20), dp(20)); background = rr(N.SURFACE2, dp(14))
                addView(activity.mobileText("Jio TV", 20, Color.WHITE, true))
                addView(activity.mobileText("Sign in to watch Jio TV", 14, N.TEXT2), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                val start = activity.mobileText("Sign In", 14, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER; background = rr(N.SEL, dp(12))
                    setOnClickListener { visibility = View.GONE; fields.visibility = View.VISIBLE; phone.requestFocus() }
                }
                addView(start, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(16) })
                addView(fields, LinearLayout.LayoutParams(-1, -2))
            }
            addView(card, LinearLayout.LayoutParams(-1, -2))
        })
    }
    private fun submit() {
        if (busy) return
        val number = phone.text.toString().trim()
        val code = otp.text.toString().trim()
        if (number.length != 10 || !number.all { it in '0'..'9' }) { status.text = "Enter a valid 10-digit mobile number."; return }
        if (otpSent && (code.length != 6 || !code.all { it in '0'..'9' })) { status.text = "Enter the 6-digit OTP."; return }
        val verifying = otpSent
        busy = true; action.isEnabled = false; status.text = if (verifying) "Verifying…" else "Sending OTP…"
        scope.launch {
            val error = withContext(Dispatchers.IO) {
                try { if (verifying) Api.verifyOtp(number, code) else Api.sendOtp(number) }
                catch (_: Exception) { "network" }
            }
            busy = false; action.isEnabled = true
            if (error != null) {
                status.text = if (error == Api.DEVICE_LIMIT) "Device limit reached. Manage signed-in devices and try again." else "Unable to ${if (verifying) "verify OTP" else "send OTP"}. Please try again."
            } else if (!verifying) {
                otpSent = true; phone.isEnabled = false; otp.visibility = View.VISIBLE; otp.requestFocus()
                action.text = "Verify OTP"; status.text = "Enter the OTP sent to your phone."
            } else {
                Store.freeOnly = false; Catalog.reset(); signedIn()
            }
        }
    }
    fun close() { scope.cancel() }
}
