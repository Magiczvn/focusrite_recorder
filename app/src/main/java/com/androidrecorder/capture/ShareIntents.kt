package com.androidrecorder.capture

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** Read access to these files only, for the app the user picks in the system sheet. */
internal fun Activity.shareFiles(title: String, uris: List<Uri>, mimeType: String) {
    if (uris.isEmpty()) return
    val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = mimeType
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0]) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        clipData = ClipData.newRawUri(title, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(Intent.createChooser(send, title))
}

/** Opens a video in the phone's player with read access to that one file. */
internal fun Activity.openVideo(uri: Uri) {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        startActivity(view)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, "No app on this phone can play the video.", Toast.LENGTH_LONG).show()
    }
}
