package com.sudumann.sudu.cut.ui.common

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.sudumann.sudu.cut.R

/** Opens the system share sheet for a saved picture or video. */
fun shareMedia(context: Context, uri: Uri, mimeType: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(send, context.getString(R.string.export_share_chooser))
    runCatching { context.startActivity(chooser) }
}

/** Opens a saved picture or video in the gallery or player app. */
fun viewMedia(context: Context, uri: Uri, mimeType: String) {
    val view = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(view) }
}
