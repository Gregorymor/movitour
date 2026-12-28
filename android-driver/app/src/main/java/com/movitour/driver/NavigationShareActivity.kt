package com.movitour.driver

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Explicit Android share target. Never reads WhatsApp or the clipboard in background. */
class NavigationShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text=runCatching { intent?.takeIf { it.action==Intent.ACTION_SEND && it.type=="text/plain" }
            ?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()?.takeIf { it.isNotEmpty() && it.length<=2000 } }.getOrNull()
        if(text!=null) {
            startActivity(Intent(this,MainActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT,text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}
