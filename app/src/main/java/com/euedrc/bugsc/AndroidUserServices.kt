package com.euedrc.bugsc

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.euedrc.bugsc.data.ClientSettings
import com.euedrc.bugsc.data.ClipboardAccess
import com.euedrc.bugsc.data.ExternalLinks
import com.euedrc.bugsc.data.UserSharing

/** Platform boundary for shared features; existing account and Room adapters remain independent. */
class AndroidUserServices(private val context: Context) : ExternalLinks, ClipboardAccess, UserSharing {
    override fun open(url: String): Boolean = runCatching {
        val uri = Uri.parse(url)
        require(uri.scheme == "https" || uri.scheme == "http")
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    override fun copy(text: String): Boolean = runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("SCMobiGlas", text))
    }.isSuccess
    override fun share(text: String): Boolean = runCatching {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

class AndroidClientSettings(context: Context) : ClientSettings {
    private val preferences = context.getSharedPreferences("client_settings", Context.MODE_PRIVATE)
    override fun read(key: String): String? = preferences.getString(key, null)
    override fun write(key: String, value: String) {
        check(preferences.edit().putString(key, value).commit()) { "Settings write failed" }
    }
}
